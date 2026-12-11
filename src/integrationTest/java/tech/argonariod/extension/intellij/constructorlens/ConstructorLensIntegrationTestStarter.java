package tech.argonariod.extension.intellij.constructorlens;

import com.intellij.find.actions.ShowUsagesAction;
import com.intellij.find.actions.ShowUsagesManager;
import com.intellij.find.findUsages.FindUsagesHandlerFactory.OperationMode;
import com.intellij.find.findUsages.FindUsagesManager;
import com.intellij.find.findUsages.JavaClassFindUsagesOptions;
import com.intellij.ide.impl.OpenProjectTask;
import com.intellij.ide.trustedProjects.TrustedProjects;
import com.intellij.lang.java.JavaLanguage;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.ActionUiKind;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.ToggleAction;
import com.intellij.openapi.actionSystem.impl.ActionButton;
import com.intellij.openapi.application.ApplicationInfo;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ApplicationStarter;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ex.ProjectManagerEx;
import com.intellij.openapi.projectRoots.JavaSdk;
import com.intellij.openapi.projectRoots.ProjectJdkTable;
import com.intellij.openapi.roots.LanguageLevelModuleExtension;
import com.intellij.openapi.roots.ModuleRootModificationUtil;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.ui.popup.JBPopup;
import com.intellij.openapi.ui.popup.util.PopupUtil;
import com.intellij.pom.java.LanguageLevel;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.usageView.UsageInfo;
import com.intellij.usages.ReadWriteAccessUsage;
import com.intellij.usages.UsageInfo2UsageAdapter;
import com.intellij.usages.UsageTarget;
import com.intellij.usages.impl.GroupNode;
import com.intellij.usages.impl.UsageViewImpl;
import com.intellij.usages.impl.UsageViewPopupManager;
import com.intellij.usages.impl.UsageNode;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import tech.argonariod.extension.intellij.constructorlens.platform.ConstructorUsage;
import tech.argonariod.extension.intellij.constructorlens.platform.ConstructorUsageGroupingProvider;
import tech.argonariod.extension.intellij.constructorlens.platform.ConstructorUsageRules;
import tech.argonariod.extension.intellij.constructorlens.platform.NativeShowUsagesAdapter;

import javax.swing.JTable;
import javax.swing.Timer;
import java.awt.Window;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Boots the installed IDE with a separate profile and tests against real Java PSI and usage rules.
 *
 * @date 2026-12-10
 */
@SuppressWarnings("deprecation") // ReadAction.compute is the blocking read API shared by all tested IDE versions.
public final class ConstructorLensIntegrationTestStarter implements ApplicationStarter {
    private static final String SAMPLE = """
            import java.util.function.Supplier;
            import java.util.function.IntFunction;
            class Defaulted { static int field; }
            class Child extends Defaulted { Child(int i) { super(); } }
            class Manual { Manual() {} }
            record Recorded(int value) { Recorded() { this(1); } }
            record Compact(int value) { Compact {} }
            class Cases {
                Defaulted ordinary = null;
                Defaulted created = new Defaulted();
                Defaulted anonymous = new Defaulted() {};
                Defaulted[] array = new Defaulted[1];
                Supplier<Defaulted> methodRef = Defaulted::new;
                IntFunction<Defaulted[]> arrayRef = Defaulted[]::new;
                int staticRef = Defaulted.field;
                Wrapper<Defaulted> notConstructor = new Wrapper<Defaulted>();
                Class<?> klass = Defaulted.class;
                Recorded implicit = new Recorded(2);
                Recorded explicit = new Recorded();
                Manual manual = new Manual();
            }
            class Wrapper<T> {}
            """;
    private static final String LOMBOK_SAMPLE = """
            @lombok.NoArgsConstructor
            class Generated {
                Generated(int input) { this(); }
            }
            class GeneratedUses {
                Generated implicit = new Generated();
                Generated explicit = new Generated(1);
            }
            """;

    @Override
    public boolean isHeadless() {
        return Boolean.getBoolean("java.awt.headless");
    }

    @Override
    public int getRequiredModality() {
        return NOT_IN_EDT;
    }

