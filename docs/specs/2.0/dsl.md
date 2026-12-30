# Featured 2.0 · Распределённый каталог

[Профили и проверка каталога в alpha04](../2.0-alpha04/README.md) · [Интеграция Android](../../../integration/version-catalog/README.md) · [Миграция с alpha02](../2.0-alpha03/integration.md#миграция-с-alpha02) · [Проверка бинарников](removal.md)

## Декларация

Примените `dev.androidbroadcast.featured` в библиотеке с зависимостью на `featured-core`. В JVM, Android Library и KMP используется один DSL.

```kotlin
featured {
    packageName = "shop.checkout"
    flags("CheckoutFlags") {
        "express"(key = "checkout.express", default = false) {
            description("Оплата в один шаг")
            requireConfig()
        }
        "hints"(key = "checkout.hints", default = true)
    }
}
```

Ключ принадлежит одной декларации в графе сборки. Повторный путь к той же зависимости разрешён. У группы по умолчанию видимость `INTERNAL`. Общую группу объявите в shared-модуле с `visibility = FeaturedVisibility.PUBLIC` и экспортируйте core через `api`. Групп может быть несколько. Видимость влияет на Kotlin API. Для настройки достаточно ключа.

Тип определяется обязательным `default`. Каталог работает с Boolean. Int, Long, Double и String используют настройки производителя. Для Boolean с явной настройкой внутри декларации (`remoteKey`, `resolver`, `defaultFor`, `resolverFor`, `forceFor`) конфигурация также фиксируется у производителя. Вторую настройку такого ключа в каталоге сборка отклонит. При переходе перенесите весь режим в `config`.

## Кто задаёт поведение

Разместите блок в фиче, отдельной библиотеке конфигурации или в конечном модуле. Для библиотеки конфигурации подключите тот же Gradle-плагин и core. Приложение должно зависеть от неё через обычный граф зависимостей. Декларации из соседних проектов вне графа не участвуют.

```kotlin
import dev.androidbroadcast.featured.gradle.Resolver

featured {
    config {
        "checkout.express" {
            force(false)
            profile("development") { local(default = true) }
            profile("qa") { remote("checkout_qa", Resolver.RemoteRequired) }
        }
    }
}
```

На ключ допускается одна конфигурация с одним базовым режимом. Профиль выбирает **полный режим**. Например, `local()` после базового `remote("key", default = true)` вернётся к default декларации и не прочитает серверный ключ. Несколько профилей с одинаковым поведением можно перечислить в `profile("dev", "qa") { local() }`.

| Условие | Результат |
|---|---|
| Нет записи для ключа | Локальный default декларации. При `requireConfig()` сборка продукта завершается ошибкой |
| Есть запись без выбранного профиля | Базовый режим записи |
| Есть правило выбранного профиля | Используется только оно |
| `local(default = true)` | Динамическое значение с локальным default и возможностью подмены |
| `remote("name")` | Активное значение провайдера и `Resolver.Standard`. Можно задать `resolver` и `default` |
| `force(false)` | Фиксация до запуска. Подмены и провайдер не участвуют |
| Два владельца, два режима, повтор профиля или неизвестный ключ | Ошибка сборки |

Для эксперимента, который нельзя поставлять, используйте `requireConfig()`, базовый `force(false)` и явный список разрешённых профилей. Для разных продуктов подключайте разные каталоги. Подключение второго каталога поверх транзитивного с тем же ключом вызовет конфликт.

## В продукте

Примените `dev.androidbroadcast.featured.application` в конечном модуле. Один профиль привязывается к каждому выходу. Используйте подходящую часть примера в соответствующем проекте.

```kotlin
featured {
    profiles {
        val dev = profile("development") {
            inspector()
            overrides()
        }
        val release = profile("production") {}
        profile("qa") {}

        // Android application
        android("demoDebug", dev)
        android("demoRelease", release)

        // Kotlin/Native framework
        for (target in listOf("iosArm64", "iosSimulatorArm64")) {
            ios(target, "debugFramework", dev)
            ios(target, "releaseFramework", release)
        }

        // JVM launcher
        desktop("local", dev)
        desktop("distribution", release)
    }
}
```

Вместо переменной можно передать имя, например `android("release", "production")`. Неиспользуемое на этой платформе имя из общего каталога объявите явно через `profile("qa") {}`. Опечатки в каталоге проверяются даже в неактивных правилах. Android без блока профилей применяет только базовые режимы. При наличии именованных правил укажите профили. Для JVM и iOS явно сопоставьте все выходы при использовании каталога.

Inspector в профиле без `overrides()` работает на чтение. В Android можно отдельно подключить редактируемую панель через `inspector { enableFor("debug") }`. Для сохранения подмен установите хранилище в сессии. Порядок чтения — force, активная подмена, затем [resolver](../2.0-alpha01/01-domain.md).

## Изолированные тесты библиотек (alpha04)

Примените `dev.androidbroadcast.featured` в модуле, который запускает тесты, даже если он только читает флаги из зависимостей. По умолчанию тесты используют базовые режимы. Профиль приложения сюда не передаётся. Если нужный каталог есть только у приложения, добавьте его в `testImplementation` или `commonTest.dependencies`. Без каталога тесты используют default декларации даже при `requireConfig()`.

```kotlin
featured {
    testProfile("production")
    testProfile("development", task = "testDebugUnitTest")
}
```

Для примера выше с `checkout.express` в `testDebugUnitTest` можно передать и `true`, и `false` через `testConfigValues`. Остальные тесты выберут `production` и получат базовый `force(false)`, поскольку у ключа нет правила `production`. Запись в фиксированный флаг по-прежнему завершается ошибкой.

Чтобы выбрать профиль только для одной задачи, оставьте вызов с `task`. Укажите точное имя JVM-задачи тестов (`test`, `jvmTest`, `testDebugUnitTest`) или задачи линковки теста Kotlin/Native (`linkDebugTestIosSimulatorArm64`). Профиль действует только в выбранных тестах библиотеки. Он не меняет AAR, JAR, KLIB или привязки приложения.

В опубликованной alpha03 выбора профиля тестов ещё нет. См. [пример для alpha03](../2.0-alpha03/integration.md#изолированные-тесты-в-alpha03).

Если плагины подключает общая сборочная логика, в ней можно [включить проверку пропущенных привязок](../../../featured-gradle-plugin/README.md#checking-shared-build-logic). Она остановит сборку Android-приложения или JVM-тесты до запуска кода и назовёт модуль, вариант или задачу, недостающий класс и нужный плагин. Сам AAR зарегистрировать такую проверку в другом модуле не может.

## Как проверить

```kotlin
if (values.isExpressEnabled()) expressPayment() else standardPayment()
```

Один и тот же геттер работает с живыми значениями, полным и групповым снимками. `CheckoutFlags.express` служит ссылкой для подмен и тестов. Загляните в `build/featured/<output>/policy.txt` конечного модуля. Там указаны профиль, ключ, режим и его источник. Строка `producer` означает явную локальную конфигурацию у производителя. Состав бинарника проверяйте [отдельно](removal.md#проверка-готовой-библиотеки).
