# Maniac Shop Addon (scaffold)

This folder follows the HollowEngine addon layout shown in the request:
- `src/main/resources/META-INF/plugin.properties` — addon descriptor
- `src/main/kotlin/.../ManiacShopAddon.kt` — entrypoint
- `build.gradle.kts` — addon-local build settings

It is a source scaffold. To build it as a real HollowEngine addon jar, place this module into a HollowEngine project that provides the HollowEngine Gradle addon environment (`./gradlew buildAddons`, addon classpath, etc.). ManiacCore's NeoForge mod build does not include HollowEngine addon toolchain.
