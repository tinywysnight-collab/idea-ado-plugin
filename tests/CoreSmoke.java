package dev.ado.test;

import com.intellij.core.*;
import com.intellij.lang.*;
import com.intellij.lang.annotation.Annotator;
import com.intellij.openapi.util.Disposer;
import com.intellij.psi.*;
import com.intellij.platform.syntax.psi.*;
import com.intellij.codeInsight.navigation.actions.GotoDeclarationHandler;
import org.jetbrains.yaml.*;
import java.util.Objects;

/** Exercise the distribution with the same YAML parser/PSI in a socket-free test application. */
public final class CoreSmoke {
    public static void main(String[] args) throws Exception {
        var scope = Disposer.newDisposable();
        var app = new CoreApplicationEnvironment(scope);
        var project = new CoreProjectEnvironment(scope, app);
        var area = app.getApplication().getExtensionArea();
        CoreApplicationEnvironment.registerExtensionPoint(area, "com.intellij.metaLanguage", MetaLanguage.class);
        app.registerApplicationService(com.intellij.psi.util.ReadActionCache.class, new com.intellij.openapi.application.impl.ReadActionCacheImpl());
        app.registerApplicationService(PsiSyntaxBuilderFactory.class, new PsiSyntaxBuilderFactoryImpl());
        app.addExplicitExtension(LanguageSyntaxDefinitions.getINSTANCE(), YAMLLanguage.INSTANCE, new com.intellij.yaml.syntax.YamlSyntaxDefinitionExtension());
        app.addExplicitExtension(ElementTypeConverters.getInstance(), YAMLLanguage.INSTANCE, new YamlElementTypeConverterFactory());
        app.addExplicitExtension(ElementTypeConverters.getInstance(), YAMLLanguage.INSTANCE, new YamlFileElementTypeConverterFactory());
        app.registerParserDefinition(new YAMLParserDefinition());
        app.registerFileType(YAMLFileType.YML, "yml");
        CoreApplicationEnvironment.registerExtensionPoint(area, GotoDeclarationHandler.EP_NAME, GotoDeclarationHandler.class);
        app.addExtension(GotoDeclarationHandler.EP_NAME, new dev.ado.idea.PipelineNavigation());
        app.addExplicitExtension(LanguageAnnotators.INSTANCE, YAMLLanguage.INSTANCE, new dev.ado.idea.PipelineAnnotator());
        var vf = app.getLocalFileSystem().findFileByPath(args[0]);
        var file = Objects.requireNonNull(PsiManager.getInstance(project.getProject()).findFile(vf));
        app.registerApplicationService(com.intellij.codeInsight.completion.CompletionService.class,
                new com.intellij.codeInsight.completion.impl.CompletionServiceImpl());
        SmokeStarter.verify(file);
        dev.ado.idea.EditorTests.check(file);
        System.out.println("ADO INTEGRATION OK");
    }
}
