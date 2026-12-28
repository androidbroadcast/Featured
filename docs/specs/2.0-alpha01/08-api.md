# Публичный API · Featured 2.0.0-alpha01

> Архив версии 2.0-alpha01. Для новой интеграции используйте [alpha03](../2.0-alpha03/integration.md). При обновлении [пересоберите все модули](../2.0-alpha03/integration.md#миграция-с-alpha02).

> [DSL Featured 2.0.0-alpha02](https://github.com/androidbroadcast/Featured/blob/70d94cdea0f08afd49de1a6fdb58c2e4ac05efe9/docs/specs/2.0/dsl.md) описан отдельно. Операции `category` и `policies` в API alpha01 отсутствуют.

## Координаты

Группа `dev.androidbroadcast.featured`, версия `2.0.0-alpha01`. Для Kotlin Multiplatform используйте корневые координаты. Gradle выбирает платформенный вариант. В Android можно подключить [BOM](../../../featured-bom/build.gradle.kts) и опустить версии у библиотек.

| Артефакт | Назначение | Платформы и область |
|---|---|---|
| `featured-core` | Сессия, чтение, провайдер и снимки | Android, JVM, iosArm64, iosSimulatorArm64 |
| `featured-compose` | Compose Runtime, `LocalConfigValues` и `collectAsState` | commonMain и те же четыре таргета |
| `featured-overrides` | Общая подмена и файл | Те же таргеты, только разрешённая тестовая сборка |
| `featured-firebase-provider` | Firebase Remote Config | Android |
| `featured-testing` | `testConfigValues`, `TestRemoteConfig`, `TestSession` | commonTest, Android unit и instrumentation, JVM, iOS |
| `featured-testing-junit4` | `FeaturedRule`, `TestEnvironment` | JVM и Android, JUnit 4.13+ в тестах |
| `featured-bom` | Согласованные версии шести библиотек выше | Gradle platform |
| `featured-gradle-plugin` | DSL и генератор | Classpath сборки |
| `featured-compiler-plugin` | Подстановка фиксированных значений | Classpath компилятора Kotlin 2.4.21 |

Маркеры Gradle публикуются с версией альфы. Для обычного подключения укажите ID и версию в `plugins`. Для [buildSrc](https://github.com/androidbroadcast/Featured/blob/0d192c3fbfe286d0e6803812a0cc7b76b05a9b64/integration/maven-local/buildSrc/build.gradle.kts) используются полные координаты.

- `dev.androidbroadcast.featured:dev.androidbroadcast.featured.gradle.plugin:2.0.0-alpha01`
- `dev.androidbroadcast.featured.application:dev.androidbroadcast.featured.application.gradle.plugin:2.0.0-alpha01`

## Декларации и генерация

[DSL](../../../featured-gradle-plugin/src/main/kotlin/dev/androidbroadcast/featured/gradle/FeaturedExtension.kt) находится в пакете `dev.androidbroadcast.featured.gradle`. Укажите `packageName` и одну или несколько `flags("GroupName")`. По умолчанию видимость `FeaturedVisibility.INTERNAL`. Значения `packageName` и `visibility` на группе заменяют настройки модуля.

```kotlin
"maxItems"(key = "checkout.limit", default = 20) {
    getter = "readLimit"
    remoteKey("size")
    defaultFor("qaDebug", 40)
    resolverFor("qaDebug", Resolver.Standard)
    forceFor("prodRelease", 10)
}
```

- Имя свойства, прикладной `key` и `remoteKey` независимы. Ключ обязателен и уникален во всём активном графе. Разные ключи могут ссылаться на один `remoteKey`.
- Допустимы `Boolean`, `Int`, `Long`, конечный `Double` и `String`. Используйте `5000L` для Long. Тип задаёт обязательный `default`. `ConfigParam<T>` инвариантен. Ручная фабрика параметров в пользовательский API не входит.
- Android принимает полное имя варианта своего модуля. С alpha02 отключение через `beforeVariants` сохраняет валидность правил для этого имени. Неизвестное имя остаётся ошибкой. Для KMP в каждой операции `...For` первый аргумент заменяется на `target("iosSimulatorArm64")` или другое объявленное имя. Обычный Kotlin/JVM использует базовые правила.
- `defaultFor` и `resolverFor` совместимы между собой. `forceFor` исключает обе операции для того же условия. Дубликат правила и неизвестная цель приводят к ошибке.
- Генерируются объект `CheckoutFlags`, класс `CheckoutFlagsSnapshot` и расширения `ConfigReader`. У Boolean имя по умолчанию `isNewCheckoutEnabled()`, у остальных `getMaxItems()`. Настройка `getter` меняет только имя функции.
- Оба идентификатора плагина включают генератор. Применяйте один из них к каждому модулю с декларациями и к приложению. Обычный Android application проверяет индекс ключей до сборки варианта, JVM с `application` до `jar` и `run`. Входы — локальная DSL и бинарные аннотации выбранных зависимостей. Аннотации обрабатывает сборка. Список владельцев доступен в `build/featured/<variant>/keys.txt`.
- IR включён по умолчанию для 2.4.21. Плагин меняет только прямые вызовы сгенерированных фиксированных getter с известным типом. Выражение получателя вычисляется один раз. Оператор `values[p]` и произвольная обёртка сохраняют обычную семантику. Удаление недостижимых веток зависит от последующих оптимизаций.

## Чтение

Пакет `dev.androidbroadcast.featured`. См. [типы](../../../core/src/commonMain/kotlin/dev/androidbroadcast/featured/ConfigParam.kt), [реализацию](../../../core/src/commonMain/kotlin/dev/androidbroadcast/featured/Featured.kt) и [Android ABI](../../../core/api/android/featured-core.api). Элементы, требующие `FeaturedInternalApi`, предназначены для генератора и адаптеров. В прикладном коде opt-in не нужен.

| Выражение | Результат |
|---|---|
| `Featured.create { provider(remote) }` | Приостанавливаемое открытие сессии, провайдер опционален |
| `session.configValues` | Готовый `ConfigValues` |
| `p.key` и `p.defaultValue` | Прикладной ключ и базовое значение |
| `values.defaultValue(p)` | Дефолт для варианта или таргета до применения resolver |
| `values[p]`, `values.getMaxItems()` | Синхронный результат из памяти |
| `values.inspect(p)` | `ConfigValue<T>` со свойствами `value`, `source` и `candidate` |
| `values.observe(p)` | `Flow<T>` с актуальным первым и отличающимися последующими значениями |
| `values.snapshot()` | Приостанавливаемый захват `ConfigSnapshot`, реализующего `ConfigReader` |
| `values.snapshot(CheckoutFlags)` | Типизированные поля группы и `inspect(p)` |
| `values.snapshots(CheckoutFlags)` | Согласованные версии группы с подавлением повторов и посторонних изменений |
| `session.close()` | Завершение подписок сессии. Снимки, провайдер приложения и общее хранилище сохраняются |

У снимка доступно синхронное чтение с прежним происхождением, даже если его впервые прочитали после закрытия. Смена только источника при том же результате видна через `inspect`. Потоки значений используют актуальное состояние и могут пропускать промежуточные состояния при медленном потребителе.

## Как принимается решение

Порядок — фиксация, корректная подмена, затем [встроенное правило](01-domain.md). Булева таблица по ссылке проверяется на всех шести сочетаниях входов. В остальных типах доступны только две первые политики.

| Resolver | Результат |
|---|---|
| `Standard` | Корректный активный кандидат, иначе дефолт сборки |
| `DefaultOnly` | Дефолт сборки, провайдер пропускается |
| `RemoteRequired` | Только корректный серверный true включает флаг |
| `AllOf` | Дефолт и кандидат одновременно true |
| `AnyOf` | Хотя бы один из двух true |

Последние три требуют `remoteKey`. `Source` принимает `FORCED`, `OVERRIDE`, `DEFAULT`, `REMOTE` или `COMBINED`. Если `RemoteRequired` срабатывает без кандидата, источник — `COMBINED`, а статус объясняет отсутствие. `AllOf` и `AnyOf` всегда комбинируют входы.

`CandidateStatus` различает `UNUSED`, `DISCONNECTED`, `MISSING`, `INVALID`, `ERROR` и `PRESENT`. Строки Boolean разбираются строго как `true` и `false`. Переполнение целого, `NaN` и бесконечность дают `INVALID`. Пустая строка является значением для String. Нули и false сохраняются.

## Контракт провайдера

[RemoteConfig](../../../core/src/commonMain/kotlin/dev/androidbroadcast/featured/RemoteConfig.kt) принадлежит приложению. Предоставьте `active: StateFlow<RemoteValues>` и `suspend fun refresh(): UpdateResult`. Для чтения `RemoteValues.get(key)` используйте только память. Верните `null` при отсутствии кандидата, сохранив допустимые нули, false и пустые строки. Для поддержки снимков публикуйте новый неизменяемый `StableValues` целиком при каждой активации. `activeValues(map)` копирует карту. Изменять уже опубликованную версию нельзя.

```kotlin
import dev.androidbroadcast.featured.RemoteConfig
import dev.androidbroadcast.featured.RemoteValues
import dev.androidbroadcast.featured.UpdateResult
import dev.androidbroadcast.featured.activeValues
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class ExampleRemote(private val load: suspend () -> Map<String, String>) : RemoteConfig {
    private val current = MutableStateFlow<RemoteValues>(activeValues(emptyMap()))
    override val active: StateFlow<RemoteValues> get() = current

    override suspend fun refresh(): UpdateResult {
        current.value = activeValues(load())
        return UpdateResult.Success
    }
}
```

- `initialize()` вызывается при создании сессии, после подготовки слоя подмен. Подготовьте существующие локальные данные. Ошибка загрузки хранилища подмен прерывает создание. Ошибка удалённой инициализации доступна через `initializationError`. Успешная активация или refresh позволяют восстановиться. Свойство ошибки описывает момент открытия сессии.
- `fetch()` подготавливает ответ. `activate()` публикует его атомарно. `refresh()` отвечает за полный цикл. При повторных и параллельных вызовах команда передаётся каждый раз. Очереди сети, повторов и срока годности в core нет.
- `session.updates` передаёт `PendingUpdate(keys)` с исходными серверными ключами, если они доступны. Уведомление само по себе не активирует данные. Наблюдение итоговых значений зависит от `active`.
- `Success` означает успешную команду, `NoChanges` требует явного подтверждения, `Failure(cause)` сообщает об ошибке. Отмена корутины распространяется. Неподдерживаемые команды и захват при нестабильном провайдере выбрасывают `UnsupportedOperationException`. При отсутствии провайдера локальные снимки доступны.
- Сетевой запрос запускает вызывающая корутина. Её жизненным циклом управляет приложение. Закрытие одной сессии оставляет переданный провайдер доступным другим потребителям. На выходе пользователя отмените принадлежащие ему запросы.

## Интеграции

| Сценарий | Прикладной API | Исходники |
|---|---|---|
| Compose | `values.collectAsState(p)`, `values.collectAsState(group)`, `values.collectAsState(group, initial)` | [featured-compose](../../../featured-compose/src/commonMain/kotlin/dev/androidbroadcast/featured/compose) |
| Отдельное тестовое хранилище | `FeaturedOverrides`, `FileOverrideStorage`, `OverrideStorage`, `values.override(p, value)`, `values.resetOverride(p)` | [featured-overrides](../../../featured-overrides/src/commonMain/kotlin/dev/androidbroadcast/featured/overrides) |
| Unit и KMP | `testConfigValues { set(p, value) }`, `TestRemoteConfig`, `TestSession.create` | [featured-testing](../../../featured-testing/src/commonMain/kotlin/dev/androidbroadcast/featured/testing) |
| JUnit 4 | `FeaturedRule(environment)`, `TestEnvironment.install(featured)` | [featured-testing-junit4](../../../featured-testing-junit4/src/main/kotlin/dev/androidbroadcast/featured/testing/junit4) |
| Android Remote Config | `FirebaseConfigValueProvider(sdk)`, `reloadActive()` | [featured-firebase-provider](../../../providers/firebase/src/main/kotlin/dev/androidbroadcast/featured/firebase) |

[Пошаговое подключение](07-integration.md) · [Результаты по платформам и критериям](09-acceptance.md)
