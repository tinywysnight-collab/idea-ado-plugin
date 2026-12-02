package dev.ado.idea;

import com.intellij.codeInsight.completion.*;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.openapi.editor.Editor;
import com.intellij.patterns.ElementPattern;
import com.intellij.psi.*;
import org.jetbrains.yaml.psi.YAMLFile;
import java.lang.reflect.Proxy;
import java.util.*;
import com.google.gson.JsonObject;

public final class EditorTests {
    private static final class Suggestions extends CompletionResultSet {
        final Set<String> names = new HashSet<>();
        Suggestions(CompletionContributor c) { super(PrefixMatcher.ALWAYS_TRUE, r -> {}, c); }
        public void addElement(LookupElement item) { names.add(item.getLookupString()); }
        public CompletionResultSet withPrefixMatcher(String p) { return this; }
        public CompletionResultSet withPrefixMatcher(PrefixMatcher p) { return this; }
        public CompletionResultSet withRelevanceSorter(CompletionSorter s) { return this; }
        public CompletionResultSet caseInsensitive() { return this; }
        public void addLookupAdvertisement(String s) {}
        public void restartCompletionOnPrefixChange(ElementPattern<String> p) {}
        public void restartCompletionWhenNothingMatches() {}
    }

    public static void check(PsiFile root) throws Exception {
        var manager = root.getManager();
        var folder = root.getVirtualFile().getParent();
        Editor editor = (Editor) Proxy.newProxyInstance(Editor.class.getClassLoader(), new Class[]{Editor.class}, (p,m,a) -> null);
        for (String[] check : new String[][]{{"first","targetOS"},{"second","targetOS"},{"path","inc.yml"},{"function","eq"},
                {"member","deployEnv"},{"macro","branchName"},{"task","Bash@3"},{"type","stepList"},{"choice","windows"}}) {
            var file = manager.findFile(folder.findChild(check[0] + ".yml"));
            int pos = file.getText().indexOf("IntellijIdeaRulezzz");
            var args = new CompletionParameters(file.findElementAt(pos), file, CompletionType.BASIC, pos, 1, editor, () -> false);
            var suggestions = new Suggestions(null);
            new ParameterCompletion().fillCompletionVariants(args, suggestions);
            new EditorCompletion().fillCompletionVariants(args, suggestions);
            if (!suggestions.names.contains(check[1])) throw new AssertionError(check[0] + " completion: " + suggestions.names);
        }
        var expression = "one ${{ if eq(parameters.x, '}}') }} two $[variables['key']] $(Build.Id) $(echo hi)";
        var tokens = Expressions.tokens(expression);
        if (tokens.stream().anyMatch(t -> t.kind() == Expressions.Kind.ERROR)
                || tokens.stream().filter(t -> t.kind() == Expressions.Kind.VARIABLE).count() != 1
                || Expressions.tokens("${{ if x").get(0).kind() != Expressions.Kind.ERROR) throw new AssertionError("expression boundaries");
        var uri = AzurePreview.endpoint("my-org", "My Project", "7");
        if (!uri.toString().equals("https://dev.azure.com/my-org/My%20Project/_apis/pipelines/7/preview?api-version=7.1")) throw new AssertionError(uri);
        var json = AzurePreview.body("steps: []", "feature/demo", new JsonObject());
        if (!json.get("previewRun").getAsBoolean() || !json.get("yamlOverride").getAsString().equals("steps: []")
                || !json.getAsJsonObject("resources").getAsJsonObject("repositories").getAsJsonObject("self").get("refName").getAsString().equals("refs/heads/feature/demo"))
            throw new AssertionError("preview payload");
        if (!AzurePreview.parseResponse(200, "{\"finalYaml\":\"steps: []\"}").equals("steps: []")) throw new AssertionError("preview response");
        for (String sample : new String[]{"{\"message\":\"Invalid branch\"}", "<html>Sign in</html>"}) {
            try { AzurePreview.parseResponse(401, sample); throw new AssertionError("error response"); }
            catch (java.io.IOException expected) { if (!expected.getMessage().contains("401")) throw expected; }
        }
        var cycleFile = (YAMLFile) manager.findFile(folder.findChild("cycle.yml"));
        var tree = DependenciesAction.dependencies(cycleFile);
        if (tree.getChildCount() != 2 || !tree.getChildAt(0).toString().contains("(cycle)")
                || !tree.getChildAt(1).toString().contains("(unresolved locally)")) throw new AssertionError("dependency tree");
        var context = new PipelineContext();
        if (!context.isInContext(com.intellij.codeInsight.template.TemplateActionContext.expanding(root, 3))) throw new AssertionError("Live Template context");
        System.out.println("Passed 9 editor completion cases, expression boundaries, snippet context and Preview API contract tests");
    }
}
