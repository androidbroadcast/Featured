# Подключение Featured 2.0.0-alpha01

> Архив версии 2.0-alpha01. Для новой интеграции используйте [alpha03](../2.0-alpha03/integration.md). При обновлении [пересоберите все модули](../2.0-alpha03/integration.md#миграция-с-alpha02).

Начните с чистого приложения [android-quick-start](https://github.com/androidbroadcast/Featured/tree/0d192c3fbfe286d0e6803812a0cc7b76b05a9b64/integration/android-quick-start). Для проверки вариантов, KMP, Firebase, Compose, JUnit 4 и транзитивного AAR используйте [maven-local](https://github.com/androidbroadcast/Featured/tree/0d192c3fbfe286d0e6803812a0cc7b76b05a9b64/integration/maven-local). Оба проекта собираются за пределами исходников Featured. Скрипты, wrapper и фикстуры в шагах 1–2 берите из опубликованного среза [`0d192c3`](https://github.com/androidbroadcast/Featured/tree/0d192c3fbfe286d0e6803812a0cc7b76b05a9b64), а не из текущей ветки. Для опубликованной alpha02 используйте [инструкцию по интеграции и миграции](../2.0-alpha02/integration.md).

## Maven Central

Версия `2.0.0-alpha01` доступна в Maven Central. [Ядро](https://repo.maven.apache.org/maven2/dev/androidbroadcast/featured/featured-core/2.0.0-alpha01/featured-core-2.0.0-alpha01.pom) и [BOM](https://repo.maven.apache.org/maven2/dev/androidbroadcast/featured/featured-bom/2.0.0-alpha01/featured-bom-2.0.0-alpha01.pom) опубликованы вместе с [двумя маркерами Gradle и плагином компилятора](08-api.md). Для существующего приложения перейдите к шагу 3. Сборка Featured из исходников и локальная публикация не нужны.

Для проверки с нуля скопируйте Quick Start по шагу 2. В многомодульном примере уберите репозиторий `mavenLocal` из `pluginManagement` и `buildSrc`. В `dependencyResolutionManagement` оставьте в Maven Local только группу `local.featured.qa` для тестового AAR.

## 1. Собрать свою версию для Maven Local, если нужно

В отдельном checkout на `0d192c3fbfe286d0e6803812a0cc7b76b05a9b64` используйте JDK 17, Android SDK 36 и 37, заданный `ANDROID_HOME` и Gradle Wrapper. Для полного набора KMP-артефактов и проверок Apple нужна macOS на Apple Silicon с Xcode. На этой машине использовался JBR 17.0.9.

```sh
# macOS
export JAVA_HOME=$(/usr/libexec/java_home -v 17)
./gradlew --version
./gradlew publishToMavenLocal --max-workers=4
./gradlew :featured-gradle-plugin:publishToMavenLocal
python3 scripts/check-publications.py
```

Версия одинакова для библиотек, двух маркеров и IR. Проверьте `~/.m2/repository/dev/androidbroadcast/featured/` или путь из настроек Maven. Для повторной проверки без старых локальных версий задайте один и тот же пустой каталог во всех сборках.

```sh
repo=$(mktemp -d)
./gradlew publishToMavenLocal --max-workers=4 -Dmaven.repo.local="$repo"
./gradlew :featured-gradle-plugin:publishToMavenLocal -Dmaven.repo.local="$repo"
python3 scripts/check-publications.py --repo "$repo"
python3 scripts/check-consumer.py --repo "$repo" --compatibility
```

Скрипт `check-publications.py` проверяет 27 публикаций, включая платформенные файлы, BOM и маркеры. Для нестандартного пути Maven укажите `--repo`. Скрипт `check-consumer.py` копирует только исходники **потребителей** и wrapper во временные каталоги. Он выводит путь `Consumer and logs`, оставляет там проекты и журналы отдельных запусков. `--offline` подходит при уже скачанных зависимостях. `--compatibility` добавляет проверку Gradle 9.0.0 с Kotlin/JVM 2.3.0 и Android Gradle Plugin 9.0.0 с Gradle 9.1.0. `--ios` запускает тест на доступном симуляторе macOS. При отдельном наборе симуляторов соберите `:shared:linkDebugTestIosSimulatorArm64` и запустите `shared/build/bin/iosSimulatorArm64/debugTest/test.kexe` в своём симуляторе через используемый менеджер устройств.

### Если у вас готовые локальные архивы

В комплекте этой проверки есть два отдельных архива. Первый содержит только артефакты Featured. Второй содержит три проекта с собственными wrapper. Распакуйте их рядом в пустом каталоге. При наличии файла `SHA256SUMS` можно сначала сверить контрольные суммы командой `shasum -a 256 -c SHA256SUMS` из каталога полного комплекта.

```sh
unzip featured-maven-local-2.0.0-alpha01.zip -d repo
unzip featured-consumers-2.0.0-alpha01.zip -d projects
repo="$PWD/repo"
(cd projects/android-quick-start && ./gradlew -Dmaven.repo.local="$repo" assembleDebug assembleRelease testDebugUnitTest)
(cd projects/maven-local && ./gradlew -Dmaven.repo.local="$repo" :binary:publishToMavenLocal)
(cd projects/maven-local && ./gradlew -Dmaven.repo.local="$repo" clean :app:assemble :app:test :client:run :client:test)
(cd projects/version-fallback && ./gradlew -Dmaven.repo.local="$repo" run)
```

Для своего приложения укажите этот же абсолютный путь в `-Dmaven.repo.local` и добавьте репозитории по шагу 3. Сторонние зависимости загружаются обычным способом. Заменять содержимое `~/.m2` целиком не нужно. Если в приложении другие локальные зависимости, удобнее использовать публикацию из исходников в его штатный Maven Local.

## 2. Проверить подключение в одной Activity

Выполните из checkout `0d192c3`. Команда с `sed` убирает из копии оба локальных репозитория и исключает Featured с подгруппами из Google и Plugin Portal, чтобы проверить загрузку из Maven Central. Для теста собственной сборки через Maven Local пропустите команду с `sed`. Если используете отдельный локальный каталог, добавляйте `-Dmaven.repo.local="$repo"` к каждой команде wrapper. На Windows используйте `gradlew.bat`.

```sh
client=$(mktemp -d)
cp -R integration/android-quick-start/. "$client/"
sed -e '/mavenLocal/d' \
    -e 's/google()/google { content { excludeGroupAndSubgroups("dev.androidbroadcast.featured") } }/' \
    -e 's/gradlePluginPortal()/gradlePluginPortal { content { excludeGroupAndSubgroups("dev.androidbroadcast.featured") } }/' \
    integration/android-quick-start/settings.gradle.kts > "$client/settings.gradle.kts"
cp gradlew gradlew.bat "$client/"
mkdir -p "$client/gradle"
cp -R gradle/wrapper "$client/gradle/"
(cd "$client" && ./gradlew assembleDebug assembleRelease testDebugUnitTest)
echo "$client"
```

Откройте напечатанный каталог в Android Studio и запустите debug. Начальный текст — `Limit 40 · checkout false`. Для чтения серверных параметров без подключённого провайдера применяется правило из декларации. В release дефолт лимита равен 20.

## 3. Перенести настройки в приложение

В `settings.gradle.kts` проверьте наличие `mavenCentral()` **в обоих блоках**. Первый нужен для плагинов, второй — для библиотек. Сохраните остальные репозитории своего приложения. При локальной разработке дополнительно поставьте `mavenLocal { content { includeGroupAndSubgroups("dev.androidbroadcast.featured") } }` первым в каждом блоке, как в [локальном примере](https://github.com/androidbroadcast/Featured/blob/0d192c3fbfe286d0e6803812a0cc7b76b05a9b64/integration/android-quick-start/settings.gradle.kts).

```kotlin
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    plugins {
        id("dev.androidbroadcast.featured") version "2.0.0-alpha01"
        id("dev.androidbroadcast.featured.application") version "2.0.0-alpha01"
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}
```

В модуле приложения с AGP 9 и встроенным Kotlin оставьте Android-плагин. В [проверенном проекте](https://github.com/androidbroadcast/Featured/blob/0d192c3fbfe286d0e6803812a0cc7b76b05a9b64/integration/android-quick-start/build.gradle.kts) версия Kotlin закреплена через `id("org.jetbrains.kotlin.android") apply false`. Это даёт доступ к согласованной версии Kotlin Gradle Plugin без повторного включения Android Kotlin. В многомодульной сборке удобно объявить плагины в корне с `apply false` и применить нужные идентификаторы в модулях.

```kotlin
import dev.androidbroadcast.featured.gradle.Resolver

plugins {
    id("com.android.application")
    id("dev.androidbroadcast.featured.application")
}

dependencies {
    implementation(platform("dev.androidbroadcast.featured:featured-bom:2.0.0-alpha01"))
    implementation("dev.androidbroadcast.featured:featured-core")
    implementation("dev.androidbroadcast.featured:featured-compose")
    implementation("dev.androidbroadcast.featured:featured-firebase-provider")
    testImplementation("dev.androidbroadcast.featured:featured-testing")
    testImplementation("dev.androidbroadcast.featured:featured-testing-junit4")
}

featured {
    packageName = "example.checkout"
    flags("CheckoutFlags") {
        "newCheckout"(key = "checkout.enabled", default = false) {
            remoteKey("checkout_enabled")
            resolver(Resolver.RemoteRequired)
        }
        "maxItems"(key = "checkout.limit", default = 20) {
            remoteKey("size")
            defaultFor("qaDebug", 40)
        }
        "restricted"(key = "checkout.restricted", default = true) {
            forceFor("prodRelease", false)
        }
    }
    overrides { enableFor("qaDebug") }
}
```

Пример предполагает существующие `qaDebug` и `prodRelease`. У приложения без flavors используйте `debug` и `release`. Для первой пробы нужен только core. Compose требует включённый Compose в приложении. Firebase требует настроенный Firebase SDK для сетевого сценария. Для правила UI подключите `androidTestImplementation("dev.androidbroadcast.featured:featured-testing-junit4:2.0.0-alpha01")`.

## 4. Открыть сессию и прочитать данные

Вызывайте `Featured.create` в корутине владельца сессии. Передавайте готовые `ConfigValues` в экран или бизнес-класс. Один экземпляр обслуживает одного пользователя. При выходе закройте его и отдельно освободите ресурсы провайдера, если он принадлежит уходящему пользователю.

```kotlin
import dev.androidbroadcast.featured.Featured
import dev.androidbroadcast.featured.RemoteConfig
import example.checkout.CheckoutFlags
import example.checkout.getMaxItems
import example.checkout.isNewCheckoutEnabled

suspend fun inspectCheckout(remote: RemoteConfig) {
    Featured.create { provider(remote) }.use { session ->
        val values = session.configValues
        val current = values.getMaxItems()
        val enabled = values.isNewCheckoutEnabled()
        val origin = values.inspect(CheckoutFlags.maxItems)
        val frozen = values.snapshot(CheckoutFlags)
        println("limit=$current, enabled=$enabled, source=${origin.source}, snapshot=${frozen.maxItems}")
    }
}
```

Пример одноразового чтения рассчитан на провайдер со стабильной версией данных. Для локального запуска достаточно `Featured.create()`. Если удалённая инициализация завершилась ошибкой, проверьте `session.initializationError`. Сохраните ссылку на `session` для команд `fetch()`, `activate()`, `refresh()` и для `close()`. Смена данных во время нескольких чтений допустима. Для нескольких полей одного момента используйте снимок.

[Справочник API](08-api.md) описывает resolver, источники, команды, наблюдение и снимки. [Пример Compose](https://github.com/androidbroadcast/Featured/blob/0d192c3fbfe286d0e6803812a0cc7b76b05a9b64/featured-compose/README.md) показывает первый кадр. [Пример Firebase](https://github.com/androidbroadcast/Featured/blob/0d192c3fbfe286d0e6803812a0cc7b76b05a9b64/providers/firebase/README.md) описывает события, кеш и внешнюю активацию.

## 5. Разделить владение между модулями

Каждый прикладной ключ объявляйте один раз. В библиотеке примените `dev.androidbroadcast.featured` и экспортируйте `api("dev.androidbroadcast.featured:featured-core:2.0.0-alpha01")`, если другие модули читают её параметры. Укажите `visibility = FeaturedVisibility.PUBLIC` на группе или модуле. Импортируйте и объект группы, и нужные функции расширения. В приложении оставьте плагин в том числе при отсутствии собственных деклараций. Он проверит ключи в активной конфигурации.

**Отдельный скрипт.** В [buildSrc/build.gradle.kts](https://github.com/androidbroadcast/Featured/blob/0d192c3fbfe286d0e6803812a0cc7b76b05a9b64/integration/maven-local/buildSrc/build.gradle.kts) подключены оба маркера, AGP и Kotlin Gradle Plugin через `implementation` с явными версиями. У `buildSrc` свой блок репозиториев. Для публичной версии также укажите там `mavenCentral()`. В этом варианте в `plugins` проекта используйте идентификаторы без повторного указания версий. Общий classpath делает типы расширения доступными применяемому скрипту. Скопируйте вместе [настройки](https://github.com/androidbroadcast/Featured/blob/0d192c3fbfe286d0e6803812a0cc7b76b05a9b64/integration/maven-local/settings.gradle.kts), [корневой build](https://github.com/androidbroadcast/Featured/blob/0d192c3fbfe286d0e6803812a0cc7b76b05a9b64/integration/maven-local/build.gradle.kts), [модуль библиотеки](https://github.com/androidbroadcast/Featured/blob/0d192c3fbfe286d0e6803812a0cc7b76b05a9b64/integration/maven-local/library/build.gradle.kts) и [его декларации](https://github.com/androidbroadcast/Featured/blob/0d192c3fbfe286d0e6803812a0cc7b76b05a9b64/integration/maven-local/library/featured.gradle.kts).

```kotlin
// library/build.gradle.kts, after applying the Featured plugin
apply(from = "featured.gradle.kts")
```

```kotlin
// library/featured.gradle.kts
import dev.androidbroadcast.featured.gradle.FeaturedExtension
import dev.androidbroadcast.featured.gradle.FeaturedVisibility

extensions.configure<FeaturedExtension> {
    packageName = "qa.library"
    flags("LibraryFlags") {
        visibility = FeaturedVisibility.PUBLIC
        "count"(key = "lib.count", default = 1) {
            defaultFor("debug", 2)
            defaultFor("release", 3)
            remoteKey("size")
        }
    }
}
```

`qaStaging` приложения в примере использует `matchingFallbacks += "release"`. У приложения свой лимит 80, а библиотека даёт 3. Прикладные ключи `lib.count` и `app.limit` различны и оба читают `size`.

**KMP.** В [модуле shared](https://github.com/androidbroadcast/Featured/blob/0d192c3fbfe286d0e6803812a0cc7b76b05a9b64/integration/maven-local/shared/build.gradle.kts) добавьте core в `commonMain.dependencies`, используйте имена объявленных Kotlin Target. В commonMain доступны одни и те же свойства, расширения и типы снимков.

```kotlin
featured {
    packageName = "qa.shared"
    visibility = FeaturedVisibility.PUBLIC
    flags("SharedFlags") {
        "targetNumber"(key = "shared.target", default = 0) {
            defaultFor(target("android"), 1)
            defaultFor(target("jvm"), 2)
            defaultFor(target("iosArm64"), 3)
            defaultFor(target("iosSimulatorArm64"), 4)
        }
    }
}
```

**IDE.** После чистой синхронизации выполните сборку нужного варианта, например `./gradlew :app:assembleQaDebug :shared:compileKotlinJvm`. Исходники появятся в `build/generated/featured/<variant>`, для KMP также в `commonMain` и каталогах таргетов под `build/generated/featured`. Выберите тот же вариант в Android Studio. Проверьте переход от `AppFlags` и `getCount` в `MainActivity.kt` к декларациям, затем поиск использований. При смене варианта соберите его до проверки навигации.

## 6. Ограничить подмены и тесты

`overrides { enableFor("qaDebug") }` подключает зависимость только к указанному варианту Android-приложения. Положите вызовы `overrides(...)`, `override(...)` и `resetOverride(...)` в `src/qaDebug/kotlin`. В общих исходниках используйте интерфейс приложения или функции с реализацией для каждого варианта. [В sample](https://github.com/androidbroadcast/Featured/tree/0d192c3fbfe286d0e6803812a0cc7b76b05a9b64/sample/android-app/src) используются разные функции `renderSample` для debug и release.

Создайте **один** `FeaturedOverrides(FileOverrideStorage(path))` на приватный абсолютный путь установки и передавайте его каждому пользователю через `Featured.create { overrides(shared) }`. Сохраните этот объект в графе приложения. Импортируйте `dev.androidbroadcast.featured.overrides.*` в разрешённой реализации. В KMP зависимость на `featured-overrides` добавляйте явно в тестовую сборку. [Подробности хранения](https://github.com/androidbroadcast/Featured/blob/0d192c3fbfe286d0e6803812a0cc7b76b05a9b64/featured-overrides/README.md) и [тестовый API](https://github.com/androidbroadcast/Featured/blob/0d192c3fbfe286d0e6803812a0cc7b76b05a9b64/featured-testing/README.md).

## 7. Повторить многомодульный запуск

В каталоге `maven-local`, созданном скриптом, есть свой wrapper. Сначала опубликуйте тестовую бинарную библиотеку. Это артефакт потребителя `local.featured.qa:binary:1.0`. `bridge` получает его по координатам. Все исходные зависимости через `project(...)` здесь относятся только к модулям приложения.

```sh
./gradlew :binary:publishToMavenLocal
./gradlew clean :app:assemble :app:test :client:run :client:test
./gradlew :app:assembleQaDebug
./gradlew :app:dependencies --configuration prodDebugRuntimeClasspath
./gradlew :app:dependencies --configuration qaDebugCompileClasspath
./gradlew :app:testProdStagingUnitTest :client:test :client:run -PwithoutIr
```

| Вариант | Лимит приложения | Счётчик библиотеки | Код подмен |
|---|---:|---:|---|
| qaDebug | 40 | 2 | есть |
| prodDebug | 30 | 2 | отсутствует |
| qaRelease | 22 | 3 | отсутствует |
| prodRelease | 21 | 3 | отсутствует |
| qaStaging | 80 | 3 | отсутствует |
| prodStaging | 20 | 3 | отсутствует |

Запустите `./gradlew :app:testQaDebugUnitTest --tests qa.app.MinSdkTest` для отдельной проверки API 23 через Robolectric 4.16.1. При первом запуске Robolectric скачивает свой Android runtime. Проверьте этот тест отдельно от запуска на эмуляторе.

На Android откройте `qa.app.MainActivity`. Она проверяет KMP-значение 1 и принудительное значение из AAR, затем выводит лимит, счётчик и `Pay`. На JVM ожидается `JVM consumer: target=2, fixed=true, calls=1`. На API 36 проверены четыре варианта в UI. На API 29 запущен qaDebug, на API 37.2 с размером страницы 16 КБ — prodStaging. Unit-тесты покрывают все шесть вариантов.

## 8. Диагностика

| Наблюдение | Действие |
|---|---|
| Gradle не находит plugin marker | Проверьте `mavenCentral()` в `pluginManagement.repositories` и фильтр подгрупп. Для Maven Local проверьте также публикацию `:featured-gradle-plugin:publishToMavenLocal` |
| DSL недоступен в applied script | Используйте типизированный `extensions.configure<FeaturedExtension>` и согласованный classpath из примера `buildSrc` |
| Значение библиотеки отличается от ожидания | Проверьте собственный вариант библиотеки, fallback и `values.inspect(param)` |
| Duplicate Featured key | В сообщении указаны владельцы. Экспортируйте общую декларацию. Для независимых параметров задайте разные `key`, одинаковый `remoteKey` допустим |
| Unresolved reference на override | Проверьте точное имя варианта, расположение QA-файла и импорт расширения. Не добавляйте реализацию в общий `implementation` |
| Featured IR disabled | Сборка использует штатный getter. IR подключается только к проверенному Kotlin 2.4.21. Для ручного отключения укажите `compilerPlugin { enabled = false }` |
| После повторной публикации виден прежний код | Выполните проверку с пустым локальным репозиторием по шагу 1 и убедитесь, что все сборки используют один путь |
| Появились дубли классов core | Уберите старые поставщики, инспектор и `featured-legacy-core` из активного графа. Смешивание линеек не поддержано |

Полный список проверок и границы результата приведены в [отчёте](09-acceptance.md).
