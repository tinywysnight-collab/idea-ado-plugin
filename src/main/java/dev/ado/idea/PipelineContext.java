package dev.ado.idea;

import com.intellij.codeInsight.template.TemplateActionContext;
import com.intellij.codeInsight.template.TemplateContextType;
import org.jetbrains.yaml.psi.YAMLFile;
import java.util.Locale;

public final class PipelineContext extends TemplateContextType {
    public PipelineContext() { super("Azure Pipelines YAML"); }
    @Override public boolean isInContext(TemplateActionContext context) {
        if (!(context.getFile() instanceof YAMLFile file)) return false;
        if ((file.getTextLength() < 40 && file.getText().trim().matches("ado[A-Za-z]*|")) || file.getName().toLowerCase(Locale.ROOT).startsWith("azure-pipeline")) return true;
        var leaf = file.findElementAt(Math.min(context.getStartOffset(), file.getTextLength() - 1));
        return leaf != null && Pipeline.active(leaf);
    }
}
