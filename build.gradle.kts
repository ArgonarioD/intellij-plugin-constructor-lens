import org.gradle.api.file.RegularFile
import org.gradle.api.provider.Provider

plugins {
    kotlin("jvm") version "2.3.21"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "tech.argonariod.extension.intellij"
version = "0.2.1"

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

fun resolveIdeaHome(location: String): File = file(location).let { root -> root.resolve("Contents").takeIf { it.isDirectory } ?: root }

val localIdeaSdk = providers.gradleProperty("ideaHome").orElse(providers.environmentVariable("IDEA_HOME")).map(::resolveIdeaHome)
    .orNull
val testIdeaHome = providers.gradleProperty("testIdeaHome").map(::resolveIdeaHome)

kotlin {
    jvmToolchain(21)
    sourceSets.main { kotlin.srcDir("src/shared/kotlin") }
}

dependencies {
    intellijPlatform {
        if (localIdeaSdk == null) intellijIdea("2026.1.1") else local(localIdeaSdk)
        bundledPlugin("com.intellij.java")
        bundledPlugin("org.jetbrains.kotlin")
    }
}

intellijPlatform {
    instrumentCode = false
    buildSearchableOptions = false
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "261.23567.138"
            untilBuild = "263.*"
        }
    }
}

val integrationTest = sourceSets.create("integrationTest") {
    compileClasspath += sourceSets.main.get().let { it.output + it.compileClasspath }
}

tasks.named<JavaCompile>(integrationTest.compileJavaTaskName) {
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:deprecation", "-Xlint:unchecked"))
}

val integrationTestPlugin = tasks.register<Jar>("integrationTestPlugin") {
    description = "Packages the standalone Constructor Lens integration-test plugin."
    from(integrationTest.output.classesDirs)
    // Use the test resources directly; the platform plugin injects the production descriptor into processed resources.
    from(integrationTest.resources)
    archiveClassifier = "integration-test"
}

val releaseArchive: Provider<RegularFile> = tasks.buildPlugin.flatMap { it.archiveFile }
val testArchive = integrationTestPlugin.flatMap { it.archiveFile }

fun registerIdeTest(taskName: String, gui: Boolean) = tasks.register<Exec>(taskName) {
    group = "verification"
    description = if (gui) "Runs the native Show Usages GUI integration test." else "Runs constructor search and filtering tests in a headless IDE."
    dependsOn(tasks.buildPlugin, integrationTestPlugin)
    val lombokJar = providers.gradleProperty("lombokJar").orElse("")
    val sandbox = layout.buildDirectory.dir("integration-test-ide")
    val launcher = layout.projectDirectory.file("scripts/run_integration_test.py")
    doFirst {
        val home = testIdeaHome.orNull ?: intellijPlatform.platformPath.toFile()
        commandLine(
            "python3", launcher.asFile, home, sandbox.get().asFile, releaseArchive.get().asFile, testArchive.get().asFile,
            lombokJar.get(), gui.toString(), "modern",
        )
    }
}

val headlessIntegrationTest = registerIdeTest("integrationTest", gui = false)
registerIdeTest("guiIntegrationTest", gui = true)
tasks.check { dependsOn(headlessIntegrationTest) }
