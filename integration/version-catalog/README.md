# Одна версия Featured в Android-проекте и build-logic

Для проверки из Maven Central возьмите [пример из тега 2.0.0-rc01](https://github.com/androidbroadcast/Featured/tree/v2.0.0-rc01/integration/version-catalog). Если в каталоге версий из `develop` указан `-SNAPSHOT`, сначала [соберите локальный репозиторий](../../CONTRIBUTING.md#check-the-20-publication-bundle).

Скопируйте каталог примера за пределы исходников Featured. Используйте JDK 17, Gradle 9.4.1 и Android SDK 37. Добавьте Gradle Wrapper из корня репозитория или запускайте его по абсолютному пути. По умолчанию координаты Featured разрешаются только из Maven Central. Для локальной проверки передайте `-Dmaven.repo.local=/путь/к/публикациям` всем запускам.

```sh
./gradlew :reader:testDebugUnitTest
./gradlew :app:assembleDebug :app:assembleRelease :app:testDebugUnitTest
./gradlew :app:compareFeaturedPolicies \
  -Pfeatured.before=build/featured/debug/policy.json \
  -Pfeatured.after=build/featured/release/policy.json
```

[Единственная версия](gradle/libs.versions.toml) задаёт оба маркера плагина, реализацию плагина и BOM. BOM согласует версии библиотек внутри графа зависимостей. Версии Gradle-плагинов выбирает каталог до разрешения этого графа.

| Модуль | Как он подключает Featured |
| --- | --- |
| [flags](flags/build.gradle.kts) | В блоке `plugins` использует `alias(libs.plugins.featured.library)`. Экспортирует core и BOM через `api`, объявляет публичную группу и требует явные настройки. |
| [rollouts](rollouts/build.gradle.kts) | Тем же плагином поставляет удалённый режим для `demo.rollout`. Собственный `demo.badge` сохраняет локальный default. |
| [reader](reader/build.gradle.kts) | Применяет `demo.featured-reader`. [Конвенция](build-logic/src/main/java/demo/FeaturedReader.java) подключает библиотечный плагин и выбирает тестовый профиль. [Тест](reader/src/test/kotlin/demo/reader/ReaderTest.kt) читает флаги без сборки приложения и без собственных деклараций. См. [#398](https://github.com/androidbroadcast/Featured/issues/398). |
| [app](app/build.gradle.kts) | Применяет `alias(libs.plugins.featured.application)`, связывает оба выхода и проверяет итоговые режимы production перед упаковкой. |

Профиль development включает `overrideEditor()`. [Пример без Compose](app/src/debug/kotlin/demo/app/Editor.kt) получает все группы выбранного выхода, включая внутреннюю группу из `:rollouts`. [Тест](app/src/testDebug/kotlin/demo/app/EditorTest.kt) меняет флаг и отменяет запись. В release эта зависимость отсутствует.

`includeBuild("build-logic")` подключает только конвенции приложения. [Настройки включённой сборки](build-logic/settings.gradle.kts) импортируют `../gradle/libs.versions.toml` отдельно. Для кода конвенции [нужна зависимость](build-logic/build.gradle.kts) `implementation(libs.featured.gradle.plugin)`. Плагин можно применять по ID из кода конвенции. Повторно применять его alias в том же модуле не требуется.

Из исходников Featured выполните `python3 scripts/check-consumer.py --catalog-only --repo /путь/к/публикациям`. Скрипт копирует проект во временную папку, проверяет повторную сборку и диагностику для пропущенного каталога, локального эксперимента в production и `force(true)`. Связанные [рецепты интеграции](https://github.com/androidbroadcast/Featured/issues/369).
