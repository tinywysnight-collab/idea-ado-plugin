package dev.ado.idea;

import com.intellij.psi.PsiElement;
import org.jetbrains.yaml.psi.*;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

final class ExpressionNames {
    private static final Pattern NAME = Pattern.compile("(?i)\\b(parameters|variables)\\.([a-z_][a-z0-9_]*)|\\$\\(([a-zA-Z_][\\w.\\-]*)\\)");
    static final String FUNCTIONS = "and coalesce contains containsValue convertToJson endsWith eq format ge gt iif in join le length lower lt ne not notIn or replace split startsWith trim upper xor";
    static final String STATUS = "always canceled failed succeeded succeededOrFailed";

    static Map<String, PsiElement> variables(YAMLFile file) {
        Map<String, PsiElement> found = new LinkedHashMap<>();
        if (file.getDocuments().isEmpty() || !(file.getDocuments().get(0).getTopLevelValue() instanceof YAMLMapping root)) return found;
        YAMLValue vars = Pipeline.value(root, "variables");
        if (vars instanceof YAMLMapping map) {
            for (var pair : map.getKeyValues()) if (pair.getKey() != null) found.put(pair.getKeyText(), pair.getKey());
        } else if (vars instanceof YAMLSequence seq) {
            for (var item : seq.getItems())
                if (item.getValue() instanceof YAMLMapping m && Pipeline.value(m, "name") instanceof YAMLScalar name)
                    found.put(name.getTextValue(), name);
        }
        return found;
    }

    static PsiElement resolve(PsiElement host, int offset, YAMLFile file) {
        String text = host.getText();
        int relative = offset - host.getTextRange().getStartOffset();
        var match = NAME.matcher(text);
        while (match.find()) {
            if (relative < match.start() || relative >= match.end()) continue;
            if (match.group(3) != null) return variables(file).get(match.group(3));
            boolean condition = host.getParent() instanceof YAMLKeyValue k && k.getKeyText().equals("condition");
            if (!condition && Expressions.tokens(text).stream().noneMatch(t -> t.start() == match.start() && t.kind() == Expressions.Kind.NAME)) continue;
            if ("parameters".equalsIgnoreCase(match.group(1))) {
                var p = Pipeline.parameters(file).get(match.group(2));
                return p == null ? null : p.declaration();
            }
            return variables(file).get(match.group(2));
        }
        return null;
    }
}
