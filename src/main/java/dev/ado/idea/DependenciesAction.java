package dev.ado.idea;

import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.concurrency.AppExecutorUtil;
import org.jetbrains.yaml.psi.*;

import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import java.awt.Dimension;
import java.awt.event.*;
import java.util.HashSet;
import java.util.Set;

public final class DependenciesAction extends DumbAwareAction {
    @Override public ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }
    @Override public void update(AnActionEvent e) {
        e.getPresentation().setEnabledAndVisible(e.getData(CommonDataKeys.PSI_FILE) instanceof YAMLFile);
    }

    @Override public void actionPerformed(AnActionEvent event) {
        Project project = event.getProject();
        if (project == null || !(event.getData(CommonDataKeys.PSI_FILE) instanceof YAMLFile file)) return;
        ReadAction.nonBlocking(() -> dependencies(file)).expireWith(project).expireWhen(() -> !file.isValid())
          .finishOnUiThread(ModalityState.defaultModalityState(), root -> new DependencyDialog(project, root).show())
          .submit(AppExecutorUtil.getAppExecutorService());
    }

    static DefaultMutableTreeNode dependencies(YAMLFile file) {
        var root = node(file.getName(), file.getVirtualFile());
        append(file, root, new HashSet<>(), new int[]{500});
        return root;
    }

    private record Entry(String label, VirtualFile file) {
        @Override public String toString() { return label; }
    }
    private static DefaultMutableTreeNode node(String label, VirtualFile file) {
        return new DefaultMutableTreeNode(new Entry(label, file));
    }

    private static void append(YAMLFile file, DefaultMutableTreeNode parent, Set<VirtualFile> chain, int[] budget) {
        if (chain.size() >= 64) { parent.add(node("Depth limit reached", null)); return; }
        chain.add(file.getVirtualFile());
        for (YAMLKeyValue key : PsiTreeUtil.findChildrenOfType(file, YAMLKeyValue.class)) {
            ProgressManager.checkCanceled();
            if (!Pipeline.isTemplate(key)) continue;
            if (budget[0] <= 0) { parent.add(node("Display limit reached", null)); break; }
            budget[0]--;
            var resolved = PipelineFiles.resolve(key);
            YAMLFile child = resolved.file() instanceof YAMLFile yaml ? yaml : null;
            boolean cycle = child != null && chain.contains(child.getVirtualFile());
            String suffix = cycle ? " (cycle)" : child != null ? "" :
                    resolved.warning() != null ? " (missing)" : " (unresolved locally)";
            var item = node(key.getValueText() + suffix, child == null ? null : child.getVirtualFile());
            parent.add(item);
            if (child != null && !cycle) append(child, item, chain, budget);
        }
        chain.remove(file.getVirtualFile());
    }

    private static final class DependencyDialog extends DialogWrapper {
        private final Tree tree;
        DependencyDialog(Project project, DefaultMutableTreeNode root) {
            super(project);
            setTitle("ADO Template Dependencies");
            setOKButtonText("Close");
            tree = new Tree(root);
            tree.setRootVisible(true);
            tree.expandRow(0);
            Runnable open = () -> {
                if (!(tree.getLastSelectedPathComponent() instanceof DefaultMutableTreeNode node)
                        || !(node.getUserObject() instanceof Entry entry) || entry.file() == null) return;
                close(OK_EXIT_CODE);
                new OpenFileDescriptor(project, entry.file()).navigate(true);
            };
            tree.addMouseListener(new MouseAdapter() {
                public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2 && tree.getPathForLocation(e.getX(), e.getY()) != null) open.run();
                }
            });
            tree.getInputMap().put(KeyStroke.getKeyStroke("ENTER"), "ado.open");
            tree.getActionMap().put("ado.open", new AbstractAction() {
                public void actionPerformed(ActionEvent e) { open.run(); }
            });
            init();
        }
        @Override protected Action[] createActions() { return new Action[]{getOKAction()}; }
        @Override protected JComponent createCenterPanel() {
            var pane = new JBScrollPane(tree);
            pane.setPreferredSize(new Dimension(600, 360));
            return pane;
        }
    }
}
