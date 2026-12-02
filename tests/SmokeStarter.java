package dev.ado.test;

import com.intellij.codeInsight.daemon.impl.AnnotationHolderImpl;
import com.intellij.codeInsight.navigation.actions.GotoDeclarationHandler;
import com.intellij.lang.LanguageAnnotators;
import com.intellij.lang.annotation.AnnotationSession;
import com.intellij.openapi.application.ApplicationStarter;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.psi.*;
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors;
import java.nio.file.Path;
import java.util.*;

public final class SmokeStarter implements ApplicationStarter {
    public int getRequiredModality() { return NOT_IN_EDT; }
    public boolean isHeadless() { return true; }
    public void main(List<String> args) {
        try {
            var project = ProjectManager.getInstance().getDefaultProject();
            var file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(Path.of(args.get(1)));
            ReadAction.run(() -> verify(Objects.requireNonNull(PsiManager.getInstance(project).findFile(file))));
            System.out.println("ADO INTEGRATION OK");
            System.exit(0);
        } catch (Throwable ex) {
            ex.printStackTrace();
            System.exit(1);
        }
    }
    static void verify(PsiFile psi) {
        var handler = GotoDeclarationHandler.EP_NAME.getExtensionList().stream().filter(h -> h.getClass().getName().endsWith(".PipelineNavigation")).findFirst().orElseThrow();
        String source = psi.getText();
        for (String[] test : new String[][]{{"inc.yml", "inc.yml"}, {"targetOS:", "inc.yml"}, {"tools/build.sh", "build.sh"}, {"/ci/inc.yml", "inc.yml"}, {"other.yml@shared","other.yml"}}) {
            int offset = source.indexOf(test[0]) + 1;
            var targets = handler.getGotoDeclarationTargets(psi.findElementAt(offset), offset, null);
            if (targets == null || !targets[0].getContainingFile().getName().equals(test[1])) throw new AssertionError("Navigation: " + test[0]);
        }
        var annotator = LanguageAnnotators.INSTANCE.allForLanguage(psi.getLanguage()).stream().filter(a -> a.getClass().getName().endsWith(".PipelineAnnotator")).findFirst().orElseThrow();
        var holder = new AnnotationHolderImpl(new AnnotationSession(psi), false);
        psi.accept(new PsiRecursiveElementWalkingVisitor() {
            public void visitElement(PsiElement el) {
                holder.runAnnotatorWithContext(el, annotator);
                super.visitElement(el);
            }
        });
        Set<String> keywords = new HashSet<>();
        List<String> messages = new ArrayList<>();
        for (var a : holder) {
            if (DefaultLanguageHighlighterColors.KEYWORD.equals(a.getTextAttributes()))
                keywords.add(source.substring(a.getStartOffset(), a.getEndOffset()));
            if (a.getMessage() != null) messages.add(a.getMessage());
        }
        if (!keywords.containsAll(List.of("if", "elseif", "else"))) throw new AssertionError("Highlights: " + keywords);
        if (messages.stream().filter(m -> m.contains("must follow")).count() != 1 || messages.stream().filter(m -> m.contains("not found")).count() != 1)
            throw new AssertionError("Diagnostics: " + messages);
        System.out.println("Validated YAML PSI, navigation, diagnostics and highlight offsets: " + messages);
    }
}
