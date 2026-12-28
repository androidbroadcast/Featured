# Featured 2.0 · Объявления и политики

[Спецификация](README.md) · [Удаление кода](removal.md)

**Если `default` имеет тип Boolean, это флаг.** В Kotlin вызовите сгенерированный
геттер прямо в условии. Числа и строки остаются параметрами конфигурации.

Категории, профили приложения и правила `replace` доступны начиная с 2.0.0-alpha02.
Для них понадобятся совместимые версии генератора и Runtime. В опубликованной
alpha01 этой возможности нет. В проекте без профилей сохраняется локальный
`forceFor` для флагов без категории. Его значение выбирается при компиляции фичи.

## В модуле фичи

Примените `dev.androidbroadcast.featured` к модулю фичи и подключите `featured-core`.
В `checkout/build.gradle.kts` объявлены числовой параметр и переключатель ветки кода.

```kotlin
import dev.androidbroadcast.featured.gradle.FlagCategory

featured {
    packageName = "sample.checkout"
    flags("CheckoutFlags") {
        "limit"(key = "checkout.limit", default = 12) {
            remoteKey("limit")
        }
        "express"(key = "checkout.express", default = false) {
            category(FlagCategory.Experimental)
            remoteKey("express")
        }
    }
}
```

В `offers/build.gradle.kts` другая фича независимо объявляет свой переключатель.

```kotlin
import dev.androidbroadcast.featured.gradle.FlagCategory

featured {
    packageName = "sample.offers"
    flags("OfferFlags") {
        "gift"(key = "offers.gift", default = false) {
            category(FlagCategory.Rollout)
            remoteKey("gift")
        }
    }
}
```

- В профилях приложения `category` выбирает политику сборки для целой категории
  флагов. `Experimental` и `Rollout` — типизированные метки. Каждый профиль
  назначает действие явно. Категорию можно задать ровно один раз и только у Boolean.
  Пропуск категории у флага в продукте с профилями — ошибка.
- При `dynamic()` применяются подмены и [resolver](../2.0-alpha01/01-domain.md).
  По умолчанию действует `Resolver.Standard`. Для `RemoteRequired`, `AllOf`
  и `AnyOf` нужен `remoteKey`. Локальный флаг можно проверять через подмены.
  `DefaultOnly` или отсутствие `remoteKey` сами по себе не фиксируют флаг.
- В модели с профилями выбор политики флага принадлежит продукту. У такого флага
  запрещены `defaultFor`, `resolverFor` и `forceFor`. Для чисел и строк остаётся
  [DSL параметров](../2.0-alpha01/08-api.md). Профиль не меняет тип параметра.
- Группа по умолчанию `internal`. Для чтения из другого модуля владелец явно
  выбирает `visibility = FeaturedVisibility.PUBLIC` и экспортирует core через `api`.
  Каталогу QA и настройкам продукта достаточно схемы и сгенерированных связей.
  Они не меняют видимость пользовательских типов.

В `commonMain` код одинаков для всех приложений и профилей.

```kotlin
internal fun checkout(values: ConfigReader): String =
    if (values.isExpressEnabled()) expressPayment() else standardPayment()
```

### Публичное чтение

`CheckoutFlags.express` имеет тип `FeatureFlag`. Это ссылка для `set`, `reset`,
`override` и `resetOverride`. Из неё нельзя получить текущее значение,
дефолт или `ConfigParam<Boolean>` через прикладной API. Владелец может настроить имя геттера через
`getter`. При этом генерируется ровно одна функция чтения.

```kotlin
val test = testConfigValues { set(CheckoutFlags.express, true) }
check(test.isExpressEnabled())
```

`session.configValues`, полный снимок и снимок группы реализуют `ConfigReader`. Везде вызывается
та же функция. Для последовательности согласованных решений можно передавать снимок
в функцию `checkout` выше. Поток `values.snapshots(CheckoutFlags)` отслеживает
изменения значений своей группы. В Compose при изменении группы приходит новый снимок.

```kotlin
val reader: ConfigReader = values.collectAsState(CheckoutFlags).value ?: values
if (reader.isExpressEnabled()) ExpressCheckout() else StandardCheckout()
```

До первого снимка читаются текущие значения сессии. Для снимков провайдер должен
публиковать `StableValues`. Используйте в подписке только флаги выбранной группы.
Смена аккаунта пересоздаёт состояние. Подписка сама по себе может остаться в сборке.

Не компилируются `values[CheckoutFlags.express]`, `values.inspect(CheckoutFlags.express)`,
`values.defaultValue(CheckoutFlags.express)`, `values.observe(CheckoutFlags.express)`,
`values.collectAsState(CheckoutFlags.express)` и поле `snapshot.express`.
Это проверяется [компиляцией внешнего приложения](../../../scripts/check-consumer.py).
Служебные операции Inspector требуют явного opt-in в Kotlin и скрыты от Java и Swift.
Диагностика флага доступна на панели.

