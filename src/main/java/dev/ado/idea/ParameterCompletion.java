package dev.ado.idea;

import com.intellij.codeInsight.completion.*;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.openapi.project.DumbAware;
import com.intellij.psi.PsiElement;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.yaml.psi.*;

public final class ParameterCompletion extends CompletionContributor implements DumbAware {
    @Override
    public void fillCompletionVariants(CompletionParameters parameters, CompletionResultSet result) {
        PsiElement position = parameters.getPosition();
        if (!(position.getContainingFile() instanceof YAMLFile) || !Pipeline.active(position)) return;
        YAMLKeyValue nearest = PsiTreeUtil.getParentOfType(position, YAMLKeyValue.class);
        if (nearest == null) return;
        // Before the first colon is typed the YAML parser can treat the dummy key as a scalar.
        boolean first = "parameters".equals(nearest.getKeyText()) && nearest.getValue() != null
                && PsiTreeUtil.isAncestor(nearest.getValue(), position, false);
        YAMLKeyValue arguments = first ? nearest : PsiTreeUtil.getParentOfType(nearest, YAMLKeyValue.class);

        YAMLFile template = PipelineFiles.template(Pipeline.parameterOwner(arguments));
        if (template == null) return;
        var declared = Pipeline.parameters(template);
        if (!first && nearest.getValue() instanceof YAMLScalar scalar && PsiTreeUtil.isAncestor(scalar, position, false)) {
            var param = declared.get(nearest.getKeyText());
            if (param == null) return;
            boolean quoted = scalar.getText().startsWith("'") || scalar.getText().startsWith("\"");
            for (var choice : param.choices())
                result.addElement(LookupElementBuilder.create(quoted ? choice.label() : choice.yaml())
                        .withLookupString(choice.label()).withTypeText(param.type()));
            if (param.choices().isEmpty() && param.type().equals("boolean")) {
                result.addElement(LookupElementBuilder.create("true"));
                result.addElement(LookupElementBuilder.create("false"));
            }
            return;
        }
        if (!first && (nearest.getKey() == null || !nearest.getKey().getTextRange().containsOffset(parameters.getOffset()))) return;
        for (var p : declared.values()) {
            if (arguments.getValue() instanceof YAMLMapping supplied && supplied.getKeyValueByKey(p.name()) != null) continue;
            result.addElement(LookupElementBuilder.create(p.name()).withTypeText(p.type(), true)
                    .withTailText(p.defaultValue() == null ? " (required)" : " = " + p.defaultValue(), true)
                    .withInsertHandler((context, item) -> {
                        var doc = context.getDocument();
                        var chars = doc.getCharsSequence();
                        int end = context.getTailOffset(), next = end;
                        while (next < chars.length() && (chars.charAt(next) == ' ' || chars.charAt(next) == '\t')) next++;
                        if (next >= chars.length() || chars.charAt(next) != ':') {
                            doc.insertString(end, ": ");
                            context.getEditor().getCaretModel().moveToOffset(end + 2);
                            if (context.getCompletionChar() == ':') context.setAddCompletionChar(false);
                        }
                    }));
        }
    }
}
