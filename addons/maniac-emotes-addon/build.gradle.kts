import org.gradle.api.tasks.SourceSetContainer
import org.gradle.kotlin.dsl.getByType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm")
}

group = "dev.oter.maniacaddon"
version = project.findProperty("mod_version") ?: "2.0.0"

base.archivesName.set("oter-emotes")

java.toolchain.languageVersion.set(JavaLanguageVersion.of(21))

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    compileOnly(project(":"))
    compileOnly(files(rootProject.extensions.getByType<SourceSetContainer>().named("main").get().runtimeClasspath))
    compileOnly("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.1")
    compileOnly("com.google.code.gson:gson:2.11.0")
}

tasks.processResources {
    val ver = project.version.toString()
    inputs.property("version", ver)
    filesMatching("META-INF/plugin.properties") {
        expand("version" to ver)
    }
}