**Совместимость.** Смена типа ссылки и удаление Boolean-поля снимка нарушают
совместимость с кодом, сгенерированным alpha01. Обновите плагин, runtime, библиотеки
подмен и тестов вместе, затем заново соберите производителей и потребителей.
В собственных реализациях `TestValuesBuilder` реализуйте `set(FeatureFlag, Boolean)`.
У ранее собранных AAR, JAR и KLIB прежние входы сохраняются до пересборки.

## В продукте

Примените `dev.androidbroadcast.featured.application` к каждому конечному модулю,
включая модуль, который линкует Kotlin/Native framework, и Desktop launcher.
Добавьте один блок `policies` на модуль. Пример для Android с flavor `demo`.
Общие определения профилей можно вынести в convention plugin продукта.
Типы `CheckoutFlags` и `OfferFlags` на classpath скрипта Gradle не нужны.
Плагин конечного модуля обязателен, даже если собственных деклараций в нём нет.
При его отсутствии открытые ссылки в готовой библиотеке могут привести к ошибке
при первом чтении. С плагином пропущенный профиль диагностируется во время сборки.

```kotlin
import dev.androidbroadcast.featured.gradle.FlagCategory

featured {
    policies {
        val qa = profile("qa") {
            policy(FlagCategory.Experimental) { dynamic() }
            policy(FlagCategory.Rollout) { dynamic() }
            overrides()
            inspector()
        }
        val production = profile("production") {
            policy(FlagCategory.Experimental) { force(false) }
            policy(FlagCategory.Rollout) { dynamic() }
        }

        android("demoDebug", qa)
        android("demoRelease", production)
    }
}
```

В соответствующих модулях iOS и Desktop с теми же определениями профилей
внутри `policies` используются следующие привязки.

```kotlin
ios("iosSimulatorArm64", "debugFramework", qa)
ios("iosSimulatorArm64", "releaseFramework", production)
ios("iosArm64", "debugFramework", qa)
ios("iosArm64", "releaseFramework", production)
```

```kotlin
desktop("local", qa)
desktop("distribution", production)
```

| Операция | Что выбирает |
|---|---|
| `android(variant, profile)` | Полное имя варианта application с учётом всех flavor dimensions. Для реально отключённого варианта правило допустимо, генерации и упаковки нет |
| `ios(target, binary, profile)` | Объявленный iOS target и точное имя framework в его `binaries`. Два framework одного target могут иметь разные профили |
| `desktop(output, profile)` | Укажите оба выхода. `local` применяется к `run`, `<target>Run`, `runFeaturedDebug` и JVM-тестам. `distribution` добавляет реализацию в `jar` или `<target>Jar` |

`profile` возвращает типизированную ссылку, действующую внутри одного блока.
Имя уникально и соответствует `[a-z][A-Za-z0-9_]*`. Имя не включает возможности QA
автоматически. `overrides()` разрешает подключить хранилище, `inspector()` добавляет
экран и каталог. Без `overrides()` экран работает только для чтения. Профиль без
обоих вызовов исключает обе зависимости. Для поставки production оба вызова запрещены
критериями приёмки независимо от имени профиля.

На Desktop локальные запуски Compose используют выходные файлы компиляции
и локальную политику. Для QA и каталог, и реализация политики учитывают
зависимости `jvmDebug`. Зависимость, подключённая только здесь, отсутствует в
графе поставки. Для отдельной точки входа QA достаточно настроить `mainClass`.
Заменять `classpath` у `run` не требуется.

На iOS доступ к `internal`-группам из других модулей получает только компиляция
сгенерированного каталога. В `iosDebug` и при импорте из Swift сохраняется
видимость приложения. Если профиль включает только `inspector()`, плагин оставляет
транзитивную реализацию подмен для линковки, без доступа к ней из исходников QA.
Сгенерированный экран проверяет разрешение профиля отдельно от наличия хранилища.
Без разрешения недоступны редактирование, сброс строки и общий сброс, даже когда
сессию с подменами передал другой модуль. Код приложения, который сам подключил
API записи, отвечает за свои вызовы самостоятельно.

Каждому включённому выходу с флагами нужен ровно один профиль. Привязка к неизвестному
выходу или повторная привязка — ошибка. Имя задачи, подстрока `release`, тип сборки
библиотеки и глобальный `-Pprofile` не участвуют в выборе. Обычная библиотека без
конечного выхода оставляет выбор потребителю. В её самостоятельных тестах JVM и
Kotlin/Native флаги с категорией получают динамическую реализацию, включая флаги
транзитивных зависимостей. Эта реализация доступна только тестовой программе.

