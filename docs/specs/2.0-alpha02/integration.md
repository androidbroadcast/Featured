# Подключение кандидата Featured 2.0.0-alpha02

Кандидат собирается локально из ветки 2.0. Он не опубликован. Для Maven Central используйте
[инструкцию alpha01](../2.0-alpha01/07-integration.md), не смешивая её артефакты с кандидатом.

## V1 · Собрать и проверить публикации

Нужны macOS на Apple Silicon с Xcode для полного набора артефактов, JDK 17,
`ANDROID_HOME` с Android SDK 36 и 37, Python 3 и Gradle Wrapper из checkout кандидата.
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
`2.0.0-alpha02` маркера `dev.androidbroadcast.featured.application.gradle.plugin` в группе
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

Для отдельной проверки опубликованной alpha01 используйте [срез `0d192c3`](../2.0-alpha01/07-integration.md)
с собственным чистым Gradle user home. Удалите `mavenLocal` из Quick Start и исключите
Featured с подгруппами из Google и Plugin Portal в обоих блоках, где они объявлены.
`assembleDebug assembleRelease testDebugUnitTest --refresh-dependencies --info` должен
резолвить marker, implementation и core alpha01 только из Maven Central.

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
   на флаге и привяжите [профили](../2.0/dsl.md) с `dynamic()` или `force(false)` в
   конечном Android, iOS или Desktop приложении. Удаление недостижимого кода проверяйте
   после финальной оптимизации, не по значению дефолта.
5. [Inspector](../../../featured-inspector/README.md) и запись подмен — только в QA.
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

## Чеклист следующего раунда [#376](https://github.com/androidbroadcast/Featured/issues/376)

Для каждого пункта укажите **pass / fail / N/A** (для N/A — почему), окружение и наблюдение:

- Версии Featured, Gradle, AGP, Kotlin, JDK, IDE и ОС; вариант, устройство/SDK и режим IR.
- Из чистого состояния: sync, build и запуск. Из IDE перейти к объявлению, добавить
  флаг в модуле-производителе, прочитать в приложении и удалить; повторная сборка не
  должна оставлять старый геттер или ссылку на удалённый флаг.
- Холодное чтение: первое значение и его источник. Перейти с карты A на B, где ключ
  удалён; подтвердить fallback и `MISSING`, а не старое значение или старую ошибку.
- Ошибка открытия/обновления, retry, отмена и смена аккаунта: сверить диагностику,
  восстановление и отсутствие переноса значений между аккаунтами.
- Если fetch/activate разделены, проверить значение до и после явной активации.
  Зафиксированный ранее снимок не меняется после публикации или закрытия сессии.
- В QA внести подмену, перезапустить, проверить значение и источник, затем сбросить.
- Выполнить тесты с изолированной сессией и проверить release dependency graph:
  Inspector, overrides и testing отсутствуют в production; сверить фиксированные ветки в бинарнике.

Не используйте production-данные. Для сбоя приложите отдельно минимальный обезличенный
repro (шаги, ожидание, результат, диагностика без секретов). Замечания об удобстве IDE,
API и DSL оформите отдельно. Этот чеклист не означает, что раунд уже проведён.
