# Featured 2.0.0-alpha02 в многомодульном Android-приложении

> Архив версии 2.0-alpha02. Для новой интеграции используйте [alpha03](../2.0-alpha03/integration.md). При обновлении [пересоберите все модули](../2.0-alpha03/integration.md#миграция-с-alpha02).

Подключите один локальный флаг в модуле фичи. В debug его можно переключать в общей консоли и сохранять выбор между запусками. В release приложение фиксирует флаг в `false`, и R8 может убрать переход на новый экран. Затем добавьте вторую фичу с удалённым флагом.

[Релиз в Maven Central](https://repo.maven.apache.org/maven2/dev/androidbroadcast/featured/featured-core/2.0.0-alpha02/) · [BOM](https://repo.maven.apache.org/maven2/dev/androidbroadcast/featured/featured-bom/2.0.0-alpha02/featured-bom-2.0.0-alpha02.pom) · [Миграция с alpha01](#миграция-с-alpha01)

**Что понадобится.** Пример рассчитан на существующие модули `:app` и `:checkout` с Compose и вариантами `debug` и `release`. Проверенная связка — JDK 17, Gradle 9.4.1, AGP 9.2.1, Kotlin 2.4.21. Для ядра нужны minSdk 23+ и compileSdk 36+, для Inspector — compileSdk 37+ и AGP 9.1+. Для первого запуска достаточно локального флага. Firebase и исходники Featured не нужны.

## 1. Подключите Maven Central

В `settings.gradle.kts` проверьте оба списка репозиториев. Сохраните имеющиеся настройки проекта. Если плагины подключает отдельная сборка `build-logic`, настройте разрешение зависимостей и там.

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
    id("dev.androidbroadcast.featured") version "2.0.0-alpha02" apply false
    id("dev.androidbroadcast.featured.application") version "2.0.0-alpha02" apply false
}
```

## 2. Объявите флаг в фиче

В `checkout/build.gradle.kts` оставьте Android Library и Compose. Добавьте импорт в начало файла, а строки плагинов и зависимостей — в существующие блоки.

```kotlin
import dev.androidbroadcast.featured.gradle.FlagCategory

plugins {
    id("dev.androidbroadcast.featured")
}

dependencies {
    implementation(platform("dev.androidbroadcast.featured:featured-bom:2.0.0-alpha02"))
    implementation("dev.androidbroadcast.featured:featured-core")
    implementation("dev.androidbroadcast.featured:featured-compose")
}

featured {
    packageName = "pilot.checkout"
    flags("CheckoutFlags") {
        "express"(key = "checkout.express", default = false) {
            category(FlagCategory.Experimental)
        }
    }
}
```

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

## 3. Выберите политику в приложении

В `app/build.gradle.kts` сохраните Android Application и Compose. Плагин приложения сам подключает генератор. Профиль QA включает Inspector и запись подмен только для debug.

```kotlin
import dev.androidbroadcast.featured.gradle.FlagCategory

plugins {
    id("dev.androidbroadcast.featured.application")
}

dependencies {
    implementation(project(":checkout"))
    implementation(platform("dev.androidbroadcast.featured:featured-bom:2.0.0-alpha02"))
    implementation("dev.androidbroadcast.featured:featured-core")
}

featured {
    packageName = "pilot.app"
    policies {
        val qa = profile("qa") {
            policy(FlagCategory.Experimental) { dynamic() }
            policy(FlagCategory.Rollout) { dynamic() }
            inspector()
            overrides()
        }
        val production = profile("production") {
            policy(FlagCategory.Experimental) { force(false) }
            policy(FlagCategory.Rollout) { dynamic() }
        }
        android("debug", qa)
        android("release", production)
    }
}
```

При наличии flavors укажите полные имена всех используемых вариантов, например `qaDebug` и `prodRelease`. Для флага с категорией задавайте политику в приложении. Не комбинируйте категорию с `defaultFor`, `resolverFor` или `forceFor` у этого флага.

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

Зарегистрируйте `InspectorRoute` в debug-меню. Экран автоматически собирает группы из графа зависимостей варианта, включая внутренние группы. Без хранилища или без `overrides()` в профиле экран работает только для чтения.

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
        "gift"(key = "offers.gift", default = false) {
            category(FlagCategory.Rollout)
            remoteKey("gift")
        }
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

В QA установите подмену, активируйте противоположное значение на сервере и сбросьте подмену. Должно проявиться последнее активное значение. В release флаг Rollout остаётся динамическим.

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
| Оптимизированные APK и AAB | Удалён переход на Express из проверяемого условия. Оба пути Rollout остаются |

Отчёт показывает выбранную политику. Для подтверждения удаления [проверьте итоговый DEX](https://github.com/androidbroadcast/Featured/blob/70d94cdea0f08afd49de1a6fdb58c2e4ac05efe9/docs/specs/2.0/removal.md#проверить-свои-apk-и-aab). Другие точки входа, DI и правила keep могут сохранить реализацию. Если фича вообще не должна попасть в поставку, исключите её модуль и ресурсы из варианта.

## Миграция с alpha01

1. Поднимите **оба** ID плагина (включая маркеры в `buildSrc`, если они используются),
   BOM и все библиотеки Featured до `2.0.0-alpha02`. Перегенерируйте декларации и
   пересоберите все модули-производители (включая AAR/JAR/KLIB) и их потребителей.
2. Для Boolean используйте сгенерированный геттер на `ConfigValues`, полном или
   групповом снимке. Числа и строки сохраняют прежние API чтения.

   ```kotlin
   // alpha01
   val enabled = values[CheckoutFlags.newCheckout]
   val frozen = values.snapshot(CheckoutFlags).newCheckout
   val updates = values.observe(CheckoutFlags.newCheckout)

   // alpha02 (import example.checkout.isNewCheckoutEnabled)
   val enabled = values.isNewCheckoutEnabled()
   val frozen = values.snapshot(CheckoutFlags).isNewCheckoutEnabled()
   val updates = values.snapshots(CheckoutFlags).map { it.isNewCheckoutEnabled() }.distinctUntilChanged()
   ```

   `map` и `distinctUntilChanged` — расширения `kotlinx.coroutines.flow`; последнее
   сохраняет семантику потока одного флага, если в группе меняются другие поля.
   В Compose берите `values.collectAsState(CheckoutFlags).value ?: values` как
   `ConfigReader`, чтобы сохранить первый кадр до снимка.

   Оба способа подписки на группу захватывают `snapshot()`. Если у вас свой
   `RemoteConfig`, начальная и каждая последующая активная версия должны реализовывать
   `StableValues`: например, публикуйте `activeValues(map)`, который копирует карту.
   Иначе при сборе потока возможен `UnsupportedOperationException`. Это условие снимков,
   а не новое требование к одиночным чтениям: `observe(flag)` в alpha01 работал
   и с обычным `RemoteValues`.

   В исчерпывающий `when` по `ConfigReader` добавьте ветку `is ConfigGroup.Snapshot`:
   это новый прямой подтип, общий для сгенерированных групповых снимков.
3. Ссылка `CheckoutFlags.newCheckout` сменила тип с `ConfigParam<Boolean>` на
   непрозрачный `FeatureFlag`. Она остаётся входом QA и тестовых API, не способом
   чтения в продукте. `values.inspect(flag)` и `values.defaultValue(flag)` больше
   не компилируются для `FeatureFlag`: геттер возвращает итоговое разрешённое значение,
   а источник и диагностику смотрите в QA Inspector.
   `values.override(CheckoutFlags.newCheckout, true)` и
   `testConfigValues { set(CheckoutFlags.newCheckout, true) }` используют новые
   перегрузки. Своя реализация `TestValuesBuilder` дополнительно реализует
   `set(flag: FeatureFlag, value: Boolean)` рядом с `set(param: ConfigParam<T>, value: T)`.
4. `forceFor("release", false)` остаётся правилом варианта модуля и даёт константу
   даже без IR. Чтобы разные продукты принимали разные решения для одного готового
   бинарника, вместо локальных `*For` укажите `category(FlagCategory.Experimental)`
   на флаге и привяжите [профили](https://github.com/androidbroadcast/Featured/blob/70d94cdea0f08afd49de1a6fdb58c2e4ac05efe9/docs/specs/2.0/dsl.md) с `dynamic()` или `force(false)` в
   конечном Android, iOS или Desktop приложении. Удаление недостижимого кода проверяйте
   после финальной оптимизации, не по значению дефолта.
5. [Inspector](https://github.com/androidbroadcast/Featured/blob/70d94cdea0f08afd49de1a6fdb58c2e4ac05efe9/featured-inspector/README.md) и запись подмен — только в QA.
   Для Android Inspector нужен compileSdk 37, для Quick Start без него достаточно 36.
   Для редактирования в приложении с профилями добавьте `overrides()` в QA-профиль
   с `inspector()`. В Android без профилей `inspector { enableFor("qaDebug") }`
   сам добавляет `featured-overrides` и разрешает запись для указанного варианта.
   В обоих случаях передайте один координатор с приватным постоянным файлом при
   создании сессий. Без хранилища экран доступен только для чтения. Тестовые библиотеки
   оставляйте в тестовых конфигурациях.

При восстановлении свежая активная карта имеет приоритет над ошибкой открытия;
удалённый ключ даёт `MISSING`, а старый снимок и `initializationError` сохраняют историю.
Firebase отменяет ожидание, не уже принятый SDK вызов. Успешная активация публикует
карту целиком, следующие reload/activate ждут завершения, fetch остаётся независимым.
Медленный подписчик получает до 256 разных ожидающих ключей; выше лимита `keys == null`
значит перепроверку всего источника. Уведомление не активирует изменения автоматически.
См. [разбор регрессий и ограничения](README.md) и [отдельный серверный сценарий](firebase-live.md).

## Чеклист интеграции

Для каждого пункта укажите **pass / fail / N/A** (для N/A — почему), окружение и наблюдение:

- Версии Featured, Gradle, AGP, Kotlin, JDK, IDE и ОС; вариант, устройство/SDK и режим IR.
- Из чистого состояния: sync, build и запуск. Из IDE перейти к объявлению, добавить
  флаг в модуле-производителе, прочитать в приложении и удалить; повторная сборка не
  должна оставлять старый геттер или ссылку на удалённый флаг.
- Холодное чтение: первое значение и его источник. Перейти с карты A на B, где ключ
  удалён; подтвердить fallback и `MISSING`, а не старое значение или старую ошибку.
- Ошибка открытия/обновления, retry, отмена и при наличии нескольких аккаунтов смена пользователя: сверить диагностику,
  восстановление и отсутствие переноса значений между аккаунтами.
- Если fetch/activate разделены, проверить значение до и после явной активации.
  Зафиксированный ранее снимок не меняется после публикации или закрытия сессии.
- В QA внести подмену, перезапустить, проверить значение и источник, затем сбросить.
- Выполнить тесты с изолированной сессией и проверить release dependency graph:
  Inspector, overrides и testing отсутствуют в production; сверить фиксированные ветки в бинарнике.

Не используйте production-данные. Для сбоя приложите отдельно минимальный обезличенный
repro (шаги, ожидание, результат, диагностика без секретов). Замечания об удобстве IDE,
API и DSL оформите отдельно. Этот чеклист не означает, что раунд уже проведён.

[Воспроизведение CI и проверка локальных публикаций](verification.md) · [Профили и DSL](https://github.com/androidbroadcast/Featured/blob/70d94cdea0f08afd49de1a6fdb58c2e4ac05efe9/docs/specs/2.0/dsl.md) · [Inspector](https://github.com/androidbroadcast/Featured/blob/70d94cdea0f08afd49de1a6fdb58c2e4ac05efe9/featured-inspector/README.md)
