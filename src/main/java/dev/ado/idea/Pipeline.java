package dev.ado.idea;

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.yaml.psi.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

final class Pipeline {
    private static final Set<String> SECTIONS = Set.of("steps", "jobs", "stages", "variables");
    private static final Pattern DIRECTIVE = Pattern.compile("\\$\\{\\{\\s*(if|elseif|else|each|insert)\\b[\\s\\S]*}}", Pattern.CASE_INSENSITIVE);

    static boolean active(PsiElement element) {
        YAMLDocument doc = PsiTreeUtil.getParentOfType(element, YAMLDocument.class, false);
        if (doc == null || !(doc.getTopLevelValue() instanceof YAMLMapping root)) return false;
        VirtualFile file = element.getContainingFile().getOriginalFile().getVirtualFile();
        if (file != null && file.getPath().contains("/.github/workflows/")) return false;
        String name = element.getContainingFile().getName();
        if (name.matches("(?i)azure-pipelines?([._-].*)?\\.ya?ml")) return true;
        for (String key : SECTIONS) {
            if (value(root, key) instanceof YAMLSequence) return true;
        }
        return value(root, "extends") instanceof YAMLMapping ext && value(ext, "template") instanceof YAMLScalar
                || value(root, "parameters") instanceof YAMLSequence
                || value(root, "variables") instanceof YAMLMapping && root.getKeyValues().size() == 1;
    }

    static YAMLValue value(YAMLMapping map, String name) {
        YAMLKeyValue key = map.getKeyValueByKey(name);
        return key == null ? null : key.getValue();
    }

    static String directive(String key) {
        var matcher = DIRECTIVE.matcher(key);
        return matcher.matches() ? matcher.group(1).toLowerCase(java.util.Locale.ROOT) : "";
    }

    static boolean isTemplate(YAMLKeyValue key) {
        if (!"template".equals(key.getKeyText())) return false;
        YAMLKeyValue owner = PsiTreeUtil.getParentOfType(key, YAMLKeyValue.class);
        while (owner != null && !directive(owner.getKeyText()).isEmpty())
            owner = PsiTreeUtil.getParentOfType(owner, YAMLKeyValue.class);
        return owner != null && (SECTIONS.contains(owner.getKeyText()) || "extends".equals(owner.getKeyText()));
    }

    static YAMLKeyValue parameterOwner(YAMLKeyValue entry) {
        if (entry == null || !"parameters".equals(entry.getKeyText())) return null;
        YAMLMapping parent = entry.getParentMapping();
        if (parent == null) return null;
        YAMLKeyValue template = parent.getKeyValueByKey("template");
        return template != null && isTemplate(template) ? template : null;
    }

    record Choice(String label, String yaml) {}
    record Parameter(String name, String type, String defaultValue, PsiElement declaration, java.util.List<Choice> choices) {}

    private static java.util.List<Choice> choices(YAMLMapping def) {
        if (!(value(def, "values") instanceof YAMLSequence sequence)) return java.util.List.of();
        var result = new java.util.ArrayList<Choice>();
        for (var item : sequence.getItems()) {
            if (!(item.getValue() instanceof YAMLScalar scalar) || scalar.isMultiline()) return java.util.List.of();
            result.add(new Choice(scalar.getTextValue(), scalar.getText()));
        }
        return result;
    }

    static Map<String, Parameter> parameters(YAMLFile file) {
        Map<String, Parameter> params = new LinkedHashMap<>();
        if (file.getDocuments().isEmpty() || !(file.getDocuments().get(0).getTopLevelValue() instanceof YAMLMapping root)) return params;
        YAMLValue values = value(root, "parameters");
        if (values instanceof YAMLSequence sequence) {
            for (YAMLSequenceItem item : sequence.getItems()) {
                if (!(item.getValue() instanceof YAMLMapping def) || !(value(def, "name") instanceof YAMLScalar name)) continue;
                YAMLValue type = value(def, "type");
                YAMLKeyValue fallback = def.getKeyValueByKey("default");
                String typeName = type instanceof YAMLScalar scalar ? scalar.getTextValue() : "string";
                params.put(name.getTextValue(), new Parameter(name.getTextValue(), typeName, fallback == null ? null : shortValue(fallback), name, choices(def)));
            }
        } else if (values instanceof YAMLMapping mapping) {
            for (YAMLKeyValue pair : mapping.getKeyValues())
                params.put(pair.getKeyText(), new Parameter(pair.getKeyText(), "", shortValue(pair), pair.getKey(), java.util.List.of()));
        }
        return params;
    }

    private static String shortValue(YAMLKeyValue key) {
        YAMLValue value = key.getValue();
        if (value instanceof YAMLSequence) return "[…]";
        if (value instanceof YAMLMapping) return "{…}";
        String text = key.getValueText();
        return text.length() <= 60 ? text : text.substring(0, 59) + "…";
    }
}
