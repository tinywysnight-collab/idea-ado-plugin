package dev.ado.idea;

import com.intellij.codeInsight.navigation.actions.GotoDeclarationHandler;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.DumbAware;
import com.intellij.psi.PsiElement;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.yaml.psi.*;

public final class PipelineNavigation implements GotoDeclarationHandler, DumbAware {
    @Override
    public PsiElement[] getGotoDeclarationTargets(PsiElement source, int offset, Editor editor) {
        if (source == null || !(source.getContainingFile() instanceof YAMLFile)) return null;
        YAMLKeyValue key = PsiTreeUtil.getParentOfType(source, YAMLKeyValue.class, false);
        if (key == null || !Pipeline.active(key)) return null;
        PsiElement target = null;
        if (key.getValue() instanceof YAMLScalar value && value.getTextRange().containsOffset(offset)) {
            target = PipelineFiles.resolve(key).file();
        } else if (key.getKey() != null && key.getKey().getTextRange().containsOffset(offset)) {
            YAMLKeyValue owner = Pipeline.parameterOwner(PsiTreeUtil.getParentOfType(key, YAMLKeyValue.class));
            YAMLFile template = PipelineFiles.template(owner);
            if (template != null) {
                var param = Pipeline.parameters(template).get(key.getKeyText());
                if (param != null) target = param.declaration();
            }
        }
        if (target == null) {
            PsiElement host = key.getKey() != null && key.getKey().getTextRange().containsOffset(offset) ? key.getKey() : key.getValue();
            if (host != null && (host == key.getKey() || host instanceof YAMLScalar))
                target = ExpressionNames.resolve(host, offset, (YAMLFile) source.getContainingFile());
        }
        return target == null ? null : new PsiElement[]{target};
    }
}
