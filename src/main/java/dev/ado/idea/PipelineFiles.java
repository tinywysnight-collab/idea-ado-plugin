package dev.ado.idea;

import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.yaml.psi.*;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Properties;
import java.util.Set;

final class PipelineFiles {
    record Target(PsiFile file, String warning) {}
    private static final Target SKIP = new Target(null, null);
    private static final Set<String> INPUTS = Set.of("filePath", "scriptPath", "scriptFile", "Dockerfile", "dockerfile",
            "manifestFile", "templateFile", "csmFile", "csmParametersFile", "configuration");

    static Target resolve(YAMLKeyValue key) {
        if (key == null || !(key.getValue() instanceof YAMLScalar scalar) || scalar.isMultiline()) return SKIP;
        boolean template = Pipeline.isTemplate(key);
        if (!template && !fileInput(key)) return SKIP;
        VirtualFile source = key.getContainingFile().getOriginalFile().getVirtualFile();
        if (source == null || !source.isInLocalFileSystem()) return SKIP;
        VirtualFile repo = repository(source, key);
        if (repo == null) return SKIP;

        String path = scalar.getTextValue().trim().replace('\\', '/');
        if (!template) {
            for (String prefix : new String[]{"$(Build.SourcesDirectory)/", "$(System.DefaultWorkingDirectory)/"}) {
                if (path.regionMatches(true, 0, prefix, 0, prefix.length())) path = path.substring(prefix.length());
            }
        }
        if (path.isEmpty() || path.contains("$") || path.contains("://") || path.matches(".*[*?].*")) return SKIP;
        VirtualFile base = template ? source.getParent() : repo;
        int at = template ? path.lastIndexOf('@') : -1;
        if (at >= 0) {
            String alias = path.substring(at + 1);
            VirtualFile mapped = aliasRoot(repo, alias);
            if (mapped == null && !"self".equals(alias)) return SKIP;
            if (mapped != null) repo = mapped;
            base = repo;
            path = path.substring(0, at);
        }
        if (path.startsWith("/")) {
            if (!template) return SKIP;
            base = repo;
            path = path.substring(1);
        }
        if (path.isBlank()) return SKIP;
        try {
            Path candidate = base.toNioPath().resolve(path).normalize();
            if (!candidate.startsWith(repo.toNioPath())) return SKIP;
            VirtualFile target = find(repo, candidate);
            PsiFile psi = target == null || target.isDirectory() ? null : PsiManager.getInstance(key.getProject()).findFile(target);
            return new Target(psi, psi == null && template ? "Template file not found: " + path : null);
        } catch (InvalidPathException ignored) {
            return SKIP;
        }
    }

    static YAMLFile template(YAMLKeyValue key) {
        return resolve(key).file() instanceof YAMLFile yaml ? yaml : null;
    }

    static boolean fileInput(YAMLKeyValue key) {
        if (!INPUTS.contains(key.getKeyText())) return false;
        YAMLKeyValue inputs = PsiTreeUtil.getParentOfType(key, YAMLKeyValue.class);
        return inputs != null && "inputs".equals(inputs.getKeyText()) && inputs.getParentMapping() != null
                && Pipeline.value(inputs.getParentMapping(), "task") instanceof YAMLScalar;
    }

    static VirtualFile repository(VirtualFile source, YAMLKeyValue key) {
        for (VirtualFile p = source.getParent(); p != null; p = p.getParent())
            if (p.findChild(".git") != null) return p;
        VirtualFile content = ProjectFileIndex.getInstance(key.getProject()).getContentRootForFile(source);
        if (content != null) return content;
        String base = key.getProject().getBasePath();
        VirtualFile root = base == null ? null : source.getFileSystem().findFileByPath(base);
        return root != null && VfsUtilCore.isAncestor(root, source, true) ? root : source.getParent();
    }

    static VirtualFile find(VirtualFile root, Path path) {
        return root.getFileSystem().findFileByPath(FileUtil.toSystemIndependentName(path.toString()));
    }

    private static VirtualFile aliasRoot(VirtualFile repo, String alias) {
        VirtualFile config = repo.findChild(".ado-template-repos.properties");
        if (config == null || config.isDirectory() || config.getLength() > 65536) return null;
        try {
            var aliases = new Properties();
            aliases.load(new StringReader(VfsUtilCore.loadText(config)));
            String folder = aliases.getProperty(alias);
            if (folder == null || folder.isBlank()) return null;
            VirtualFile root = find(repo, repo.toNioPath().resolve(folder.trim()).normalize());
            return root != null && root.isDirectory() ? root : null;
        } catch (IOException | IllegalArgumentException ignored) {
            return null;
        }
    }
}
