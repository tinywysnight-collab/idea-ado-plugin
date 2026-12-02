package dev.ado.idea;

import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.ui.Messages;
import com.intellij.psi.impl.cache.CacheManager;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.UsageSearchContext;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.usageView.UsageInfo;
import com.intellij.usages.*;
import com.intellij.util.concurrency.AppExecutorUtil;
import org.jetbrains.yaml.psi.*;
import java.util.ArrayList;

public final class FindCallersAction extends AnAction {
    @Override public ActionUpdateThread getActionUpdateThread() { return ActionUpdateThread.BGT; }
    @Override public void update(AnActionEvent e) {
        e.getPresentation().setEnabledAndVisible(e.getData(CommonDataKeys.PSI_FILE) instanceof YAMLFile);
    }
    @Override public void actionPerformed(AnActionEvent e) {
        var project = e.getProject();
        if (project == null || !(e.getData(CommonDataKeys.PSI_FILE) instanceof YAMLFile file)) return;
        var target = file.getVirtualFile();
        if (target == null) return;
        String title = "ADO Template Callers — " + file.getName();
        ReadAction.nonBlocking(() -> {
            var matches = new ArrayList<Usage>();
            CacheManager.getInstance(project).processFilesWithWord(candidate -> {
                ProgressManager.checkCanceled();
                if (!(candidate instanceof YAMLFile)) return true;
                for (var key : PsiTreeUtil.findChildrenOfType(candidate, YAMLKeyValue.class)) {
                    if (!Pipeline.isTemplate(key) || !Pipeline.active(key)) continue;
                    var found = PipelineFiles.resolve(key).file();
                    if (found != null && target.equals(found.getVirtualFile()))
                        matches.add(new UsageInfo2UsageAdapter(new UsageInfo(key.getValue())));
                }
                return true;
            }, "template", UsageSearchContext.ANY, GlobalSearchScope.projectScope(project), true);
            return matches.toArray(Usage[]::new);
        }).inSmartMode(project).expireWith(project).finishOnUiThread(ModalityState.defaultModalityState(), matches -> {
            if (matches.length == 0) {
                Messages.showInfoMessage(project, "No locally resolvable template calls found in this project.", title);
                return;
            }
            var presentation = new UsageViewPresentation();
            presentation.setTabText(title);
            presentation.setUsagesString("Template calls");
            UsageViewManager.getInstance(project).showUsages(UsageTarget.EMPTY_ARRAY, matches, presentation);
        }).submit(AppExecutorUtil.getAppExecutorService());
    }
}