    @Override
    public void main(@NotNull List<String> args) {
        try {
            Path sourcePath = Files.createDirectories(Path.of(args.get(1), "fixture", "src"));
            Path samplePath = Files.writeString(sourcePath.resolve("Cases.java"), SAMPLE);
            Path lombokJar = args.size() > 3 ? Path.of(args.get(3)) : null;
            Path lombokPath = lombokJar == null ? null : Files.writeString(sourcePath.resolve("Generated.java"), LOMBOK_SAMPLE);
            Project project = openProject(sourcePath, lombokJar);
            DumbService.getInstance(project).waitForSmartMode();
            VirtualFile sample = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(samplePath);
            VirtualFile lombok = lombokPath == null ? null : LocalFileSystem.getInstance().refreshAndFindFileByNioFile(lombokPath);
            ApplicationManager.getApplication().invokeAndWait(() -> verify(project, Objects.requireNonNull(sample), lombok));
            verifyNativeSearch(project, sample, "Defaulted", Map.of("new Defaulted();", 1, "new Defaulted() {}", 1, "Defaulted::new", 1));
            verifyNativeSearch(project, sample, "Recorded", Map.of("new Recorded(2)", 1, "this(1)", 1));
            if (lombok != null) {
                // 2025.3 doesn't search generated constructors separately when the target is a class.
                boolean searchConstructors = ApplicationInfo.getInstance().getBuild().getBaselineVersion() >= 261;
                verifyNativeSearch(project, lombok, "Generated", Map.of("new Generated();", 1, "this();", searchConstructors ? 1 : 0));
            }
            if (!isHeadless()) {
                verifyPopup(project, sample);
            }
            Files.writeString(Path.of(args.get(2)), "Passed: native service registration, Java PSI matching, native order, and independent filtering."
                    + (lombok == null ? " Lombok was not requested." : " Lombok generated and explicit overloads verified.")
                    + (isHeadless() ? "" : " Native popup rows and filter buttons verified."));
            ApplicationManager.getApplication().exit(true, true, false, 0);
        } catch (Exception | AssertionError problem) {
            problem.printStackTrace(System.err);
            ApplicationManager.getApplication().exit(true, true, false, 1);
        }
    }

    @SuppressWarnings("deprecation") // The installed IntelliJ SDK exposes default OpenProjectTask arguments through this Java factory.
    private static Project openProject(Path sourcePath, Path lombokJar) {
        var projectManager = ProjectManagerEx.getInstanceEx();
        Path fixture = sourcePath.getParent();
        TrustedProjects.setProjectTrusted(fixture, true);
        Project project = Objects.requireNonNull(projectManager.openProject(fixture, OpenProjectTask.build()));
        VirtualFile root = Objects.requireNonNull(LocalFileSystem.getInstance().refreshAndFindFileByNioFile(sourcePath));
        var sdk = JavaSdk.getInstance().createJdk("Integration Test Java", System.getProperty("java.home"), false);
        ApplicationManager.getApplication().invokeAndWait(() -> {
            Module module = WriteAction.compute(() -> {
                ProjectJdkTable.getInstance().addJdk(sdk);
                return ModuleManager.getInstance(project).newModule(sourcePath.getParent().resolve("fixture.iml"), "JAVA_MODULE");
            });
            ModuleRootModificationUtil.updateModel(module, model -> {
                model.addContentEntry(root).addSourceFolder(root, false);
                model.setSdk(sdk);
                model.getModuleExtension(LanguageLevelModuleExtension.class).setLanguageLevel(LanguageLevel.JDK_21);
            });
            if (lombokJar != null) {
                ModuleRootModificationUtil.addModuleLibrary(module, "Lombok", List.of(VfsUtil.getUrlForLibraryRoot(lombokJar.toFile())), List.of());
            }
        });
        return project;
    }

