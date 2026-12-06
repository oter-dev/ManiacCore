import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm")
}

group = "dev.oter.maniacaddon"
version = project.findProperty("mod_version") ?: "1.0.0"

base.archivesName.set("maniac-emotes-addon")

java.toolchain.languageVersion.set(JavaLanguageVersion.of(21))

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

repositories {
    mavenCentral()
}

evaluationDependsOn(":")

dependencies {
    compileOnly(project(":")) {
        isTransitive = false
    }
    // Дает аддону доступ к классам Minecraft, NeoForge и LWJGL из корневого проекта
    compileOnly(files(rootProject.configurations.getByName("compileClasspath")))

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