Для Desktop передайте JAR приложения, JAR фич и Runtime оптимизатору как входной код.
В [примере](../../../integration/policies/consumer/launcher/build.gradle.kts) показана
подготовка входов ProGuard. Упаковка неоптимизированных JAR сама по себе сохраняет
код обеих веток. Произвольные задачи запуска и установщики требуют отдельной проверки.

При подключении `inspector()` нужен Compose compiler. На Desktop поместите точку входа
в `src/jvmDebug/kotlin` (KMP) или `src/debug/kotlin` (Kotlin/JVM) и задайте `mainClass`
у `runFeaturedDebug`. На iOS используйте `src/iosDebug/kotlin`, на Android — исходники
выбранного варианта. Для редактирования подключите `overrides()` в профиле и передайте
общий координатор в сессии. Inspector сам зависит от реализации подмен, поэтому
для production исключайте обе опции.

## Исключение для одного флага

Для исключений плагин компилирует отдельный Kotlin-файл продукта
`src/featured/production/Rules.kt` после получения схемы конкретного выхода.
Папка задаёт имя профиля. Файл необязателен. Единственная точка входа в нём
имеет следующий вид с предоставленными генератором типами в том же пакете.

```kotlin
package featured.rules

fun ProductRules.configure() {
    replace(Flags.sample.checkout.CheckoutFlags.express) { dynamic() }
}
```

`Flags.<packageName>.<group>.<property>` — сгенерированная ссылка типа `FlagRef`.
Доступны только флаги выбранного графа. Ссылки не содержат сессию и не требуют
импорта internal-групп. Строкового варианта `replace` нет. Файл компилируется отдельно
для каждого выхода профиля. Если конкретная фича есть лишь в одном flavor, для него
нужен отдельный профиль с этим исключением. Код настроек не поставляется с приложением.

При сборке приложение читает схему из фактических зависимостей. Типы для исключений
можно посмотреть в `build/featured/<output>/rules-api/RulesApi.kt`, результат — в
`build/featured/<output>/policy.txt`. Для примеров выше `<output>` принимает значения
`demoRelease`, `iosArm64ReleaseFramework` или `jvmDistribution`. При наличии `Rules.kt`
плагин компилирует оба файла в отдельном процессе JVM и вызывает `configure`.
Используйте доверенный детерминированный код сборки. Чтение произвольных файлов
и переменных окружения внутри `configure` не учитывается кэшем Gradle.

### Работа с правилами в IDE

После добавления или удаления `Rules.kt` синхронизируйте проект с Gradle. Для профиля
`production` с этим файлом плагин регистрирует отдельный набор исходников
`featuredRulesProduction`. Его два каталога — `src/featured/production` и
`build/featured/rules/production/rules-api`. Оба остаются за пределами исходников
приложения. Для явного обновления типов после чистого импорта выполните

```sh
./gradlew :app:prepareFeaturedRulesProduction
```

Задача читает схемы, не выполняя `configure()`. После генерации из `Rules.kt` можно
перейти к `ProductRules`, `Flags` и конкретным флагам в `RulesApi.kt`. При вводе
`Flags.sample.checkout.CheckoutFlags.` редактор предлагает доступные имена.
Если профиль общий для нескольких выходов, в подсказки попадает пересечение их
булевых флагов. При сборке одного выхода не нужно собирать остальные. Для профиля
с единственным выходом его сборка также обновляет подсказки. Для общего профиля
после изменения графа повторите задачу подготовки. Переименование или удаление
параметра оставляет явную ошибку в устаревшем правиле до исправления ссылки.

## Разрешение политик

1. Проверить уникальность ключей и путей ссылок. Проверить имена профилей и привязки.
2. Для каждой используемой категории требуется одно правило. Правило известной
   категории без фич допустимо для переиспользования профиля. В теле правила ровно
   одна операция из `dynamic()`, `force(false)`, `force(true)`.
3. Применить максимум один `replace` на флаг поверх обязательного правила категории.
   Допустимы те же три операции. Порядок объявления не влияет на результат.
4. Сохранить для каждого флага решение и его происхождение в отчёте сборки.
   Любой конфликт, отсутствующее решение или устаревшая ссылка останавливает сборку
   до упаковки. В диагностике нужны продукт, выход, профиль и проблемная декларация.

| Сценарий | express | gift | limit |
|---|---|---|---|
| qa | Динамический | Динамический | Динамический |
| production без файла исключений | Всегда false | Динамический | Динамический |
| production с показанным исключением | Динамический | Динамический | Динамический |

Новая фича с уже известной категорией автоматически получает политику продукта.
Объявлять её второй раз в приложении или добавлять строковый ключ в список QA не требуется.
