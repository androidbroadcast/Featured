# Локальная проверка публикаций Featured 2.0.0-alpha03

Для разработки библиотеки и воспроизведения CI. Для приложения используйте [Maven Central](integration.md).

## V1 · Собрать и проверить публикации

Нужны macOS на Apple Silicon с Xcode для полного набора артефактов, JDK 17,
`ANDROID_HOME` с Android SDK 36 и 37, Python 3 и Gradle Wrapper из репозитория Featured.
На машине с Resource Broker запускайте команды с Gradle через класс `build` из одного
корня Featured, включая Python-скрипт V2. Пример команд для окружения сборки:

```sh
export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
export PATH="$JAVA_HOME/bin:$PATH"
export GRADLE_OPTS=-Dorg.gradle.daemon=false
umask 077
work="$(mktemp -d)"
repo="$work/repo"
mkdir "$repo" "$work/tmp"
export TMPDIR="$work/tmp"

./gradlew --no-daemon --init-script .github/scripts/maven-local.init.gradle.kts \
  -Dmaven.repo.local="$repo" --max-workers=3 \
  :core:publishToMavenLocal :featured-bom:publishToMavenLocal \
  :featured-gradle-plugin:publishToMavenLocal :featured-compiler-plugin:publishToMavenLocal \
  :featured-overrides:publishToMavenLocal :featured-compose:publishToMavenLocal \
  :featured-testing:publishToMavenLocal :featured-testing-junit4:publishToMavenLocal \
  :featured-inspector:publishToMavenLocal :providers:firebase:publishToMavenLocal
python3 scripts/check-publications.py --repo "$repo" --include-inspector
```

Это тот же набор задач, что и в [Build iOS CI](../../../.github/workflows/ci.yml).
Init-скрипт допускает только `publishToMavenLocal` с явным путём и не требует ключей
подписи. Не используйте свой `~/.m2` для этого прогона. Ожидаются 32 публикации, включая
BOM из семи библиотек, оба маркера, их общий Gradle plugin JAR, IR и Android/JVM/Apple
артефакты. Скрипт читает `VERSION_NAME` из корня; копия репозитория без одного маркера
должна завершиться с ошибкой, указывающей на этот POM.

## V2 · Собрать независимые приложения

После V1 в том же окружении выполните:

```sh
python3 scripts/check-consumer.py --repo "$repo" --compatibility --ios
```

Для `--ios` нужен доступный стандартному Gradle запуску симулятор iPhone на Mac;
без флага Kotlin/Native тест на симуляторе не выполняется. Скрипт копирует
[Quick Start](../../../integration/android-quick-start), [многомодульный пример](../../../integration/maven-local)
и [fallback](../../../integration/version-fallback) вместе с wrapper во внешние
каталоги, без `includeBuild`. Запишите путь `Consumer and logs`. Полный прогон проверяет
Debug и Release на SDK 36, шесть вариантов на SDK 37, Kotlin/JVM и Apple, IR on/off,
fallback-компиляторы и минимальные версии Gradle/AGP. Включены ожидаемые ошибки
компиляции и валидации ключей, DEX и classpath, повтор сборки с кешами. Это тестовые
потребители, не отчёт о запуске чужого приложения или о проверке Firebase с сервером.

Для отдельной проверки отсутствия fallback скопируйте Quick Start и wrapper в чистый
внешний каталог, а `$repo` — в `$work/broken`. Уберите из **копии** каталог версии
`2.0.0-alpha03` маркера `dev.androidbroadcast.featured.application.gradle.plugin` в группе
`dev.androidbroadcast.featured.application`. В копии Quick Start запустите
`./gradlew --no-daemon -Dmaven.repo.local="$work/broken" --refresh-dependencies --no-configuration-cache --no-build-cache --info help`.
Разрешение должно завершиться ошибкой именно этого маркера без внешнего запроса его
координаты. С полным `$repo` та же команда должна пройти. Сохраните логи и настройки:
проверка POM в V1 сама по себе не доказывает отсутствие fallback.

Для своего приложения перенесите фильтры из `settings.gradle.kts` Quick Start:
`mavenLocal` включает `dev.androidbroadcast.featured` и подгруппы, а каждый внешний
репозиторий исключает их. Нужны оба блока, `pluginManagement` и
`dependencyResolutionManagement`, и те же ограничения в самостоятельном `buildSrc`,
если он подключает маркеры. Это распространяется и на IR. Остальные зависимости
доступны в обычных репозиториях. Передавайте `-Dmaven.repo.local="$repo"` всем
сборкам и при синхронизации IDE. Версия `local.featured.qa:binary` относится только к
фикстуре: многомодульный пример сначала публикует её в тот же изолированный каталог.

## Проверка опубликованной alpha03

Используйте [исходники релиза](https://github.com/androidbroadcast/Featured/tree/b004ee162dcd6151fcfe2c4adb6fa74079449459)
и отдельный Android-проект из [инструкции](integration.md). Подключите оба плагина и библиотеки
из Maven Central с номером `2.0.0-alpha03`. Уберите `mavenLocal()` и подстановку исходников Featured.
В каждом из двух блоков репозиториев внутри объявлений Google и Plugin Portal добавьте
`content { excludeGroupAndSubgroups("dev.androidbroadcast.featured") }`. Для `mavenCentral()` оставьте доступ к этой группе.

```sh
./gradlew :app:assembleDebug :app:assembleRelease :app:bundleRelease --refresh-dependencies --info
cat app/build/featured/debug/policy.txt
cat app/build/featured/release/policy.txt
```

Проверьте источник обоих маркеров плагинов, реализации плагина и core.
Для примера из инструкции `checkout.express` должен оставаться динамическим в debug и
получить `force(false)` в release. Отдельно [проверьте содержимое APK и AAB](../2.0/removal.md#проверить-свои-apk-и-aab).