    private static void verify(Project project, VirtualFile javaFile, VirtualFile lombokFile) {
        check(ShowUsagesManager.getInstance(project) instanceof NativeShowUsagesAdapter, "Native adapter must be active");
        PsiJavaFile file = (PsiJavaFile)PsiManager.getInstance(project).findFile(javaFile);
        Editor editor = EditorFactory.getInstance().createEditor(Objects.requireNonNull(PsiDocumentManager.getInstance(project).getDocument(file)), project);
        try {
            var defaulted = target(editor, "class Defaulted", "Defaulted");
            expect(defaulted, file, "new Defaulted();", "Defaulted", true);
            expect(defaulted, file, "new Defaulted() {}", "Defaulted", true);
            expect(defaulted, file, "super();", "super", true);
            expect(defaulted, file, "= Defaulted::new", "Defaulted", true);
            expect(defaulted, file, "= Defaulted::new", "new", true);
            expect(defaulted, file, "new Defaulted[1]", "Defaulted", false);
            expect(defaulted, file, "Defaulted[]::new", "Defaulted", false);
            expect(defaulted, file, "Defaulted ordinary", "Defaulted", false);
            expect(defaulted, file, "Defaulted.field", "Defaulted", false);
            expect(defaulted, file, "new Wrapper<Defaulted>", "Defaulted", false);
            expect(defaulted, file, "Defaulted.class", "Defaulted", false);
            check(target(editor, "class Manual", "Manual") == null, "Handwritten-only class must not be enhanced");
            check(target(editor, "record Compact", "Compact") == null, "Compact canonical constructor is explicit");
            var record = target(editor, "record Recorded", "Recorded");
            expect(record, file, "new Recorded(2)", "Recorded", true);
            expect(record, file, "new Recorded()", "Recorded", false);
            expect(record, file, "this(1)", "this", true);
            verifyRules(project, usageAt(file, "new Defaulted();", "Defaulted"), usageAt(file, "Defaulted ordinary", "Defaulted"));
        } finally {
            EditorFactory.getInstance().releaseEditor(editor);
        }
        if (lombokFile != null) {
            verifyLombok(project, lombokFile);
        }
    }

    private static void verifyLombok(Project project, VirtualFile javaFile) {
        PsiJavaFile file = (PsiJavaFile)PsiManager.getInstance(project).findFile(javaFile);
        Editor editor = EditorFactory.getInstance().createEditor(Objects.requireNonNull(PsiDocumentManager.getInstance(project).getDocument(file)), project);
        try {
            var target = target(editor, "class Generated", "Generated");
            expect(target, file, "new Generated();", "Generated", true);
            expect(target, file, "new Generated(1)", "Generated", false);
            expect(target, file, "this();", "this", true);
        } finally {
            EditorFactory.getInstance().releaseEditor(editor);
        }
    }

    private static void verifyRules(Project project, UsageInfo constructorInfo, UsageInfo normalInfo) {
        var view = project.getService(UsageViewPopupManager.class).createUsageViewPopup(JavaLanguage.INSTANCE);
        try {
            var constructor = new ConstructorUsage(constructorInfo);
            var normal = new UsageInfo2UsageAdapter(normalInfo);
            check(!ReadWriteAccessUsage.class.isInstance(constructor), "Constructors must be independent of native read and write filters");
            check(UsageViewImpl.USAGE_COMPARATOR_BY_FILE_AND_OFFSET.compare(normal, constructor) < 0, "Constructor must not move ahead of an earlier usage");
            var grouping = new ConstructorUsageGroupingProvider().getActiveRules(project, view.getUsageViewSettings(), view.getPresentation());
            var groups = grouping[0].getParentGroupsFor(constructor, UsageTarget.EMPTY_ARRAY);
            check(groups.size() == 1 && groups.getFirst().getPresentableGroupText().isEmpty(), "Constructor group must not add a row label");
            check(grouping[0].getParentGroupsFor(normal, UsageTarget.EMPTY_ARRAY).isEmpty(), "Ordinary usage must keep its group");
            var provider = new ConstructorUsageRules();
            check(provider.createFilteringActions(view).length == 0, "Non-target views must not have the toggle");
            ConstructorUsageRules.enable(view);
            var toggle = (ToggleAction)provider.createFilteringActions(view)[0];
            var event = AnActionEvent.createEvent(toggle, DataContext.EMPTY_CONTEXT, null, ActionPlaces.UNKNOWN, ActionUiKind.NONE, null);
            check(toggle.isSelected(event) && provider.getActiveRules(project).length == 0, "Constructor filter must start enabled");
            toggle.setSelected(event, false);
            var filter = provider.getActiveRules(project)[0];
            check(!filter.isVisible(constructor, UsageTarget.EMPTY_ARRAY), "Turning off constructors must hide construction");
            check(filter.isVisible(normal, UsageTarget.EMPTY_ARRAY), "Turning off constructors must not hide ordinary usages");
            toggle.setSelected(event, true);
            check(view.isVisible(constructor), "Re-enabling constructors must restore constructor visibility");
        } finally {
            Disposer.dispose(view);
        }
    }

