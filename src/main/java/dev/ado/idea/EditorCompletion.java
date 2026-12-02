package dev.ado.idea;

import com.intellij.codeInsight.completion.*;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.yaml.psi.*;
import java.nio.file.InvalidPathException;
import java.util.Locale;

public final class EditorCompletion extends CompletionContributor implements DumbAware {
    @Override public void fillCompletionVariants(CompletionParameters args, CompletionResultSet result) {
        PsiElement pos = args.getPosition();
        if (!(args.getOriginalFile() instanceof YAMLFile file) || !Pipeline.active(pos)) return;
        YAMLKeyValue key = PsiTreeUtil.getParentOfType(pos, YAMLKeyValue.class);
        if (key == null) return;
        PsiElement host = key.getKey() != null && key.getKey().getTextRange().containsOffset(args.getOffset()) ? key.getKey() : key.getValue();
        if (host == null || (host != key.getKey() && !(host instanceof YAMLScalar))) return;
        int end = args.getOffset() - host.getTextRange().getStartOffset();
        if (end < 0 || end > host.getTextLength()) return;
        String before = host.getText().substring(0, end);
        if (host == key.getValue() && (Pipeline.isTemplate(key) || PipelineFiles.fileInput(key)) && !before.contains("$")) {
            paths(file, key, before, result);
            return;
        }
        int template = before.lastIndexOf("${{");
        boolean compile = template >= 0 && before.lastIndexOf("}}") < template;
        boolean runtime = before.lastIndexOf("$[") > before.lastIndexOf(']');
        boolean macro = before.lastIndexOf("$(") > before.lastIndexOf(')');
        boolean condition = host == key.getValue() && key.getKeyText().equals("condition");
        if (!compile && !runtime && !macro && !condition) {
            if (host == key.getValue() && key.getKeyText().equals("task"))
                words(result, "Bash@3 PowerShell@2 CmdLine@2 AzureCLI@2 AzurePowerShell@5 Docker@2 DotNetCoreCLI@2 Cache@2 PublishPipelineArtifact@1 DownloadPipelineArtifact@2 PublishTestResults@2 UseDotNet@2 NodeTool@0 Maven@4 Gradle@3");
            if (host == key.getValue() && key.getKeyText().equals("type")) {
                var parent = PsiTreeUtil.getParentOfType(key, YAMLKeyValue.class);
                if (parent != null && parent.getKeyText().equals("parameters"))
                    words(result, "string boolean number object step stepList job jobList deployment deploymentList stage stageList");
            }
            return;
        }
        String lower = before.toLowerCase(Locale.ROOT);
        if (macro || lower.matches("(?s).*\\bvariables\\.[a-z_0-9]*$")) {
            for (String name : ExpressionNames.variables(file).keySet()) result.addElement(LookupElementBuilder.create(name).withTypeText("variable"));
        } else if (compile && lower.matches("(?s).*\\bparameters\\.[a-z_0-9]*$")) {
            for (var p : Pipeline.parameters(file).values())
                result.addElement(LookupElementBuilder.create(p.name()).withTypeText(p.type()));
        } else {
            String words = ExpressionNames.FUNCTIONS + (compile ? " parameters variables if elseif else each in insert" :
                    " variables dependencies stageDependencies " + ExpressionNames.STATUS);
            words(result, words);
        }
    }

    private static void words(CompletionResultSet result, String options) {
        for (String option : options.split(" ")) result.addElement(LookupElementBuilder.create(option));
    }

    private static void paths(YAMLFile file, YAMLKeyValue key, String before, CompletionResultSet result) {
        VirtualFile source = file.getVirtualFile();
        if (source == null || !source.isInLocalFileSystem()) return;
        String path = before.replaceFirst("^['\"]", "").replace('\\', '/');
        if (path.contains("@") || path.contains("://")) return;
        var root = PipelineFiles.repository(source, key);
        if (root == null) return;
        boolean template = Pipeline.isTemplate(key);
        VirtualFile base = !template || path.startsWith("/") ? root : source.getParent();
        if (path.startsWith("/")) path = path.substring(1);
        int slash = path.lastIndexOf('/');
        try {
            var dirPath = base.toNioPath().resolve(slash < 0 ? "" : path.substring(0, slash)).normalize();
            if (!dirPath.startsWith(root.toNioPath())) return;
            var dir = PipelineFiles.find(root, dirPath);
            if (dir == null || !dir.isDirectory()) return;
            var matches = result.withPrefixMatcher(path.substring(slash + 1));
            for (var child : dir.getChildren()) {
                if (child.getName().startsWith(".")) continue;
                if (!child.isDirectory() && template && !child.getName().matches("(?i).*\\.ya?ml")) continue;
                matches.addElement(LookupElementBuilder.create(child.getName() + (child.isDirectory() ? "/" : ""))
                        .withTypeText(child.isDirectory() ? "directory" : template ? "template" : "file"));
            }
        } catch (InvalidPathException ignored) { }
    }
}
