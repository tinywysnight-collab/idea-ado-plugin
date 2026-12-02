package dev.ado.idea;

import com.intellij.lang.annotation.*;
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.psi.PsiElement;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.yaml.psi.*;

public final class PipelineAnnotator implements Annotator, DumbAware {
    @Override
    public void annotate(PsiElement element, AnnotationHolder holder) {
        if (element instanceof YAMLKeyValue key && Pipeline.active(key)) {
            if (key.getKey() != null) {
                highlight(key.getKey(), holder);
                checkBranch(key, holder);
            }
            if (key.getValue() instanceof YAMLScalar scalar) {
                var target = PipelineFiles.resolve(key);
                if (target.warning() != null)
                    holder.newAnnotation(HighlightSeverity.WARNING, target.warning()).range(scalar).create();
                else if (target.file() instanceof YAMLFile file && Pipeline.isTemplate(key)) {
                    var tip = new StringBuilder("<html><b>").append(escape(file.getName())).append("</b>");
                    var parameters = Pipeline.parameters(file);
                    checkArguments(key, parameters, holder);
                    for (var p : parameters.values()) {
                        tip.append("<br>").append(escape(p.name())).append(" &nbsp; ").append(escape(p.type()))
                           .append(p.defaultValue() == null ? " (required)" : " = " + escape(p.defaultValue()));
                    }
                    holder.newSilentAnnotation(HighlightSeverity.INFORMATION).range(scalar).tooltip(tip.append("</html>").toString())
                            .textAttributes(DefaultLanguageHighlighterColors.HIGHLIGHTED_REFERENCE).create();
                }
            }
        } else if (element instanceof YAMLScalar scalar && Pipeline.active(scalar)) {
            if (!(scalar.getParent() instanceof YAMLKeyValue key && key.getKey() == scalar)) highlight(scalar, holder);
        }
    }

    private static void checkArguments(YAMLKeyValue key, java.util.Map<String, Pipeline.Parameter> declared, AnnotationHolder holder) {
        YAMLMapping call = key.getParentMapping();
        if (call == null) return;
        YAMLValue supplied = Pipeline.value(call, "parameters");
        if (supplied != null && !(supplied instanceof YAMLMapping)) return;
        if (call.getKeyValues().stream().anyMatch(k -> k.getKeyText().contains("${{"))) return;
        var names = new java.util.HashSet<String>();
        boolean dynamic = false;
        if (supplied instanceof YAMLMapping arguments) {
            for (var arg : arguments.getKeyValues()) {
                String name = arg.getKeyText();
                if (name.contains("${{")) { dynamic = true; continue; }
                names.add(name);
                var param = declared.get(name);
                if (param == null)
                    holder.newAnnotation(HighlightSeverity.WARNING, "Unknown template parameter: " + name).range(key.getValue()).create();
                else if (param.type().equals("string") && !param.choices().isEmpty() && arg.getValue() instanceof YAMLScalar scalar) {
                    String actual = scalar.getTextValue();
                    if (!actual.contains("$") && param.choices().stream().noneMatch(v -> actual.equals(v.label())))
                        holder.newAnnotation(HighlightSeverity.WARNING, "Value for " + name + " must be one of: "
                                + String.join(", ", param.choices().stream().map(Pipeline.Choice::label).toList()))
                                .range(key.getValue()).create();
                }
            }
        }
        if (dynamic) return;
        var missing = declared.values().stream().filter(p -> p.defaultValue() == null && !names.contains(p.name()))
                .map(Pipeline.Parameter::name).toList();
        if (!missing.isEmpty())
            holder.newAnnotation(HighlightSeverity.WARNING, "Missing required template parameters: " + String.join(", ", missing))
                    .range(key.getValue()).create();
    }

    private static String escape(String text) { return StringUtil.escapeXmlEntities(text); }

    private static void highlight(PsiElement element, AnnotationHolder holder) {
        boolean condition = element.getParent() instanceof YAMLKeyValue key && key.getValue() == element && key.getKeyText().equals("condition");
        var tokens = condition ? Expressions.condition(element.getText()) : Expressions.tokens(element.getText());
        for (var token : tokens) {
            var range = new TextRange(token.start(), token.end()).shiftRight(element.getTextRange().getStartOffset());
            if (token.kind() == Expressions.Kind.ERROR) {
                holder.newAnnotation(HighlightSeverity.WARNING, "Unclosed Azure Pipelines expression").range(range).create();
                continue;
            }
            TextAttributesKey color = switch (token.kind()) {
                case KEYWORD -> DefaultLanguageHighlighterColors.KEYWORD;
                case DELIMITER -> DefaultLanguageHighlighterColors.METADATA;
                case FUNCTION -> DefaultLanguageHighlighterColors.FUNCTION_CALL;
                case NAME -> DefaultLanguageHighlighterColors.PARAMETER;
                case CONSTANT -> DefaultLanguageHighlighterColors.CONSTANT;
                case VARIABLE -> DefaultLanguageHighlighterColors.GLOBAL_VARIABLE;
                case STRING -> DefaultLanguageHighlighterColors.STRING;
                default -> throw new AssertionError(token.kind());
            };
            holder.newSilentAnnotation(HighlightSeverity.INFORMATION).range(range).textAttributes(color).create();
        }
    }

    private static void checkBranch(YAMLKeyValue key, AnnotationHolder holder) {
        String branch = Pipeline.directive(key.getKeyText());
        if (!branch.equals("elseif") && !branch.equals("else")) return;
        YAMLMapping map = key.getParentMapping();
        if (map == null) return;
        YAMLKeyValue previous = PsiTreeUtil.getPrevSiblingOfType(key, YAMLKeyValue.class);
        if (previous == null && map.getParent() instanceof YAMLSequenceItem item) {
            YAMLSequenceItem prevItem = PsiTreeUtil.getPrevSiblingOfType(item, YAMLSequenceItem.class);
            if (prevItem != null && prevItem.getValue() instanceof YAMLMapping m && m.getKeyValues().size() == 1)
                previous = m.getKeyValues().iterator().next();
        }
        String prev = previous == null ? "" : Pipeline.directive(previous.getKeyText());
        if (!prev.equals("if") && !prev.equals("elseif"))
            holder.newAnnotation(HighlightSeverity.WARNING, branch + " must follow if or elseif at the same level")
                    .range(key.getKey()).create();
    }
}
