# ManiacCore — Руководство по созданию аддонов

**ManiacCore** использует модульную систему аддонов (вдохновленную архитектурой HollowEngine). Это позволяет разрабатывать любые механики (магазины, эмоции, квесты, способности маньяка, генераторы) в виде изолированных модулей, которые автоматически компилируются и загружаются ядром.

При этом **вам не нужно изменять файлы самого ядра (`settings.gradle` или корневой `build.gradle`)** — система автоматически сканирует папку `addons/` и подключает любые новые папки.

---

## 📂 Структура аддона

Каждый аддон располагается в собственной папке внутри каталога `addons/` в корне проекта:

```text
ManiacCore/
└── addons/
    └── maniac-my-addon/
        ├── build.gradle
        └── src/main/
            ├── resources/
            │   └── META-INF/plugin.properties
            └── kotlin/
                └── dev/oter/myaddon/
                    ├── MyAddonEntrypoint.kt
                    └── ...
```

---

## 🛠️ Пошаговое руководство: Создание нового аддона

### Шаг 1. Создайте папку и `build.gradle`
Создайте папку `addons/maniac-my-addon/` и положите в неё файл **`build.gradle`** (на чистом Groovy):

```groovy
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id 'org.jetbrains.kotlin.jvm'
}

group = 'dev.oter.maniacaddon'
version = '1.0.0'
base.archivesName = 'maniac-my-addon'

java.toolchain.languageVersion = JavaLanguageVersion.of(21)
compileKotlin.compilerOptions.jvmTarget = JvmTarget.JVM_21

repositories {
    mavenCentral()
}

// Даёт аддону доступ ко всем классам ядра, Minecraft и NeoForge
evaluationDependsOn(':')

dependencies {
    compileOnly project(':')
    compileOnly files(rootProject.sourceSets.main.runtimeClasspath)
    compileOnly 'org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.1'
    compileOnly 'com.google.code.gson:gson:2.11.0'
}

processResources {
    var ver = project.version.toString()
    inputs.property 'version', ver
    filesMatching('META-INF/plugin.properties') {
        expand 'version': ver
    }
}
```

### Шаг 2. Создайте дескриптор `META-INF/plugin.properties`
В папке `src/main/resources/META-INF/` создайте файл **`plugin.properties`** (в кодировке **UTF-8**, чтобы поддерживалась кириллица):

```properties
id=maniac-my-addon
name=My Custom Addon
version=${version}
entry=dev.oter.myaddon.MyAddonEntrypoint
environment=both
depends=
authors=ВашеИмя
description=Описание того, что делает ваш аддон
```
* **`environment`**: может быть `client`, `server` или `both`.
* **`depends`**: список id других аддонов, от которых зависит ваш модуль (через запятую).

### Шаг 3. Напишите точку входа (`ManiacAddonEntrypoint`)
Создайте класс, реализующий интерфейс `ManiacAddonEntrypoint`:

```kotlin
package dev.oter.myaddon

import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.addon.ManiacAddonContext
import dev.oter.maniaccore.api.addon.ManiacAddonEntrypoint
import kotlinx.coroutines.CoroutineScope

class MyAddonEntrypoint : ManiacAddonEntrypoint {
    private var myTabDisposable: dev.oter.maniaccore.api.state.Disposable? = null

    override suspend fun load(context: ManiacAddonContext, scope: CoroutineScope) {
        context.logger.info("Hello from My Custom Addon!")

        // 1. Серверная логика
        context.onServer {
            context.network.onServer(context.descriptor.id, "my_channel") { pktCtx, payload ->
                context.logger.info("Received packet from ${pktCtx.senderName}")
            }
        }

        // 2. Клиентская логика и UI
        context.onClient {
            val hub = ManiacApi.hubOrNull()
            if (hub != null) {
                // Регистрируем вкладку в Hub (открывается по клавише M)
                // myTabDisposable = hub.registerTab(MyCustomTab())
            }
        }
    }

    override suspend fun unload(context: ManiacAddonContext) {
        myTabDisposable?.dispose()
        context.logger.info("My Custom Addon unloaded.")
    }
}
```

---

## 📡 Справочник по API ядра (`ManiacApi`)

Все взаимодействия с ядром осуществляются через объект **`ManiacApi`**:

### 1. Экономика (Бликсы)
```kotlin
// Узнать баланс игрока
val balance = ManiacApi.economy().getBalance(playerUuid)

// Выдать Бликсы
ManiacApi.economy().grant(playerUuid, 100, reason = "quest_reward")

// Потратить Бликсы (возвращает EconomyResult)
val result = ManiacApi.economy().trySpend(playerUuid, 50, reason = "purchase")
```

### 2. Профили и Персистентное хранилище аддонов
У каждого игрока есть JSON-профиль. Ваш аддон может сохранять любые данные в свою изолированную секцию (`addonData["ваш_addon_id"]`), которая автоматически сохраняется на диск и синхронизируется с клиентом:
```kotlin
// Получить или создать JSON-объект вашего аддона для игрока
val section = ManiacApi.profiles().getAddonSection(playerUuid, "maniac-my-addon")

// Обновить секцию с авто-сохранением и синхронизацией
ManiacApi.profiles().updateAddonSection(playerUuid, "maniac-my-addon", syncToClient = true) { sec ->
    sec.addProperty("unlocked", true)
    sec.addProperty("level", 5)
}
```

### 3. Сеть аддонов (AddonNetworkBus)
Отправка и получение типизированных JSON-пакетов между клиентом и сервером:
```kotlin
// На сервере:
context.network.onServer("maniac-my-addon", "action") { ctx, payload ->
    val value = payload.get("data")?.asString
}

// На клиенте (отправка на сервер):
ManiacApi.network().sendToServer("maniac-my-addon", "action", JsonObject().apply {
    addProperty("data", "hello server")
})
```

### 4. Мини-игра (Роли и Фазы)
```kotlin
// Узнать текущую фазу матча
val phase = ManiacApi.game().matchState.value.phase

// Узнать роль игрока
val role = ManiacApi.game().matchState.value.players[playerUuid]?.role // LOBBY, SURVIVOR, MANIAC, SPECTATOR
```

---

## 🚀 Сборка и Запуск

Чтобы скомпилировать ядро, все аддоны в папке `addons/` и запустить клиент с ними:

```bash
nix-shell --run './gradlew syncAddons build runClient -Dorg.gradle.java.home="$JAVA_HOME"'
```

Gradle автоматически:
1. Найдёт любые новые папки в `addons/`.
2. Соберёт их в отдельные `.jar` файлы.
3. Скопирует в `run/maniaccore/addons/`.
4. Запустит клиент Minecraft, где ядро подгрузит ваш аддон на лету!