    private static void verifyNativeSearch(Project project, VirtualFile javaFile, String className, Map<String, Integer> expected) {
        var target = new AtomicReference<ImplicitConstructorTarget>();
        PsiJavaFile file = ReadAction.compute(() -> (PsiJavaFile)PsiManager.getInstance(project).findFile(javaFile));
        PsiClass sourceClass = ReadAction.compute(() -> Arrays.stream(file.getClasses())
                .filter(candidate -> className.equals(candidate.getName())).findFirst().orElseThrow());
        ApplicationManager.getApplication().invokeAndWait(() -> {
            var document = Objects.requireNonNull(PsiDocumentManager.getInstance(project).getDocument(file));
            Editor editor = EditorFactory.getInstance().createEditor(document, project);
            try {
                editor.getCaretModel().moveToOffset(ReadAction.compute(sourceClass::getTextOffset));
                target.set(targetForEditor(editor));
            } finally {
                EditorFactory.getInstance().releaseEditor(editor);
            }
        });
        var manager = new FindUsagesManager(project);
        var handler = ReadAction.compute(() -> manager.getFindUsagesHandler(sourceClass, OperationMode.USAGES_WITH_DEFAULT_OPTIONS));
        var options = ReadAction.compute(() -> new JavaClassFindUsagesOptions(GlobalSearchScope.fileScope(project, javaFile)));
        options.isSearchForTextOccurrences = false;
        List<Integer> constructorOffsets = new ArrayList<>();
        var searcher = ReadAction.compute(() ->
                FindUsagesManager.createUsageSearcher(handler, handler.getPrimaryElements(), handler.getSecondaryElements(), options));
        ImplicitConstructorTarget constructorTarget = Objects.requireNonNull(target.get());
        ProgressManager.getInstance().runProcess(() -> searcher.generate(usage -> ReadAction.compute(() -> {
            if (usage instanceof UsageInfo2UsageAdapter adapter && constructorTarget.matches(adapter.getUsageInfo())) {
                constructorOffsets.add(adapter.getUsageInfo().getNavigationOffset());
            }
            return true;
        })), new EmptyProgressIndicator());
        String source = ReadAction.compute(file::getText);
        expected.forEach((snippet, count) -> expectNativeResult(source, constructorOffsets, snippet, count));
    }

    private static void expectNativeResult(String source, List<Integer> constructorOffsets, String snippet, int expectedCount) {
        int start = source.indexOf(snippet);
        check(start >= 0, "Missing test fixture: " + snippet);
        long count = constructorOffsets.stream().filter(offset -> offset >= start && offset < start + snippet.length()).count();
        check(count == expectedCount, "Expected " + expectedCount + " native result(s) at " + snippet + ", got " + count + " (positions " + constructorOffsets + ")");
    }

    private static void verifyPopup(Project project, VirtualFile javaFile) throws Exception {
        var done = new CompletableFuture<Void>();
        var stage = new AtomicInteger();
        var destination = new AtomicInteger(-1);
        ApplicationManager.getApplication().invokeAndWait(() -> {
            PsiJavaFile file = (PsiJavaFile)PsiManager.getInstance(project).findFile(javaFile);
            PsiClass sourceClass = ReadAction.compute(() -> file.getClasses()[0]);
            int offset = ReadAction.compute(sourceClass::getTextOffset);
            var descriptor = new OpenFileDescriptor(project, javaFile, offset);
            Editor editor = Objects.requireNonNull(FileEditorManager.getInstance(project).openTextEditor(descriptor, true));
            ShowUsagesAction.startFindUsagesWithResult(sourceClass, JBPopupFactory.getInstance().guessBestPopupLocation(editor), editor,
                    GlobalSearchScope.fileScope(project, javaFile));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
            new Timer(100, event -> {
                var timer = (Timer)event.getSource();
                try {
                    if (stage.get() == 3 && editor.getCaretModel().getOffset() == destination.get()) {
                        timer.stop();
                        done.complete(null);
                    } else if (System.nanoTime() > deadline) {
                        timer.stop();
                        done.completeExceptionally(new AssertionError("Native popup did not pass GUI check stage " + stage.get()));
                    } else if (stage.get() < 3) {
                        advancePopup(stage, destination);
                    }
                } catch (RuntimeException | AssertionError error) {
                    timer.stop();
                    done.completeExceptionally(error);
                }
            }).start();
        });
        done.get(25, TimeUnit.SECONDS);
    }

