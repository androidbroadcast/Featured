# Featured 2.0.0-alpha03 в многомодульном Android-приложении

Подключите один локальный флаг в модуле фичи. В debug его можно переключать в общей консоли и сохранять выбор между запусками. В release приложение фиксирует флаг в `false`, и R8 может убрать переход на новый экран. Затем добавьте вторую фичу с удалённым флагом.

[Релиз в Maven Central](https://repo.maven.apache.org/maven2/dev/androidbroadcast/featured/featured-core/2.0.0-alpha03/) · [BOM](https://repo.maven.apache.org/maven2/dev/androidbroadcast/featured/featured-bom/2.0.0-alpha03/featured-bom-2.0.0-alpha03.pom) · [Миграция с alpha02](#миграция-с-alpha02)

**Что понадобится.** Пример рассчитан на существующие модули `:app` и `:checkout` с Compose и вариантами `debug` и `release`. Проверенная связка — JDK 17, Gradle 9.4.1, AGP 9.2.1, Kotlin 2.4.21. Для ядра нужны minSdk 23+ и compileSdk 36+, для Inspector — compileSdk 37+ и AGP 9.1+. Для первого запуска достаточно локального флага. Firebase и исходники Featured не нужны.

## 1. Подключите Maven Central

В `settings.gradle.kts` проверьте оба списка репозиториев. Сохраните имеющиеся настройки проекта. Если плагины подключает отдельная сборка `build-logic`, настройте разрешение зависимостей и там.

Для alpha04 есть [готовый проект с одной версией Featured](../../../integration/version-catalog/README.md). В нём основной проект и `build-logic` читают общий файл `gradle/libs.versions.toml`.

```kotlin
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}
```

В корневом `build.gradle.kts` добавьте оба плагина или задайте те же версии в каталоге зависимостей. BOM управляет версиями библиотек. Версии Gradle-плагинов задаются отдельно.

```kotlin
plugins {
    id("dev.androidbroadcast.featured") version "2.0.0-alpha03" apply false
    id("dev.androidbroadcast.featured.application") version "2.0.0-alpha03" apply false
}
```

### Какой плагин нужен модулю

| Модуль | Плагин | Зачем |
|---|---|---|
| `:checkout` объявляет флаги или задаёт каталог | `dev.androidbroadcast.featured` | Генерирует API и метаданные, связывает флаги для собственных тестов |
| `:reader` только читает чужие флаги в JVM-тестах | `dev.androidbroadcast.featured` | Создаёт реализации для тестов по всему графу зависимостей, включая транзитивные флаги |
| `:app` и каждое самостоятельно запускаемое приложение, например `:sample` | `dev.androidbroadcast.featured.application` | Выбирает режимы и добавляет реализации в каждый вариант приложения, даже без своих флагов |

Библиотека с флагами компилируется с временными сигнатурами. Готовые реализации выбирает конечный модуль. Поэтому один AAR можно использовать в разных приложениях. Сам AAR не может зарегистрировать задачи Gradle в модуле-потребителе. При пропуске плагина код может скомпилироваться и упасть при первом чтении с `NoClassDefFoundError: dev/androidbroadcast/featured/link/v1/Flag…`. Проверяйте плагины в модуле, **который запускаете**. Настройки основного приложения не распространяются на отдельный sample или на тесты соседней библиотеки.

В `reader/build.gradle.kts` достаточно подключить плагин рядом с существующим Android Library и зависимостью на модуль фичи.

```kotlin
plugins {
    id("com.android.library")
    id("dev.androidbroadcast.featured")
}
dependencies {
    implementation(project(":checkout"))
    testImplementation("dev.androidbroadcast.featured:featured-testing:2.0.0-alpha03")
    testImplementation("junit:junit:4.13.2")
}
```

Например, в `:checkout` после шага 2 можно открыть функцию `fun expressAvailable(values: ConfigReader) = values.isExpressEnabled()`. Группа флагов останется внутренней. В тесте `:reader` импортируйте эту функцию и `dev.androidbroadcast.featured.testing.testConfigValues`, затем вызовите `check(!expressAvailable(testConfigValues()))`.

Запустите `./gradlew :reader:testDebugUnitTest`. Собирать `:app`, создавать блок `featured` и объявлять вспомогательный флаг в `:reader` не требуется. Для самостоятельного `:sample` повторите [настройку приложения](#3-выберите-профиль-в-приложении) со своими вариантами.

## 2. Объявите флаг в фиче

В `checkout/build.gradle.kts` оставьте Android Library и Compose. Добавьте строки плагинов и зависимостей — в существующие блоки.

```kotlin
plugins {
    id("dev.androidbroadcast.featured")
}

dependencies {
    implementation(platform("dev.androidbroadcast.featured:featured-bom:2.0.0-alpha03"))
    implementation("dev.androidbroadcast.featured:featured-core")
    implementation("dev.androidbroadcast.featured:featured-compose")
}

featured {
    packageName = "pilot.checkout"
    flags("CheckoutFlags") {
        "express"(key = "checkout.express", default = false) {
            description("Экспресс-оплата")
            requireConfig()
        }
    }
    config {
        "checkout.express" {
            force(false)
            profile("development") { local() }
        }
    }
}
```

Блок `config` можно целиком перенести в отдельную библиотеку с плагином Featured и зависимостью на core. Подключите её к приложению. Декларация остаётся в checkout. Два блока конфигурации с одинаковым ключом запрещены.

В `checkout/src/main/kotlin/pilot/checkout/Checkout.kt` используйте сгенерированный геттер прямо в условии. Группа остаётся внутренней. Приложение вызывает только `CheckoutSection`. Пример использует Material 3.

```kotlin
package pilot.checkout

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import dev.androidbroadcast.featured.ConfigReader
import dev.androidbroadcast.featured.ConfigValues
import dev.androidbroadcast.featured.compose.collectAsState

@Composable
fun CheckoutSection(values: ConfigValues) {
    val reader: ConfigReader = values.collectAsState(CheckoutFlags).value ?: values
    if (reader.isExpressEnabled()) Text("Express checkout") else Text("Classic checkout")
}
```

До первого снимка Compose читает текущее значение сессии. Для обычного Kotlin достаточно `values.isExpressEnabled()`. В другом пакете импортируйте `pilot.checkout.isExpressEnabled` и группу отдельно. Если IDE ещё не видит геттер, настройте приложение ниже и соберите debug.

## 3. Выберите профиль в приложении

В `app/build.gradle.kts` сохраните Android Application и Compose. Плагин приложения сам подключает генератор. Плагин включает Inspector и запись подмен только для debug.

```kotlin
plugins {
    id("dev.androidbroadcast.featured.application")
}

dependencies {
    implementation(project(":checkout"))
    implementation(platform("dev.androidbroadcast.featured:featured-bom:2.0.0-alpha03"))
    implementation("dev.androidbroadcast.featured:featured-core")
}

featured {
    packageName = "pilot.app"
    profiles {
        android("debug", "development")
        android("release", "production")
    }
    inspector { enableFor("debug") }
}
```

При наличии flavors укажите полные имена всех используемых вариантов, например `qaDebug` и `prodRelease`. В development действует `local()`. Для production выбран базовый `force(false)`. Выбор сборки происходит в приложении, поэтому один JAR можно использовать в обоих вариантах.

Если нужно подставлять оба значения в тестах библиотеки, см. [изолированные тесты в alpha03](#изолированные-тесты-в-alpha03).

## 4. Откройте одну сессию и подключите Inspector

Создайте сессию из корутины в существующем графе DI. Передайте одни и те же `session.configValues` в `CheckoutSection` и меню разработчика. Владелец сессии вызывает `session.close()` при завершении её жизненного цикла. Не создавайте сессию при каждой рекомпозиции.

**Только в `app/src/debug/kotlin/pilot/app/Session.kt`** добавьте хранилище и экран. Создайте один экземпляр `SessionFactory` на уровне приложения, передав `applicationContext.filesDir`. Один файл должен обслуживать один координатор.

```kotlin
package pilot.app

import androidx.compose.runtime.Composable
import dev.androidbroadcast.featured.ConfigValues
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.inspector.FeatureFlagsDebugScreen
import dev.androidbroadcast.featured.overrides.FeaturedOverrides
import dev.androidbroadcast.featured.overrides.FileOverrideStorage
import dev.androidbroadcast.featured.overrides.overrides
import java.io.File

class SessionFactory(filesDir: File) {
    private val store = FeaturedOverrides(FileOverrideStorage(filesDir.resolve("qa.flags").absolutePath))

    suspend fun open(): Featured = Featured.create { overrides(store) }
}

@Composable
fun InspectorRoute(values: ConfigValues) {
    FeatureFlagsDebugScreen(values)
}
```

Зарегистрируйте `InspectorRoute` в debug-меню. Экран автоматически собирает группы из графа зависимостей варианта, включая внутренние группы. Без хранилища экран работает только для чтения. При выборе панели через именованный профиль для редактирования нужны и `inspector()`, и `overrides()`.

**В `app/src/release/kotlin/pilot/app/Session.kt`** используйте такой же конструктор, чтобы общий код DI мог вызвать `SessionFactory(filesDir).open()`. Вход в Inspector оставьте в debug.

```kotlin
package pilot.app

import dev.androidbroadcast.featured.Featured
import java.io.File

class SessionFactory(filesDir: File) {
    suspend fun open(): Featured = Featured.create()
}
```

## 5. Проверьте первый запуск

```sh
./gradlew :app:assembleDebug
```

1. Запустите debug на устройстве. Откройте экран с `CheckoutSection(session.configValues)`. Ожидается **Classic checkout**.
2. В меню разработчика откройте Inspector. Найдите `checkout.express` и включите переключатель. Вернитесь на экран. Ожидается **Express checkout**.
3. Перезапустите процесс. Подмена должна сохраниться. В карточке выберите **Reset override**. Проверьте возврат **Classic checkout**.

## 6. Добавьте вторую фичу и Remote Config

Подключите `:offers` к `:app` и повторите настройку библиотеки из шага 2 в модуле offers. Замените блок `featured` на следующий.

```kotlin
featured {
    packageName = "pilot.offers"
    flags("OfferFlags") {
        "gift"(key = "offers.gift", default = false)
    }
    config {
        "offers.gift" { remote("gift") }
    }
}
```

Читайте `isGiftEnabled()` внутри offers. В Compose подписывайтесь на `OfferFlags`. После пересборки в Inspector появятся обе группы. Ключ `offers.gift` принадлежит только одному модулю. Провайдер получает серверный ключ `gift`.

Если приложение уже использует Firebase Remote Config, добавьте в зависимости app `implementation("dev.androidbroadcast.featured:featured-firebase-provider")` под тем же BOM. Передайте в обе фабрики один `FirebaseConfigValueProvider` на экземпляр SDK через DI. Пример открытия debug-сессии внутри фабрики с хранилищем из шага 4:

```kotlin
suspend fun open(adapter: dev.androidbroadcast.featured.firebase.FirebaseConfigValueProvider): Featured =
    Featured.create {
        provider(adapter)
        overrides(store)
    }
```

В release оставьте только `provider(adapter)`. Если активацией уже управляет приложение, после неё вызывайте `adapter.reloadActive()`. При управлении через Featured вызывайте `session.fetch()` и затем `session.activate()`. Один fetch не меняет активный флаг. Не запускайте второй цикл обновлений.

В QA установите подмену, активируйте противоположное значение на сервере и сбросьте подмену. Должно проявиться последнее активное значение. В release флаг `offers.gift` остаётся динамическим.

## 7. Проверьте release

Включите в release `isMinifyEnabled = true` и оптимизацию R8, например с `getDefaultProguardFile("proguard-android-optimize.txt")`. Для вариантов без flavors выполните:

```sh
./gradlew :app:assembleRelease :app:bundleRelease
./gradlew :app:dependencies --configuration releaseRuntimeClasspath
cat app/build/featured/release/policy.txt
```

| Проверка | Ожидаемый результат |
| --- | --- |
| Отчёт профиля | `checkout.express` — OFF, `offers.gift` — DYNAMIC |
| Зависимости release | Нет `featured-inspector`, `featured-overrides` и тестовых библиотек Featured |
| Оптимизированные APK и AAB | Удалён переход на Express из проверяемого условия. Оба пути `offers.gift` остаются |

Отчёт показывает выбранную политику. Для подтверждения удаления [проверьте итоговый DEX](https://github.com/androidbroadcast/Featured/blob/main/docs/specs/2.0/removal.md#проверить-свои-apk-и-aab). Другие точки входа, DI и правила keep могут сохранить реализацию. Если фича вообще не должна попасть в поставку, исключите её модуль и ресурсы из варианта.

## Изолированные тесты в alpha03

Тест `:checkout:testDebugUnitTest` не запускает приложение и не наследует его профиль `development`. В alpha03 тесты библиотек используют базовые режимы доступных каталогов. Если каталог вынесен из фичи и подключён только к `:app`, добавьте его в `testImplementation` библиотеки. Без каталога тест получит default декларации, даже для `requireConfig()`.

У варианта из шага 2 безопасная база `force(false)`. Даже если новый вариант приложения попадёт на базовое правило, эксперимент останется выключенным. При такой базе `testConfigValues { set(CheckoutFlags.express, true) }` в тесте библиотеки завершится ошибкой `Cannot change forced parameter`.

Если нужно проверить обе ветки в alpha03, **замените** правило в `:checkout` и добавьте тестовую зависимость. Декларация `requireConfig()` остаётся прежней.

```kotlin
dependencies {
    testImplementation("dev.androidbroadcast.featured:featured-testing:2.0.0-alpha03")
    testImplementation("junit:junit:4.13.2")
}
featured {
    config {
        "checkout.express" {
            local()
            profile("production") { force(false) }
        }
    }
}
```

В JUnit-тесте из пакета `pilot.checkout` вызовите геттер с обоими значениями.

```kotlin
package pilot.checkout

import dev.androidbroadcast.featured.testing.testConfigValues
import org.junit.Test

class CheckoutTest {
    @Test fun bothBranches() {
        for (enabled in listOf(false, true)) {
            val values = testConfigValues { set(CheckoutFlags.express, enabled) }
            check(values.isExpressEnabled() == enabled)
        }
    }
}
```

Теперь при откате к базовому режиму флаг остаётся переключаемым. В каждом приложении назначьте `production` всем поставляемым вариантам. Для двух flavors блок из шага 3 выглядит так.

```kotlin
featured {
    profiles {
        android("freeDebug", "development")
        android("paidDebug", "development")
        android("freeRelease", "production")
        android("paidRelease", "production")
    }
    inspector { enableFor("freeDebug", "paidDebug") }
}
```

Для такой базы [проверяйте политику каждого поставляемого варианта](#проверка-режимов-в-alpha03).

## Проверка режимов в alpha03

Подключите `:offers` из шага 6. В `app/build.gradle.kts` добавьте проверку для каждого варианта с build type `release`. Если поставляете другие build types, включите их тоже. Проверяем выбранный профиль и итоговые режимы после применения каталога. В alpha04 можно использовать [встроенную проверку](../2.0-alpha04/README.md).

```kotlin
androidComponents.onVariants(androidComponents.selector().withBuildType("release")) { variant ->
    val suffix = variant.name.replaceFirstChar { it.uppercase() }
    val report = tasks.named<dev.androidbroadcast.featured.gradle.GenerateApplicationPolicy>(
        "generateFeaturedPolicy$suffix"
    ).flatMap { it.report }
    val verify = tasks.register("checkExpressPolicy$suffix") {
        inputs.file(report)
        doLast {
            val lines = inputs.files.singleFile.readLines()
            check(lines.first().endsWith(" / production")) { lines.first() }
            val row = lines.singleOrNull { " [checkout.express] " in it }
            check(row != null && " [checkout.express] OFF force(false) from " in row) {
                "Expected checkout.express to be forced off in $suffix, got $row"
            }
            val rollout = lines.singleOrNull { " [offers.gift] " in it }
            check(rollout != null && " [offers.gift] DYNAMIC remote(gift, " in rollout) {
                "Expected offers.gift to remain remote in $suffix, got $rollout"
            }
        }
    }
    variant.lifecycleTasks.registerPreBuild(verify)
}
```

Запустите `./gradlew :app:checkExpressPolicyFreeRelease :app:checkExpressPolicyPaidRelease`. С правилами выше в `app/build/featured/freeRelease/policy.txt` видны `[checkout.express] OFF force(false)` и `[offers.gift] DYNAMIC remote(gift, Standard, default=false)`. Если убрать `profile("production") { force(false) }`, появится `[checkout.express] DYNAMIC local(default=false)` и сборка остановится. Такой же результат даст `force(true)`. Этот отчёт описывает сборку. Удаление недостижимого кода проверяйте отдельно [по оптимизированному DEX в APK или AAB](../2.0/removal.md#проверяемый-рецепт-android-r8).

## Миграция с alpha02

1. Обновите оба плагина, BOM и библиотеки вместе. Пересоберите все модули, включая AAR, JAR и KLIB. Формат метаданных изменился.
2. Сохраните ключи, имена групп, геттеров и default. Удалите `category(...)` и импорт `FlagCategory`. При необходимости добавьте `description(...)`.
3. Для каждого прежнего Experimental задайте базовый `force(false)` и разрешите динамический режим в профилях разработки. Для Rollout перенесите серверный ключ и resolver в `remote(...)`. Уберите их из декларации. Сохраните смысл собственных правил каждого продукта.
4. Перенесите исключения из `src/featured/<profile>/Rules.kt` в правило `profile(...)` соответствующего ключа. Удалите старый файл. Замените `policies` на `profiles`. В приложении оставьте сопоставления сборок и подключение инструментов QA.
5. Сравните debug и release по отчётам, проверьте смену источника после сброса подмены и оптимизированный APK. Флаг без обязательной конфигурации и без записи каталога использует локальный default.

[Модель каталога и KMP](https://github.com/androidbroadcast/Featured/blob/main/docs/specs/2.0/dsl.md) · [Инструкция для пилота alpha02](https://github.com/androidbroadcast/Featured/blob/main/docs/specs/2.0-alpha02/integration.md)
