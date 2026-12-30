# Featured 2.0.0-alpha04

[BOM в Maven Central](https://repo.maven.apache.org/maven2/dev/androidbroadcast/featured/featured-bom/2.0.0-alpha04/featured-bom-2.0.0-alpha04.pom) · [Исходники релиза](https://github.com/androidbroadcast/Featured/tree/c6815c8c0fd49c9ce30982e618bcf498daafa6bc) · [Проверка публикации](verification.md#после-публикации)

При переходе с [alpha03](../2.0-alpha03/integration.md) укажите `2.0.0-alpha04` для обоих плагинов и BOM. Пересоберите все модули, которые выпускают или используют AAR, JAR и KLIB. В [примере для Android](../../../integration/version-catalog/README.md) основной проект и включённая сборка читают одну версию из `gradle/libs.versions.toml`.

## Где искать настройки флага

Если в библиотеке есть только `config`, откройте модуль приложения. Профиль выбирается для конкретной сборки. Проследим путь `demo.banner` в примере.

| Что проверить | Где посмотреть |
| --- | --- |
| Кому принадлежит ключ и какое значение он получает по умолчанию | В [`:flags`](../../../integration/version-catalog/flags/build.gradle.kts) блок `flags` объявляет `demo.banner` со значением `false`. |
| Когда флаг можно менять | Там же `config` задаёт базовый режим `local()`. Для `profile("production")` он заменяется на `force(false)`. Правила могут жить и в другом модуле, как для `demo.rollout` в [`:rollouts`](../../../integration/version-catalog/rollouts/build.gradle.kts). |
| Какое правило получит приложение | В [`:app`](../../../integration/version-catalog/app/build.gradle.kts) блок `profiles` связывает `debug` с `development`, а `release` с `production`. В debug действует базовый режим. В release флаг всегда выключен. |
| Что увидит тест библиотеки без сборки приложения | [Конвенция](../../../integration/version-catalog/build-logic/src/main/java/demo/FeaturedReader.java) подключает плагин в [`:reader`](../../../integration/version-catalog/reader/build.gradle.kts) и выбирает `development` через `testProfile`. Без выбора действует базовый режим. |
| Где изменить значение на устройстве | В debug [редактор](../../../integration/version-catalog/app/src/debug/kotlin/demo/app/Editor.kt) включает флаг и отменяет запись. [Тест](../../../integration/version-catalog/app/src/testDebug/kotlin/demo/app/EditorTest.kt) показывает, как подключить хранилище к сессии. |

После сборки сравните [отчёты двух выходов](#сравнение-двух-выходов). Для `demo.banner` изменится режим, а `demo.rollout` останется под удалённым управлением.

## Инструменты QA

Для своего экрана включите `overrideEditor()` в профиле QA. Создайте один
[`FeaturedOverrides` на хранилище](../../../featured-overrides/README.md#persistent-qa-overrides)
и передайте его через `overrides(shared)` при создании каждой сессии. Затем вызовите
`session.configValues.overrideEditor()` в коде QA. При смене аккаунта создайте редактор заново.

В [примере без Compose](../../../featured-overrides/README.md#build-your-own-override-ui)
показаны наблюдение за строками, проверка ввода, предварительный просмотр и отмена последней
записи. `Off` сохраняет явное значение `false`. `Auto` снимает подмену и возвращает актуальное
значение по правилам флага. В production оставьте профиль без инструментов QA.

Готовый [Inspector](../../../featured-inspector/README.md) поддерживает прежний вызов
с `configValues`. Через `InspectorHost` можно разрешить команды провайдера, включить
историю и задать политику копирования отчётов и пресетов. Без явного разрешения значения
в буфер обмена не попадают. Сценарии с ошибками и восстановлением воспроизводятся
[офлайн в Checkout lab](../../../sample/README.md#reproduce-provider-problems-offline).
Эксперимент по [подсчёту чтений](../../../benchmarks/tracing/README.md) остался за
пределами публикуемых библиотек.

[Проверка релизного кандидата и отдельного потребителя](verification.md)

## Проверка каталога и профиля

В модуле фичи вызовите `featured { requireConfigByDefault() }`, чтобы потребовать настройку для каждого Boolean, который связывается через каталог. Порядок вызова относительно `flags` не важен. Явный `local()` и запись из другого модуля в выбранном графе подходят. Скалярные параметры и флаги с inline-правилами сохраняют своё поведение. Без этого вызова по-прежнему можно поставить `requireConfig()` на отдельных флагах, остальные получают локальный default.

В приложении проверьте результат выбора профиля до упаковки. В примере все эксперименты должны быть выключены, один rollout должен остаться удалённым.

```kotlin
import dev.androidbroadcast.featured.gradle.FlagMode

featured {
    profiles {
        android("debug", "development")
        val production = profile("production") {
            allowModes(FlagMode.FORCED_OFF)
            allowModes("demo.rollout", FlagMode.REMOTE)
        }
        android("release", production)
    }
}
```

`allowModes` принимает один или несколько режимов. Доступны `LOCAL`, `REMOTE`, `FORCED_OFF` и `FORCED_ON`. Правило конкретного ключа полностью заменяет общее и требует, чтобы ключ присутствовал в выходе. Для `DefaultOnly` действует `LOCAL`. Проверка охватывает Boolean из каталогов, в том числе локальное поведение при отсутствии записи. Выбор сделан после всех замен профиля и до R8. Ошибка называет выход, владельца, ключ, выбранный режим и требование. Для проверки удаления ветвей используйте [отдельные проверки бинарников](../2.0/removal.md).

## Модульные тесты

В модуле, запускающем JVM-тесты библиотеки, примените `dev.androidbroadcast.featured`, в самостоятельном приложении — `dev.androidbroadcast.featured.application`. Это нужно и модулю без деклараций. [Проверка в конвенциях](../../../featured-gradle-plugin/README.md#checking-shared-build-logic) диагностирует пропущенную привязку. Без плагина или конвенции одна зависимость на библиотеку не может зарегистрировать проверку в Gradle.

```kotlin
featured {
    testProfile("development")
    testProfile("production", task = "testReleaseUnitTest")
}
```

При базовом `force(false)` и замене `profile("development") { local() }` теперь можно проверить обе ветви через `testConfigValues`. Указание точного имени задачи JVM или линковки Native имеет приоритет. По умолчанию действует базовый режим. Фиксированный режим отклоняет запись. Изолированные тесты используют только свой граф и при отсутствии внешнего каталога сохраняют default декларации даже при строгой настройке. Для явного подключения каталога добавьте его в `testImplementation`. Выбор тестов не меняет опубликованную библиотеку и привязки приложения.

## Сравнение двух выходов

Плагин приложения записывает `policy.txt` и версионированный `policy.json` рядом с ним. После [сборки примера](../../../sample/README.md#verify-the-sample) выполните команду из корня. Пути считаются относительно модуля. Можно указать абсолютные пути к отчётам предыдущей сборки.

```sh
./gradlew :sample:android-app:compareFeaturedPolicies \
  -Pfeatured.before=build/featured/debug/policy.json \
  -Pfeatured.after=build/featured/release/policy.json
```

| Модуль | Первый выход | Второй выход |
| --- | --- | --- |
| android-app | debug | release |
| desktop | jvmLocal | jvmDistribution |
| ios-app | iosSimulatorArm64DebugFramework | iosSimulatorArm64ReleaseFramework |

Задача читает два готовых файла и сохраняет `build/featured/comparison.txt`. Строки отсортированы по ключу приложения. Метки `ADDED`, `REMOVED`, `CHANGED` и `UNCHANGED` учитывают объявление, режим и его источник. `<missing>` означает отсутствие декларации. В alpha03 категории заменены каталогами. В отчёте `declaration` означает fallback декларации, `base` базовое правило, `profile` замену конкретного флага, `producer` собственную логику фичи без привязки. Пример показывает смену решения для `checkout.enabled` и неизменный `dynamic()` для `promo.banner`. Данные провайдера в отчёт не входят. Сравнение не требует запуска приложений и не добавляет код в сборку.
