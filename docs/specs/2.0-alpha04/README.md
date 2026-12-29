# Featured 2.0.0-alpha04

При обновлении с [alpha03](../2.0-alpha03/integration.md) обновите обе версии плагинов, BOM и все производители AAR, JAR и KLIB вместе. [Рабочий пример](../../../integration/version-catalog/README.md) хранит одну версию в `gradle/libs.versions.toml` для основного проекта и включённой сборки.

## Инструменты QA

Для собственного интерфейса включите `overrideEditor()` в профиле QA и создайте
`session.configValues.overrideEditor()` из сгенерированного каталога. В
[примере без Compose](../../../featured-overrides/README.md#build-your-own-override-ui)
показаны поток строк, проверка ввода, предварительный просмотр и отмена последней записи.
В production оставьте профиль без инструментов QA.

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
