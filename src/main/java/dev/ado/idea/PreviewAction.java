package dev.ado.idea;

import com.google.gson.JsonParser;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.*;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.util.ui.FormBuilder;
import org.jetbrains.yaml.YAMLFileType;
import org.jetbrains.yaml.psi.YAMLFile;
import javax.swing.*;
import java.io.IOException;
import java.util.Arrays;

public final class PreviewAction extends DumbAwareAction {
    @Override public ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }
    @Override public void update(AnActionEvent e) {
        e.getPresentation().setEnabledAndVisible(e.getData(CommonDataKeys.PSI_FILE) instanceof YAMLFile && e.getData(CommonDataKeys.EDITOR) != null);
    }

    @Override public void actionPerformed(AnActionEvent e) {
        Project project = e.getProject();
        var editor = e.getData(CommonDataKeys.EDITOR);
        if (project == null || editor == null) return;
        var form = new PreviewForm(project);
        if (!form.showAndGet()) return;
        form.remember();
        var uri = AzurePreview.endpoint(form.org.getText().trim(), form.projectName.getText().trim(), form.id.getText().trim());
        var body = AzurePreview.body(editor.getDocument().getText(), form.ref.getText().trim(),
                JsonParser.parseString(form.parameters.getText()).getAsJsonObject());
        char[] pat = form.token.getPassword();
        form.token.setText("");
        new Task.Backgroundable(project, "Previewing YAML on Azure DevOps", false) {
            String yaml;
            String error;
            @Override public void run(ProgressIndicator indicator) {
                try { yaml = AzurePreview.fetch(uri, pat, body); }
                catch (IOException ex) { error = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage(); }
                catch (InterruptedException ex) { Thread.currentThread().interrupt(); error = "Preview interrupted."; }
                finally { Arrays.fill(pat, '\0'); }
            }
            @Override public void onSuccess() {
                if (project.isDisposed()) return;
                if (error != null) { Messages.showErrorDialog(project, error, "ADO Pipeline Preview"); return; }
                var file = new LightVirtualFile("ado-expanded.yml", YAMLFileType.YML, yaml);
                file.setWritable(false);
                FileEditorManager.getInstance(project).openFile(file, true);
            }
        }.queue();
    }

    private static final class PreviewForm extends DialogWrapper {
        final PropertiesComponent prefs;
        final JTextField org, projectName, id, ref;
        final JTextField parameters = new JTextField("{}", 32);
        final JPasswordField token = new JPasswordField();
        PreviewForm(Project project) {
            super(project);
            prefs = PropertiesComponent.getInstance(project);
            org = field("organization"); projectName = field("project"); id = field("id"); ref = field("ref");
            setTitle("Preview Pipeline on Azure DevOps");
            setOKButtonText("Send YAML for Preview");
            init();
        }
        private JTextField field(String key) { return new JTextField(prefs.getValue("ado.preview." + key, ""), 32); }
        void remember() {
            prefs.setValue("ado.preview.organization", org.getText().trim());
            prefs.setValue("ado.preview.project", projectName.getText().trim());
            prefs.setValue("ado.preview.id", id.getText().trim());
            prefs.setValue("ado.preview.ref", ref.getText().trim());
        }
        @Override protected ValidationInfo doValidate() {
            try { AzurePreview.endpoint(org.getText().trim(), projectName.getText().trim(), id.getText().trim()); }
            catch (IllegalArgumentException e) { return new ValidationInfo(e.getMessage()); }
            if (token.getDocument().getLength() == 0) return new ValidationInfo("Enter a personal access token for this request.", token);
            try { if (JsonParser.parseString(parameters.getText()).isJsonObject()) return null; }
            catch (com.google.gson.JsonParseException ignored) { }
            return new ValidationInfo("Use a JSON object for template parameters.", parameters);
        }
        @Override protected JComponent createCenterPanel() {
            return FormBuilder.createFormBuilder().addComponent(new JLabel("Send the active root YAML to dev.azure.com for a dry run."))
                    .addTooltip("Included templates are read from the remote repositories.")
                    .addLabeledComponent("Organization", org).addLabeledComponent("Project", projectName)
                    .addLabeledComponent("Pipeline ID", id).addLabeledComponent("Branch or ref (optional)", ref)
                    .addLabeledComponent("Template parameters (JSON)", parameters)
                    .addLabeledComponent("Personal access token (this request only)", token).getPanel();
        }
    }
}