    private static void advancePopup(AtomicInteger stage, AtomicInteger destination) {
        for (Window window : Window.getWindows()) {
            var popup = PopupUtil.getPopupFor(window);
            if (popup == null || !popup.isVisible()) {
                continue;
            }
            for (JTable table : UIUtil.uiTraverser(popup.getContent()).filter(JTable.class)) {
                if (table.getColumnCount() != 4 || table.getRowCount() < 2) {
                    continue;
                }
                var buttons = UIUtil.uiTraverser(popup.getContent()).filter(ActionButton.class).toList();
                var toggle = buttons.stream().filter(button -> "Show Constructor Usages".equals(button.getAction().getTemplateText())).findFirst();
                var names = buttons.stream().map(button -> button.getAction().getTemplateText()).toList();
                if (toggle.isPresent() && names.containsAll(List.of("Show Read Access", "Show Write Access"))) {
                    checkPopupContents(popup, table, toggle.get(), stage, destination);
                    return;
                }
            }
        }
    }

    private static void checkPopupContents(JBPopup popup, JTable table, ActionButton toggle, AtomicInteger stage, AtomicInteger destination) {
        boolean seenOrdinary = false;
        boolean ordinaryBeforeConstructor = false;
        int firstConstructorRow = -1;
        int previousOffset = -1;
        ConstructorUsage firstConstructor = null;
        for (int i = 0; i < table.getRowCount(); i++) {
            if (table.getValueAt(i, 0) instanceof UsageNode node && node.getUsage() instanceof UsageInfo2UsageAdapter result) {
                int offset = result.getNavigationOffset();
                check(offset >= previousOffset, "The native popup must preserve source order for same-file results");
                previousOffset = offset;
                if (result instanceof ConstructorUsage constructor) {
                    check(Arrays.stream(node.getPath()).anyMatch(path -> path instanceof GroupNode group && group.getGroup() != null
                            && group.getGroup().getPresentableGroupText().isEmpty()), "Constructor group must not add a row label");
                    if (firstConstructor == null) {
                        firstConstructor = constructor;
                        firstConstructorRow = i;
                    }
                    ordinaryBeforeConstructor |= seenOrdinary;
                } else {
                    seenOrdinary = true;
                }
            }
        }
        if (stage.get() == 0 && ordinaryBeforeConstructor || stage.get() == 1 && seenOrdinary && firstConstructor == null) {
            stage.incrementAndGet();
            toggle.click();
        } else if (stage.get() == 2 && ordinaryBeforeConstructor) {
            destination.set(firstConstructor.getNavigationOffset());
            stage.incrementAndGet();
            table.setRowSelectionInterval(firstConstructorRow, firstConstructorRow);
            popup.closeOk(null);
        }
    }

    private static ImplicitConstructorTarget target(Editor editor, String snippet, String identifier) {
        String source = editor.getDocument().getText();
        editor.getCaretModel().moveToOffset(source.indexOf(snippet) + snippet.indexOf(identifier));
        return targetForEditor(editor);
    }

    private static ImplicitConstructorTarget targetForEditor(Editor editor) {
        return ReadAction.compute(() -> ImplicitConstructorTarget.atDeclaration(editor));
    }

    private static void expect(ImplicitConstructorTarget target, PsiJavaFile file, String snippet, String identifier, boolean expected) {
        check(target != null, "Expected an eligible class for " + snippet);
        UsageInfo info = usageAt(file, snippet, identifier);
        boolean actual = ReadAction.compute(() -> target.matches(info));
        check(actual == expected, "Classification mismatch for " + snippet + " / " + identifier + ": " + actual);
    }

    private static UsageInfo usageAt(PsiJavaFile file, String snippet, String identifier) {
        return ReadAction.compute(() -> {
            int offset = file.getText().indexOf(snippet) + snippet.indexOf(identifier);
            PsiElement leaf = Objects.requireNonNull(file.findElementAt(offset));
            return new UsageInfo(leaf, 0, identifier.length());
        });
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
