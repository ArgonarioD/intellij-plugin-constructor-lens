package tech.argonariod.extension.intellij.constructorlens;

import com.intellij.find.actions.ShowUsagesAction;
import com.intellij.find.actions.ShowUsagesManager;
import com.intellij.find.findUsages.FindUsagesHandlerFactory.OperationMode;
import com.intellij.find.findUsages.FindUsagesManager;
import com.intellij.find.findUsages.JavaClassFindUsagesOptions;
import com.intellij.ide.impl.OpenProjectTask;
import com.intellij.ide.trustedProjects.TrustedProjects;
import com.intellij.ide.trustedProjects.TrustedProjectsLocator;
import com.intellij.lang.java.JavaLanguage;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.IdeActions;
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
import com.intellij.openapi.options.advanced.AdvancedSettings;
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
import com.intellij.psi.PsiFile;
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
import tech.argonariod.extension.intellij.constructorlens.platform.HideConstructors;
import tech.argonariod.extension.intellij.constructorlens.platform.NativeShowUsagesAdapter;

import javax.swing.JTable;
import javax.swing.Timer;
import java.awt.Window;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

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
            class InvalidDefaultCall { Defaulted value = new Defaulted(123); }
            record Person(String name, int age) {
                Person() { this("guest", 21); }
            }
            class PersonUses {
                int readAge(Person person) { return person.age(); }
                java.util.function.BiFunction<String, Integer, Person> factory = Person::new;
                Object call() { return java.util.List.of(new Person("Ada", 37), new Person("Lin", 42), new Person()); }
            }
            record LogEntry(int code, String... labels) {}
            class LogUses {
                String[] readLabels(LogEntry entry) { return entry.labels(); }
                LogEntry tags = new LogEntry(503, "network", "retry");
                LogEntry empty = new LogEntry(404);
            }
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
            @lombok.Value
            class Metric {
                static final int CONSTANT = 9;
                int initialized = 100;
                String label;
                int count;
            }
            class MetricUses {
                int readCount(Metric value) { return value.getCount(); }
                Metric call() { return new Metric("hits", 57); }
            }
            @lombok.AllArgsConstructor
            @lombok.NoArgsConstructor(force = true)
            class AllArguments {
                String label;
                final int total;
                AllArguments(long ignored) { this("default", 631); }
            }
            class AllArgumentsUses {
                int readTotal(AllArguments value) { return value.total; }
                AllArguments generated() { return new AllArguments("sum", 853); }
                AllArguments noArgs() { return new AllArguments(); }
                AllArguments handwritten() { return new AllArguments(974L); }
            }
            @lombok.RequiredArgsConstructor
            class RequiredArguments {
                int optional;
                final int initialized = 100;
                @lombok.NonNull String tag;
                final long duration;
            }
            class RequiredArgumentsUses {
                long readDuration(RequiredArguments value) { return value.duration; }
                RequiredArguments generated() { return new RequiredArguments("batch", 289L); }
            }
            @lombok.Data
            class Payload {
                private final String description;
            }
            class PayloadUses {
                String readDescription(Payload value) { return value.getDescription(); }
                Payload generated() { return new Payload("details"); }
            }
            """;

    private static final String KOTLIN_SAMPLE = """
            open class Customer(val label: String, val credit: Int = 18) {
                constructor(number: Long) : this("legacy", 912)
            }
            class Premium : Customer("premium", 614)
            fun readCustomer(value: Customer) = value.credit
            fun Customer(flag: Boolean): Customer = error("not a constructor")
            fun createCustomers() {
                Customer("Ada", 376)
                Customer(credit = 482, label = "Lin")
                Customer("default")
                Customer(73L)
                Customer(false)
            }
            """;

    @Override
    public boolean isHeadless() {
        return Boolean.getBoolean("java.awt.headless");
    }

    public String getCommandName() {
        return "constructor-lens-integration-test";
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
            Path narrowPath = Files.writeString(sourcePath.resolve("ScopeFixture.java"), "class ScopeFixture {\n    Defaulted first;\n    Defaulted second;\n}\n");
            int baseline = ApplicationInfo.getInstance().getBuild().getBaselineVersion();
            boolean modern = args.get(3).equals("modern");
            Path kotlinPath = modern ? Files.writeString(sourcePath.resolve("Customers.kt"), KOTLIN_SAMPLE) : null;
            Path lombokJar = args.size() > 4 ? Path.of(args.get(4)) : null;
            Path lombokPath = lombokJar == null ? null : Files.writeString(sourcePath.resolve("Generated.java"), LOMBOK_SAMPLE);
            Project project = openProject(sourcePath, lombokJar, kotlinPath != null);
            DumbService.getInstance(project).waitForSmartMode();
            VirtualFile sample = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(samplePath);
            VirtualFile kotlin = kotlinPath == null ? null : LocalFileSystem.getInstance().refreshAndFindFileByNioFile(kotlinPath);
            VirtualFile lombok = lombokPath == null ? null : LocalFileSystem.getInstance().refreshAndFindFileByNioFile(lombokPath);
            ApplicationManager.getApplication().invokeAndWait(() -> verify(project, Objects.requireNonNull(sample), lombok));
            verifyNativeSearch(project, sample, "Defaulted", Map.of("new Defaulted();", 1, "new Defaulted() {}", 1, "Defaulted::new", 1));
            verifyNativeSearch(project, sample, "Recorded", Map.of("new Recorded(2)", 1, "this(1)", 1));
            if (lombok != null) {
                // 2025.3 doesn't search generated constructors separately when the target is a class.
                boolean searchConstructors = baseline >= 261;
                verifyNativeSearch(project, lombok, "Generated", Map.of("new Generated();", 1, "this();", searchConstructors ? 1 : 0));
                verifyNativeSearch(project, lombok, "AllArguments", Map.of("new AllArguments(\"sum\", 853)", 1,
                        "new AllArguments()", 1, "new AllArguments(974L)", 0));
            }
            if (!isHeadless()) {
                var narrow = Objects.requireNonNull(LocalFileSystem.getInstance().refreshAndFindFileByNioFile(narrowPath));
                verifyPopup(project, sample, null, Set.of(), narrow);
                verifyPopup(project, sample, null, Set.of());
                verifyPopup(project, sample, "age", Set.of("21", "37", "42"));
                if (baseline < 253) verifyPagination(project, sample);
                verifyPopup(project, sample, "labels", Set.of("\"network\", \"retry\""));
                if (kotlinPath != null) {
                    verifyPopup(project, Objects.requireNonNull(kotlin), "Customer", Set.of("this|(", "Customer|(\"premium\"", "Customer|(\"Ada\"",
                            "Customer|(credit = 482", "Customer|(\"default\""));
                    verifyPopup(project, kotlin, "credit", Set.of("912", "614", "376", "482"));
                }
                if (lombok != null) {
                    verifyPopup(project, lombok, "count", Set.of("57"));
                    verifyPopup(project, lombok, "total", Set.of("631", "853"));
                    verifyPopup(project, lombok, "duration", Set.of("289L"));
                    verifyPopup(project, lombok, "description", Set.of("\"details\""));
                }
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
    private static Project openProject(Path sourcePath, Path lombokJar, boolean kotlin) {
        var projectManager = ProjectManagerEx.getInstanceEx();
        Path fixture = sourcePath.getParent();
        TrustedProjects.INSTANCE.setProjectTrusted(TrustedProjectsLocator.Companion.locateProject(fixture, null), true);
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
                model.getModuleExtension(LanguageLevelModuleExtension.class).setLanguageLevel(LanguageLevel.JDK_17);
            });
            if (lombokJar != null) {
                ModuleRootModificationUtil.addModuleLibrary(module, "Lombok", List.of(VfsUtil.getUrlForLibraryRoot(lombokJar.toFile())), List.of());
            }
            if (kotlin) {
                var stdlib = Path.of(System.getProperty("idea.home.path"), "plugins", "Kotlin", "kotlinc", "lib", "kotlin-stdlib.jar");
                ModuleRootModificationUtil.addModuleLibrary(module, "Kotlin stdlib", List.of(VfsUtil.getUrlForLibraryRoot(stdlib.toFile())), List.of());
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
            expect(defaulted, file, "new Defaulted(123)", "Defaulted", false);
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
            check(groups.size() == 1 && groups.get(0).getPresentableGroupText().isEmpty(), "Constructor group must not add a row label");
            check(grouping[0].getParentGroupsFor(normal, UsageTarget.EMPTY_ARRAY).isEmpty(), "Ordinary usage must keep its group");
            var filter = HideConstructors.INSTANCE;
            check(!filter.isVisible(constructor, UsageTarget.EMPTY_ARRAY), "Turning off constructors must hide construction");
            check(filter.isVisible(normal, UsageTarget.EMPTY_ARRAY), "Turning off constructors must not hide ordinary usages");
        } finally {
            Disposer.dispose(view);
        }
    }

    private static void verifyNativeSearch(Project project, VirtualFile javaFile, String className, Map<String, Integer> expected) {
        var target = new AtomicReference<ImplicitConstructorTarget>();
        ApplicationManager.getApplication().invokeAndWait(() -> {
            PsiJavaFile file = javaPsiFile(project, javaFile);
            var document = Objects.requireNonNull(PsiDocumentManager.getInstance(project).getDocument(file));
            Editor editor = EditorFactory.getInstance().createEditor(document, project);
            try {
                editor.getCaretModel().moveToOffset(ReadAction.compute(() -> findClass(file, className).getTextOffset()));
                target.set(targetForEditor(editor));
            } finally {
                EditorFactory.getInstance().releaseEditor(editor);
            }
        });
        var manager = new FindUsagesManager(project);
        List<Integer> constructorOffsets = new ArrayList<>();
        var searcher = ReadAction.compute(() -> {
            var source = findClass(javaPsiFile(project, javaFile), className);
            var handler = Objects.requireNonNull(manager.getFindUsagesHandler(source, OperationMode.USAGES_WITH_DEFAULT_OPTIONS));
            var options = new JavaClassFindUsagesOptions(GlobalSearchScope.fileScope(project, javaFile));
            options.isSearchForTextOccurrences = false;
            return FindUsagesManager.createUsageSearcher(handler, handler.getPrimaryElements(), handler.getSecondaryElements(), options);
        });
        ImplicitConstructorTarget constructorTarget = Objects.requireNonNull(target.get());
        ProgressManager.getInstance().runProcess(() -> searcher.generate(usage -> ReadAction.compute(() -> {
            if (usage instanceof UsageInfo2UsageAdapter adapter && constructorTarget.matches(adapter.getUsageInfo())) {
                constructorOffsets.add(adapter.getUsageInfo().getNavigationOffset());
            }
            return true;
        })), new EmptyProgressIndicator());
        String source = ReadAction.compute(() -> javaPsiFile(project, javaFile).getText());
        expected.forEach((snippet, count) -> expectNativeResult(source, constructorOffsets, snippet, count));
    }

    private static PsiJavaFile javaPsiFile(Project project, VirtualFile file) {
        return (PsiJavaFile)Objects.requireNonNull(PsiManager.getInstance(project).findFile(file));
    }

    private static PsiClass findClass(PsiJavaFile file, String className) {
        return Arrays.stream(file.getClasses()).filter(candidate -> className.equals(candidate.getName())).findFirst().orElseThrow();
    }

    private static void expectNativeResult(String source, List<Integer> constructorOffsets, String snippet, int expectedCount) {
        int start = source.indexOf(snippet);
        check(start >= 0, "Missing test fixture: " + snippet);
        long count = constructorOffsets.stream().filter(offset -> offset >= start && offset < start + snippet.length()).count();
        check(count == expectedCount, "Expected " + expectedCount + " native result(s) at " + snippet + ", got " + count + " (positions " + constructorOffsets + ")");
    }

    private static void verifyPopup(Project project, VirtualFile sourceFile, String declaration, Set<String> usages) throws Exception {
        verifyPopup(project, sourceFile, declaration, usages, null);
    }

    private static void verifyPopup(Project project, VirtualFile sourceFile, String declaration, Set<String> usages, VirtualFile narrowScope) throws Exception {
        var done = new CompletableFuture<Void>();
        var stage = new AtomicInteger(narrowScope == null ? 0 : -1);
        var destination = new AtomicInteger(-1);
        var lastPopup = new AtomicReference<>(narrowScope == null ? "No usages table" : "Waiting for the out-of-scope row");
        ApplicationManager.getApplication().invokeAndWait(() -> {
            PsiFile file = Objects.requireNonNull(PsiManager.getInstance(project).findFile(sourceFile));
            PsiClass sourceClass = declaration == null ? ReadAction.compute(() -> ((PsiJavaFile)file).getClasses()[0]) : null;
            int offset = ReadAction.compute(() -> sourceClass != null ? sourceClass.getTextOffset() : file.getText().indexOf(declaration));
            Map<Integer, Integer> expectedRanges = ReadAction.compute(() -> usages.stream().collect(Collectors.toMap(
                    value -> file.getText().indexOf(value.replace("|", "")), value -> value.contains("|") ? value.indexOf('|') : value.length())));
            var descriptor = new OpenFileDescriptor(project, sourceFile, offset);
            Editor editor = Objects.requireNonNull(FileEditorManager.getInstance(project).openTextEditor(descriptor, true));
            if (sourceClass != null) {
                ShowUsagesAction.startFindUsagesWithResult(sourceClass, JBPopupFactory.getInstance().guessBestPopupLocation(editor), editor,
                        GlobalSearchScope.fileScope(project, narrowScope == null ? sourceFile : narrowScope));
            } else {
                var actions = ActionManager.getInstance();
                actions.tryToExecute(actions.getAction(IdeActions.ACTION_GOTO_DECLARATION), null, editor.getContentComponent(), ActionPlaces.UNKNOWN, true);
            }
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
            new Timer(100, event -> {
                var timer = (Timer)event.getSource();
                try {
                    if (stage.get() == 3 && ReadAction.compute(() -> editor.getCaretModel().getOffset()) == destination.get()) {
                        timer.stop();
                        done.complete(null);
                    } else if (System.nanoTime() > deadline) {
                        timer.stop();
                        done.completeExceptionally(new AssertionError("Native popup stage " + stage.get() + " for " + declaration + "; " + lastPopup.get()));
                    } else if (stage.get() < 3) {
                        advancePopup(stage, destination, expectedRanges, lastPopup);
                    }
                } catch (RuntimeException | AssertionError error) {
                    timer.stop();
                    done.completeExceptionally(error);
                }
            }).start();
        });
        done.get(25, TimeUnit.SECONDS);
    }

    private static void advancePopup(AtomicInteger stage, AtomicInteger destination, Map<Integer, Integer> expectedRanges, AtomicReference<String> lastPopup) {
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
                var rows = new ArrayList<String>();
                int separatorRow = -1;
                for (int i = 0; i < table.getRowCount(); i++) {
                    if (table.getValueAt(i, 0) instanceof UsageNode node) {
                        if (node.getUsage() instanceof UsageInfo2UsageAdapter usage) {
                            rows.add(usage.getClass().getSimpleName() + " at " + usage.getNavigationOffset());
                        } else {
                            separatorRow = i;
                        }
                    }
                }
                if (stage.get() == -1) {
                    if (rows.size() == 2 && separatorRow >= 0) {
                        // ScopeFixture contains only two ordinary references; constructor usages are all outside this file.
                        stage.set(0);
                        table.setRowSelectionInterval(separatorRow, separatorRow);
                        popup.closeOk(null);
                        return;
                    }
                    continue;
                }
                lastPopup.set("Expected constructor offsets " + expectedRanges.keySet() + "; rows " + rows + "; buttons " + names
                        + toggle.map(button -> "; constructor filter selected: " + isConstructorFilterSelected(button)).orElse(""));
                if (toggle.isPresent()) {
                    checkPopupContents(popup, table, toggle.get(), stage, destination, expectedRanges);
                    return;
                }
            }
        }
    }

    private static boolean isConstructorFilterSelected(ActionButton button) {
        var action = (ToggleAction)button.getAction();
        return action.isSelected(constructorFilterEvent(action));
    }

    @SuppressWarnings("removal") // IDEA 2024.1 does not have AnActionEvent.createEvent.
    private static AnActionEvent constructorFilterEvent(ToggleAction action) {
        return AnActionEvent.createFromAnAction(action, null, ActionPlaces.UNKNOWN, DataContext.EMPTY_CONTEXT);
    }

    private static void verifyPagination(Project project, VirtualFile sourceFile) throws Exception {
        String pageSizeKey = "ide.usages.page.size";
        int originalPageSize = AdvancedSettings.getInt(pageSizeKey);
        var done = new CompletableFuture<Void>();
        ApplicationManager.getApplication().invokeAndWait(() -> {
            AdvancedSettings.setInt(pageSizeKey, 2);
            var file = (PsiJavaFile)Objects.requireNonNull(PsiManager.getInstance(project).findFile(sourceFile));
            PsiClass sourceClass = ReadAction.compute(() -> file.getClasses()[0]);
            int offset = ReadAction.compute(sourceClass::getTextOffset);
            var descriptor = new OpenFileDescriptor(project, sourceFile, offset);
            Editor editor = Objects.requireNonNull(FileEditorManager.getInstance(project).openTextEditor(descriptor, true));
            ShowUsagesAction.startFindUsagesWithResult(sourceClass, JBPopupFactory.getInstance().guessBestPopupLocation(editor), editor,
                    GlobalSearchScope.fileScope(project, sourceFile));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
            new Timer(100, event -> {
                var timer = (Timer)event.getSource();
                try {
                    if (System.nanoTime() > deadline) throw new AssertionError("Native popup did not load the next page");
                    if (advancePagination()) {
                        timer.stop();
                        done.complete(null);
                    }
                } catch (RuntimeException | AssertionError error) {
                    timer.stop();
                    done.completeExceptionally(error);
                }
            }).start();
        });
        try {
            done.get(20, TimeUnit.SECONDS);
        } finally {
            ApplicationManager.getApplication().invokeAndWait(() -> AdvancedSettings.setInt(pageSizeKey, originalPageSize));
        }
    }

    private static boolean advancePagination() {
        for (Window window : Window.getWindows()) {
            JBPopup popup = PopupUtil.getPopupFor(window);
            if (popup == null || !popup.isVisible()) continue;
            for (JTable table : UIUtil.uiTraverser(popup.getContent()).filter(JTable.class)) {
                if (table.getColumnCount() != 4 || table.getRowCount() < 3) continue;
                int usageCount = 0;
                int moreRow = -1;
                for (int i = 0; i < table.getRowCount(); i++) {
                    if (table.getValueAt(i, 0) instanceof UsageNode node) {
                        if (node.getUsage() instanceof UsageInfo2UsageAdapter) usageCount++;
                        else moreRow = i;
                    }
                }
                if (usageCount == 2 && moreRow >= 0) {
                    table.setRowSelectionInterval(moreRow, moreRow);
                    popup.closeOk(null);
                    return false;
                } else if (usageCount >= 4) {
                    boolean filterPresent = UIUtil.uiTraverser(popup.getContent()).filter(ActionButton.class).toList().stream()
                            .anyMatch(button -> "Show Constructor Usages".equals(button.getAction().getTemplateText()));
                    check(filterPresent, "The constructor filter must be present on the next page");
                    popup.cancel();
                    return true;
                }
            }
        }
        return false;
    }

    private static void checkPopupContents(JBPopup popup, JTable table, ActionButton toggle, AtomicInteger stage, AtomicInteger destination,
                                           Map<Integer, Integer> expectedRanges) {
        boolean seenOrdinary = false;
        boolean ordinaryBeforeConstructor = false;
        int firstConstructorRow = -1;
        var previousOffsets = new HashMap<VirtualFile, Integer>();
        ConstructorUsage firstConstructor = null;
        Set<Integer> constructorOffsets = new HashSet<>();
        for (int i = 0; i < table.getRowCount(); i++) {
            if (table.getValueAt(i, 0) instanceof UsageNode node && node.getUsage() instanceof UsageInfo2UsageAdapter result) {
                int offset = result.getNavigationOffset();
                Integer previousOffset = previousOffsets.put(result.getFile(), offset);
                check(previousOffset == null || offset >= previousOffset, "The native popup must preserve source order for same-file results");
                if (result instanceof ConstructorUsage constructor) {
                    check(constructorOffsets.add(offset), "Duplicate constructor result at " + offset);
                    if (!expectedRanges.isEmpty()) {
                        var length = expectedRanges.get(offset);
                        check(length != null, "Unexpected constructor argument at " + offset);
                        var range = constructor.getNavigationRange();
                        check(range.getStartOffset() == offset && range.getEndOffset() == offset + length, "Incorrect argument highlight at " + offset);
                    }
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
        boolean ready = expectedRanges.isEmpty() ? ordinaryBeforeConstructor : seenOrdinary && constructorOffsets.equals(expectedRanges.keySet());
        if (stage.get() == 0 && ready || stage.get() == 1 && seenOrdinary && firstConstructor == null) {
            stage.incrementAndGet();
            toggle.click();
            check(isConstructorFilterSelected(toggle) == (stage.get() == 2), "Constructor button did not change the filter at stage " + stage.get());
        } else if (stage.get() == 2 && ready) {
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
