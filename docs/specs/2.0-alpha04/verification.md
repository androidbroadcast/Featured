# Проверка Featured 2.0.0-alpha04

Соберите библиотеки и потребителей из одного коммита с `VERSION_NAME=2.0.0-alpha04`.
Путь к локальному репозиторию должен быть новым для каждого кандидата.

## V1 · Собрать и проверить публикации

Нужны macOS на Apple Silicon с Xcode для полного набора артефактов, JDK 17,
`ANDROID_HOME` с Android SDK 36 и 37, Python 3 и Gradle Wrapper из репозитория Featured.
На macOS выберите JDK 17 командой `export JAVA_HOME="$(/usr/libexec/java_home -v 17)"`.
На Linux доступны Android, JVM и кросс-компиляция KLIB. Для запуска iOS нужны Xcode
и симулятор на Mac.

```sh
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

Проверьте оба маркера плагинов, реализацию, IR, BOM и библиотеки.
Локальная сборка не требует учётных данных для публикации.

## V2 · Собрать независимые приложения

Выполните в том же окружении из корня проекта.

```sh
python3 scripts/check-consumer.py --repo "$repo" --compatibility
python3 scripts/check-alpha01-regressions.py --repo "$repo"
python3 scripts/verify-application-policies.py --repo "$repo" --negative --panel
python3 scripts/verify-application-policies.py --repo "$repo" --ir
python3 scripts/verify-flag-removal.py --repo "$repo"
python3 scripts/verify-flag-removal.py --repo "$repo" --ir
```

Для проверки iOS до линковки на Linux или macOS выполните
`python3 scripts/verify-sample-policies.py --apple-klibs`. Команда собирает KLIB
каталога Inspector и политик для устройства и симулятора, проверяет зависимости
основной компиляции и сравнивает отчёты Checkout lab. Здесь проверяется в том
числе выбор единственной версии библиотеки, которую используют и приложение,
и Inspector. Линковка и запуск на симуляторе остаются отдельными проверками.

На Mac добавьте `--ios` к `check-consumer.py` и к обоим вызовам каждого скрипта
`verify-*.py` выше. [CI](../../../.github/workflows/ci.yml) отдельно проверяет
Kotlin/Native, Swift и [Checkout lab](../../../sample/README.md#verify-the-sample).
Файлы для анализа бинарника и отчёты о профилях проверяются раздельно.

Для быстрой проверки одной версии во всех модулях запустите
`python3 scripts/check-consumer.py --repo "$repo" --catalog-only`.
Этот сценарий входит и в полный прогон. Он проверяет модуль без своих флагов,
оба режима тестов, ошибочные конфигурации, сравнение профилей и собственный
редактор без Compose. Сборка `build-logic` подключает только конвенции примера.
Артефакты Featured во всех проектах разрешаются из указанного репозитория.

## После публикации

30 декабря 2026 года [задача публикации](https://github.com/androidbroadcast/Featured/actions/runs/52658148870) завершилась с ошибкой. Gradle
ждал подтверждения от Central 900 секунд, последним статусом был `PUBLISHING`.
Обе загрузки Central принял в автоматическом режиме. Повторная загрузка не потребовалась.

В Maven Central доступны все 32 публикации, в том числе [BOM](https://repo.maven.apache.org/maven2/dev/androidbroadcast/featured/featured-bom/2.0.0-alpha04/featured-bom-2.0.0-alpha04.pom),
[маркер библиотеки](https://repo.maven.apache.org/maven2/dev/androidbroadcast/featured/dev.androidbroadcast.featured.gradle.plugin/2.0.0-alpha04/dev.androidbroadcast.featured.gradle.plugin-2.0.0-alpha04.pom)
и [маркер приложения](https://repo.maven.apache.org/maven2/dev/androidbroadcast/featured/application/dev.androidbroadcast.featured.application.gradle.plugin/2.0.0-alpha04/dev.androidbroadcast.featured.application.gradle.plugin-2.0.0-alpha04.pom).
Для 29 бинарных файлов проверены размер и SHA-512 из метаданных Gradle.
В отдельном Android-проекте с чистым кэшем Gradle прошли тесты `:reader` и `:app`.
В DEX debug присутствует редактор без Compose и Inspector. В DEX release отсутствует
пакет `dev.androidbroadcast.featured.overrides`.

### Как повторить проверку

Возьмите [исходники релиза](https://github.com/androidbroadcast/Featured/tree/c6815c8c0fd49c9ce30982e618bcf498daafa6bc). Скопируйте [проект с каталогом версий](../../../integration/version-catalog/README.md)
в чистый каталог вне репозитория. Добавьте wrapper, используйте новый `GRADLE_USER_HOME`
и не задавайте `maven.repo.local`. Выполните команды из README с
`--refresh-dependencies --info`. Проверьте, что Maven Central отдаёт оба маркера,
реализацию плагина, BOM и библиотеки для версии `2.0.0-alpha04`. Убедитесь,
что `demo.banner` в release получает `force(false)`, а `demo.rollout` остаётся
динамическим.
