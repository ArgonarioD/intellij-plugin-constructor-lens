import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
    kotlin("jvm")
    id("org.jetbrains.intellij.platform")
}

group = rootProject.group
version = "0.1.2"

repositories {
    mavenCentral()
    intellijPlatform { defaultRepositories() }
}

val legacyIdeaHome = providers.gradleProperty("legacyIdeaHome").map { rootProject.file(it) }
base.archivesName = rootProject.name

tasks.processResources {
    from(rootProject.layout.projectDirectory.file("src/main/resources/META-INF/pluginIcon.svg")) {
        into("META-INF")
    }
}

kotlin {
    jvmToolchain(21)
    sourceSets.main { kotlin.srcDir(rootProject.file("src/shared/kotlin")) }
    compilerOptions {
        // IDEA 2024.1 supplies Kotlin stdlib 1.9; keep that runtime ABI without bundling another stdlib.
        apiVersion = KotlinVersion.KOTLIN_1_9
        freeCompilerArgs.addAll("-Xjdk-release=17", "-Xsuppress-version-warnings")
    }
}

tasks.withType<KotlinJvmCompile>().configureEach {
    compilerOptions.jvmTarget = JvmTarget.JVM_17
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 17
    options.encoding = "UTF-8"
}

dependencies {
    intellijPlatform {
        val home = legacyIdeaHome.orNull
        if (home == null) intellijIdeaUltimate("2024.1") else local(home)
        bundledPlugin("com.intellij.java")
    }
}

val legacyIdeBuilds = listOf("2024.1", "2024.1.7", "2024.2", "2024.3", "2025.1", "2025.2", "2025.3", "2026.1")

intellijPlatform {
    projectName = rootProject.name
    instrumentCode = false
    buildSearchableOptions = false
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "241.14494.240"
            untilBuild = "261.22158.277" // IDEA 2026.1 GA; Modern starts at 2026.1.1.
        }
    }
    pluginVerification.ides {
        legacyIdeBuilds.forEach { create("IU", it) }
    }
}

val integrationTest = sourceSets.create("integrationTest") {
    java.srcDir(rootProject.file("src/integrationTest/java"))
    compileClasspath += sourceSets.main.get().let { it.output + it.compileClasspath }
}

val integrationTestPlugin = tasks.register<Jar>("integrationTestPlugin") {
    description = "Packages the Legacy integration-test plugin."
    from(integrationTest.output.classesDirs, rootProject.file("src/integrationTest/resources"))
    archiveClassifier = "integration-test"
}

val releaseArchive = tasks.buildPlugin.flatMap { it.archiveFile }
val testArchive = integrationTestPlugin.flatMap { it.archiveFile }

fun registerIdeTest(taskName: String, gui: Boolean) = tasks.register<Exec>(taskName) {
    group = "verification"
    description = if (gui) "Verifies the Legacy Show Usages popup." else "Verifies Legacy Java constructor searches."
    dependsOn(tasks.buildPlugin, integrationTestPlugin)
    val testHome = providers.gradleProperty("legacyTestIdeaHome").map { rootProject.file(it) }
    val lombokJar = providers.gradleProperty("lombokJar").orElse("")
    val sandbox = layout.buildDirectory.dir("integration-test-ide")
    doFirst {
        val root = testHome.orNull ?: intellijPlatform.platformPath.toFile()
        val home = root.resolve("Contents").takeIf { it.isDirectory } ?: root
        commandLine("python3", rootProject.file("scripts/run_integration_test.py"), home, sandbox.get().asFile,
            releaseArchive.get().asFile, testArchive.get().asFile, lombokJar.get(), gui.toString(), "legacy")
    }
}

val headlessIntegrationTest = registerIdeTest("integrationTest", gui = false)
registerIdeTest("guiIntegrationTest", gui = true)
tasks.check { dependsOn(headlessIntegrationTest) }
