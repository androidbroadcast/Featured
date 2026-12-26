# Приёмка Featured 2.0.0-alpha01

Проверка 22 декабря 2026 года. Ветка `2.0` от `develop`, исходный коммит `1f3b74f03c6fd4c7f3dc9aa9a97ff38831e7f7b4` в `androidbroadcast/Featured`. Цель — локальная интеграционная проверка в отдельном приложении.

**Альфу можно подключать из Maven Local в тестовую сборку реального приложения.** Пройдены независимые сборки, запуск Android, Kotlin/Native, Swift и Desktop UI. Проверена локальная работа Android SDK Firebase. Сетевой обмен с живым Firebase и фактический production-проект владельца не проверялись. На момент локальной приёмки удалённой публикации не было. Позже по отдельному запросу владельца версия `2.0.0-alpha01` вышла в [Maven Central](https://repo.maven.apache.org/maven2/dev/androidbroadcast/featured/featured-core/2.0.0-alpha01/featured-core-2.0.0-alpha01.pom). Результаты проверки опубликованных артефактов приведены в [журнале публикации](06-progress.md#публикация-в-maven-central-по-отдельному-запросу).

[Инструкция интегратору](07-integration.md) · [API и точные координаты](08-api.md) · [Sample](../../../sample/README.md) · [Журнал](06-progress.md)

Для повторения команд alpha01 возьмите скрипты, wrapper и фикстуры из [среза `0d192c3`](07-integration.md), не из ветки кандидата alpha02.

## Среда и область результата

| Среда | Что выполнено |
|---|---|
| macOS arm64, JBR 17.0.9 | Gradle Wrapper 9.4.1, AGP 9.2.1, Kotlin 2.4.21, SKIE 0.10.17. У runtime languageVersion 2.3 и зависимость на stdlib 2.3.0 |
| Android | Библиотеки и автономное приложение minSdk 23. Sample minSdk 24. Основной compileSdk 37, Quick Start compileSdk 36, многомодульный клиент compileSdk 37, targetSdk 36 |
| Минимальный Android consumer | AGP 9.0.0, Kotlin 2.3.0, Gradle 9.1.0, JDK 17. Собраны debug и release, выполнен testDebugUnitTest, debug запущен на Pixel 9. Предупреждение старых SDK tools о версии XML осталось. После выравнивания metadata предупреждений D8 о Kotlin нет |
| JVM | Основной клиент с Kotlin 2.4.21, отдельный с 2.4.20 на Gradle 9.4.1 и с 2.3.0 на 9.0.0. У двух последних проверено отключение IR |
| Desktop | Compose Multiplatform 1.12.2, тест реального общего экрана под Compose JUnit на JVM. Установщик Desktop не собирался |
| Apple | Xcode 27.2, iPhone 17 в симуляторе iOS 27.2 через Simlock. Таргет iosArm64 скомпилирован, фреймворки собраны. Физический iPhone не использовался |
| Android Studio | Rabbit 2, 2026.2.2 Patch 1, сборка AI-262.10968.63.2622.16840690. Отдельный проект без специализированного IDE-плагина |

Результат относится к перечисленным комбинациям. Для API 23 проверены сборка, манифест и [Robolectric 4.16.1](../../../integration/maven-local/app/src/testQaDebug/kotlin/qa/app/MinSdkTest.kt). В среде Android 6.0.1 на JVM проверены 40 / 2 / 1, запись 6, повторное открытие, сброс и старый снимок. Эмулятор и физическое устройство API 23 не использовались. Правила уникальности проверены в приложениях Android и JVM. Для самостоятельного графа KLIB в Xcode сквозной проверки ключей нет. В многопроцессных приложениях встроенное QA-хранилище рассчитано на один процесс-писатель.

## Сборка и артефакты

Основная команда приёмки — `python3 scripts/check-consumer.py --offline --compatibility` после двух публикаций из [инструкции](07-integration.md). В `scripts/check-consumer.py` каждый вызов wrapper сохраняется в `logs/<имя>.log`. Ниже имена логов относятся к свежим каталогам, которые печатает скрипт.

| ID | Статус | Проверка и результат |
|---|---|---|
| G01 | Пройдено | `quick-start`, `matrix` и [ContractTest](../../../integration/maven-local/app/src/test/kotlin/qa/app/ContractTest.kt). Основной build и применяемый `library/featured.gradle.kts` с типизированным extension, пять типов, публичная библиотека, internal в app, пакет группы, `readLabel` и `readHeading` |
| G02 | Пройдено | `matrix`, `clean-repeat`. Лимиты qaDebug 40, prodDebug 30, qaRelease 22, prodRelease 21, qaStaging 80, prodStaging 20. Библиотека даёт 2 в debug и 3 в остальных вариантах, включая matchingFallbacks. На Pixel 9 UI показал 40/2, 30/2, 80/3 и 20/3 при четырёх отдельных запусках |
| G03 | Пройдено в объёме критерия | `shared` с одним общим API. Android 1 проверен на экране, JVM 2 в `:client:run`, iosArm64 3 в сгенерированном и скомпилированном actual, iosSimulatorArm64 4 в запущенном `SharedTest.simulatorValue` |
| G04 | Пройдено | `app-duplicate`, `library-duplicate`, `binary-duplicate`, `identical-duplicate` и `jvm-duplicate`. Ошибка содержит ключ и обоих владельцев. Старый APK удалён до каждой отрицательной сборки, новый отсутствует. JVM jar также блокируется |
| G05 | Пройдено | `lib.entry` встречается один раз при прямом и транзитивном пути к library. `app.limit` и `lib.count` читают `size`. В `remove-last` пропал `bridge.badge`, в `restore` вернулся. Все исправленные конфликты собраны. Циклов preBuild нет |
| G06 | Пройдено | `first`, `warm` и `body`. В двух последних Reusing configuration cache и `:app:verifyFeaturedKeysQaDebug UP-TO-DATE` после замены 41 на 42 в теле функции. После удаления keys.txt в `cache` задача FROM-CACHE. Изменение декларации и удаление последней записи отразились в отчёте. TestKit отдельно проверил изоляцию проектов |
| G07 | Пройдено | `bad-variant`, `bad-target`, `force-default`, `force-resolver`, `no-remote`, `bad-resolver` дали требуемые диагностики. [DeclarationTest](../../../featured-gradle-plugin/src/test/kotlin/dev/androidbroadcast/featured/gradle/DeclarationTest.kt) также проверяет коллизии и некорректные типы |
| G08 | Пройдено | `bash scripts/verify-ir.sh`, `on.javap` и `off.javap`, `disabled`, `unsupported`, `agp-9`, `gradle-9`. Получатель вызывается один раз. Включённый IR убирает вызовы фиксированных getter из AAR и library для обоих Boolean, Int, Long, Double и String. Обычный default, DefaultOnly и тестовая подмена сохраняют поведение. При неподдерживаемой версии есть предупреждение и успешное выполнение |
| G09 | Пройдено | `production-negative` завершился ожидаемой ошибкой импорта. QA-код и [тест](../../../integration/maven-local/app/src/testQaDebug/kotlin/qa/app/OverridesTest.kt) прошли. Проверены compile/runtime classpath всех шести вариантов и DEX шести APK без расчёта на R8. Overrides и файл только в qaDebug. Testing отсутствует во всех APK |
| G10 | Пройдено для навигации и поиска | В Android Studio после чистой синхронизации файлов ещё нет. После сборки и открытия MainActivity IDE нашла `AppFlags.kt` из приложения, `LibraryFlags.kt` из библиотеки и вызовы `getCount` в MainActivity и ContractTest. Список предложений в интерактивном всплывающем окне отдельно не измерялся |

Внешний проект имеет свои settings, wrapper и модули. В [buildSrc](../../../integration/maven-local/buildSrc/build.gradle.kts) подключены оба marker POM из Maven Local. `project(...)` относится только к модулям самого клиента. Скрипт запрещает `includeBuild` и ссылки на путь исходного репозитория в Kotlin-скриптах. Для проверки транзитивной зависимости через AAR сначала публикуется отдельный тестовый `local.featured.qa:binary:1.0`.

[Проверка публикаций](../../../scripts/check-publications.py) проверила 27 координат версии `2.0.0-alpha01`. Четыре KMP-библиотеки дают по пять публикаций вместе с корневой. Ещё семь — Firebase, JUnit 4, BOM, Gradle Plugin, IR и два маркера. В BOM ровно шесть пользовательских библиотек. Для интеграции не требуется подключать прежние провайдеры или `legacy-core`.

## Runtime

Основные проверки используют [RuntimeTest](../../../core/src/commonTest/kotlin/dev/androidbroadcast/featured/RuntimeTest.kt), [OverridesTest](../../../featured-overrides/src/commonTest/kotlin/dev/androidbroadcast/featured/overrides/OverridesTest.kt), [SessionTest](../../../featured-testing/src/commonTest/kotlin/dev/androidbroadcast/featured/testing/SessionTest.kt) и [ResolverMatrixTest](../../../integration/maven-local/app/src/test/kotlin/qa/app/ResolverMatrixTest.kt). Общие тесты выполнены на JVM и в симуляторе iOS. Матрица генерируемого API выполнена через опубликованные артефакты на Android unit для шести вариантов.

| ID | Статус | Проверка и результат |
|---|---|---|
| R01 | Пройдено | `resolverMatrix`, `decodeBoundsAndProvenance`, `ResolverMatrixTest`, `ContractTest`. Оба дефолта, пять политик, missing, invalid, false и true. Сверены getter, оператор, inspect, групповой и полный снимки. Для чисел и строк проверены границы, 0, пустая строка, нечисло и бесконечность |
| R02 | Пройдено | `parallelRefreshWithoutQueue` пропустил все три вызова до снятия барьера. В `activationDuringFirstReadIsObservedAndCloseDetaches` сто чтений и снимков не запустили обновление. В `CheckoutUiTest` первое открытие и пересоздание экрана не добавили запросов |
| R03 | Пройдено | `lifecycleAndFailures`, `fetchDoesNotHealAnUnavailableActiveSource`, `a01ToA05AndA09` и тесты Firebase. Два fetch заменяют staged-ответ. Событие с ключами не меняет активные значения. Проверены NoChanges, Failure, восстановление, отмена и исключение для недоступной команды |
| R04 | Пройдено | При смене слоя во время захвата данные читались дважды. При обновлении в первом чтении подписчик получил 41 и 42, после close подписчиков 0. Во время приостановленной записи 6 и следующей записи 7 активация 71 дала снимок 71, после записи осталось 7 |
| R05 | Пройдено | `accountsShareWritesButRecoverTheirOwnActiveData`. Разные источники 42 и 50, общая подмена 6, после сброса вторым пользователем 71 и 70. После закрытия первого второй продолжает получать изменения. Ранее созданный снимок хранит 6 |
| R06 | Пройдено | `failedPersistenceAndConcurrentChanges`, файловые тесты JVM и iOS и A07. Ошибка загрузки прерывает создание. Отказ set и remove не меняет последнее успешное значение. После открытия нового файла с прежним путём сохранённые значения доступны до первой команды обновления |
| R07 | Пройдено | `coherentPublicationAndClose`, `fetchDoesNotHealAnUnavailableActiveSource`, `OfflineFirebaseSdkTest`. Отложенное чтение после закрытия даёт прежние 40 и DEFAULT или исходную диагностику. Снимок A сохраняет 42 после B. Источник без стабильной версии отклоняет снимок |
| R08 | Пройдено | `CollectAsStateTest` использует Recomposer. Первый кадр для параметра, группы и группы с initial дал (42, null, −1), затем (42, 42, 42). После смены сессии сразу (6, null, −1), затем (6, 6, 6). Другой параметр дал 7 и 9. Дополнительно выполнены Android UI и Desktop UI |
| R09 | Пройдены A/B и локальный SDK | Подробности ниже. Удалённый сервис не проверялся |
| R10 | Пройдено | Просмотр генератора, runtime и адаптеров, `check-publications.py` для POM и собственных классов в JAR и AAR. Нет поиска по имени в runtime, чтения runtime-аннотаций или прямой зависимости на kotlin-reflect. ASM обрабатывает бинарные аннотации в Gradle |
| R11 | Пройдено | Результаты всех 20 сценариев приведены в следующих таблицах |

### Что проверялось в Firebase

1. [Тест с подставным SDK](../../../providers/firebase/src/test/kotlin/dev/androidbroadcast/featured/firebase/FirebaseConfigValueProviderTest.kt) читает [локальные шаблоны](fixtures/). Проверены вызовы SDK, active и staged, регистрация и снятие слушателя, исходные ключи и ошибки.
2. [Инструментальный тест](../../../providers/firebase/src/androidTest/kotlin/dev/androidbroadcast/featured/firebase/OfflineFirebaseSdkTest.kt) запускает настоящий Firebase Remote Config. Тестовые A и B записываются во внутренний fetched-кеш SDK только в тестовом APK. Проверены инициализация, происхождение значений, реальный `activate()`, чтение активных данных, отсутствие изменения при повторной активации и `reloadActive()` после внешней активации. У теста отсутствует разрешение INTERNET.
3. Для `size` получено 40 → 42 → 42 → 40. После B старый снимок возвращает 42. С `RemoteRequired` значение `checkout_enabled` сменилось с true на false. В B проверены пустой заголовок и нулевой timeout.
4. Доступного тестового проекта с учётными данными нет. Сетевой fetch и доставка real-time события с сервера не запускались. Не выполнялись изменения настроек, загрузка шаблонов или обращение к проекту владельца. Для последующей проверки используйте [инструкцию адаптера](../../../providers/firebase/README.md) с уже настроенным тестовым приложением.

## Тестовый контракт

Для U и A использованы `SessionTest`, `OverridesTest`, автономные `ContractTest` и [ClientTest](../../../integration/maven-local/client/src/test/kotlin/qa/client/ClientTest.kt). Для J использованы [FeaturedRuleTest](../../../featured-testing-junit4/src/test/kotlin/dev/androidbroadcast/featured/testing/junit4/FeaturedRuleTest.kt) на JVM и [CheckoutUiTest](../../../sample/android-app/src/androidTest/kotlin/dev/androidbroadcast/featured/sample/CheckoutUiTest.kt) с реальной Activity и Compose.

| ID | Статус | Проверка и результат |
|---|---|---|
| U01 | Пройдено | `u01ToU04` сохранил оба Boolean, 0, пустую строку, Long.MAX_VALUE и 0.5. Внешняя сборка `wrong-type` отклонила несовместимый тип |
| U02 | Пройдено | В qaDebug без подмен получено 40. RemoteRequired при base=true и без кандидата дал false |
| U03 | Пройдено | `forcedValueCannotBeSeeded` и `:client:run` в `matrix` и `disabled`. Даже запись совпадающего значения отклонена. Фиксированный getter в обоих режимах дал true |
| U04 | Пройдено | Два живых объекта из `testConfigValues` одновременно возвращают разные значения одного параметра |

| ID | Статус | Проверка и результат |
|---|---|---|
| A01 | Пройдено | Первый кадр показал true и 20 до fetch и refresh. После единственного явного refresh пересоздание Activity сохранило 42, счётчик остался 1 |
| A02 | Пройдено | После fetch B источник заменён на C. Активным осталось 20, activate дал 42, следующий успешный refresh дал 70 |
| A03 | Пройдено | Поток группы перешёл с (false, 20) на (true, 42) за одно событие. Прежний снимок сохранил 20 |
| A04 | Пройдено | `broken` → 40, `0` → 0, удаление → 40 |
| A05 | Пройдено | `failNextRefresh` вернул Failure с исходной причиной при 42. Следующий вызов дал 70, число команд совпало с числом явных вызовов |
| A06 | Пройдено | `ConfigValues.override` сохранил 6. Публикация 71 осталась скрыта до `resetOverride`. Повторено в Android sample с аккаунтом Sam |
| A07 | Пройдено | Android 36. Процесс 6064, Alex 30 → 6, Sam 6. После force-stop процесс 6168 сразу показал 6. После обновления и сброса Sam 71 REMOTE, Alex 30 DEFAULT. Следующий процесс 6262 показал Alex 30 DEFAULT |
| A08 | Пройдено | Второй параметр с тем же `size` продолжил возвращать 50, когда первый получил подмену 6 |
| A09 | Пройдено | Повтор данных и изменение только `unrelated` не дали события группы. При смене источника без смены значения подписчик не получил повтора |
| A10 | Пройдено | Внедрённый `OverrideStorage` отклонил запись и сброс. Оба вызова сообщили ошибку. В памяти и хранилище осталось 7 |

| ID | Статус | Проверка и результат |
|---|---|---|
| J01 | Пройдено | Правило с order 0 поставило сессию до правила Activity с order 1. В первом SideEffect зафиксированы true и 20 |
| J02 | Пройдено | Экран переключился с 20 на 6, после сброса вернулись 20 и исходный checkout |
| J03 | Пройдено | После исключения восстановлена прежняя привязка. Поток старой сессии завершился. Следующий тест стартовал с 40. Повторная установка в тот же граф отклонена, другой граф доступен |
| J04 | Пройдено | Начальное значение для фиксированного параметра остановило подготовку до запуска вложенного правила. Граф свободен для следующего теста |
| J05 | Пройдено | После подготовки ответа оставалось 20. Нажатие Refresh дало 42 и новый checkout, один вызов |
| J06 | Пройдено | В файле сохранено 7. В установленной сессии читалось 9. После неё восстановлен прежний экземпляр, на диске осталось 7 |

### Устройства

| Эмулятор | Размер страницы | CheckoutUiTest и OfflineFirebaseSdkTest | Приложение из Maven Local |
|---|---:|---|---|
| Small Phone, Android 10, API 29 | 4096 | Оба прошли | qaDebug 40 / 2 · Pay |
| Pixel 9, Android 16, API 36 | 4096 | Оба прошли | Четыре варианта из G02 и Quick Start на AGP 9.0.0 |
| Pixel 9, Android 17, API 37.2 | 16384 | Оба прошли | prodStaging 20 / 3 · Pay из распакованного архива |

На API 37 первый запуск теста экрана завершился `NoSuchMethodException` при вызове `InputManager.getInstance()` в Espresso 3.5.0. Явное подключение Espresso 3.7.0 из каталога версий в `androidTestImplementation` исправило тест. После изменения оба инструментальных теста повторены на всех трёх эмуляторах. Исправление не затрагивает classpath приложения.

## Проверки репозитория

Итоговый прогон занял 2 мин 12 с, 750 задач Gradle, 485 выполнены, 62 получены из кеша, 203 актуальны. В XML JVM и Android unit с учётом included builds и отдельного теста Swift-оптимизаций — **492 теста без ошибок и пропусков**. В это число входят 180 тестов сохранённого legacy-core. Также проверены Android lint, Spotless, 11 файлов Android API, R8, debug, release sample и оба тестовых APK. Проверки CI запускались локально. `actionlint .github/workflows/ci.yml` прошёл. GitHub Actions удалённо не запускались.

В отдельном клиенте после чистой сборки с `--rerun-tasks` в XML есть 14 тестов Android и один клиентский JVM-тест. Ещё по одному тесту в двух сборках Quick Start. Повторный запуск в распакованном Maven Local выполнил 468 задач из 471. Отрицательные тесты в скрипте требуют ожидаемой ошибки, её текста и, где применимо, отсутствия результата упаковки.

| Модуль | Покрытые строки | Покрытие | Сохранённый порог |
|---|---:|---:|---:|
| core | 158 / 166 | 95,18% | 90% |
| legacy-core | 293 / 297 | 98,65% | 90% |
| providers:datastore | 52 / 55 | 94,55% | 70% |
| providers:sharedpreferences | 83 / 84 | 98,81% | 80% |
| providers:firebase | 30 / 30 | 100% | 95% |
| providers:appmetrica | 77 / 79 | 97,47% | 70% |
| featured-compose | 8 / 9 | 88,89% | 65% |
| featured-testing | 67 / 69 | 97,10% | 80% |
| featured-overrides | 58 / 58 | 100% | 80% |

Отчёты Kover — `<модуль>/build/reports/kover/report.xml`. Данные относятся к строкам, учитываемым действующими фильтрами модулей. Для Firebase, например, 100% покрытия не доказывают работу с живым сервисом.

### Повторить основные проверки

В корне репозитория с JDK 17 выполните следующие команды. В одном вызове Gradle можно объединять задачи нескольких строк.

```sh
export JAVA_HOME=$(/usr/libexec/java_home -v 17)
./gradlew test jvmTest :featured-gradle-plugin:test :featured-shrinker-tests:test \
  :android-api-compat:test checkAndroidApi spotlessCheck assembleDebug lint \
  :sample:android-app:assembleRelease :sample:android-app:assembleDebugAndroidTest \
  :providers:firebase:assembleDebugAndroidTest --continue --max-workers=3
./gradlew :core:koverVerify :core:koverXmlReport :legacy-core:koverVerify :legacy-core:koverXmlReport \
  :providers:datastore:koverVerify :providers:datastore:koverXmlReport \
  :providers:sharedpreferences:koverVerify :providers:sharedpreferences:koverXmlReport \
  :providers:firebase:koverVerify :providers:firebase:koverXmlReport \
  :providers:appmetrica:koverVerify :providers:appmetrica:koverXmlReport \
  :featured-compose:koverVerify :featured-compose:koverXmlReport \
  :featured-testing:koverVerify :featured-testing:koverXmlReport \
  :featured-overrides:koverVerify :featured-overrides:koverXmlReport --max-workers=3
bash scripts/verify-ir.sh
./gradlew publishToMavenLocal --max-workers=4
./gradlew :featured-gradle-plugin:publishToMavenLocal
python3 scripts/check-publications.py
python3 scripts/check-consumer.py --compatibility --offline
```

Для первого запуска без кеша зависимостей уберите `--offline`. Для проверки только поставляемых модулей можно использовать пустой каталог Maven и перечислить все задачи явно. Этот вариант также проверен.

```sh
repo=$(mktemp -d)
./gradlew -Dmaven.repo.local="$repo" --max-workers=2 \
  :core:publishToMavenLocal :featured-bom:publishToMavenLocal \
  :featured-gradle-plugin:publishToMavenLocal :featured-compiler-plugin:publishToMavenLocal \
  :featured-overrides:publishToMavenLocal :featured-compose:publishToMavenLocal \
  :featured-testing:publishToMavenLocal :featured-testing-junit4:publishToMavenLocal \
  :providers:firebase:publishToMavenLocal
python3 scripts/check-publications.py --repo "$repo"
python3 scripts/check-consumer.py --compatibility --repo "$repo"
```

### Android и IDE

В среде Simlock используйте переменные из выделенной аренды Android. Команды установки и запуска выполняются в корне Featured. После запуска убедитесь в `OK (1 test)` для каждого APK. Дополнительно выполните шаги проверки перезапуска из [описания демо](../../../sample/README.md).

```sh
simlock adb -s "$ANDROID_SERIAL" shell getprop ro.build.version.sdk
simlock adb -s "$ANDROID_SERIAL" shell getconf PAGE_SIZE
simlock adb -s "$ANDROID_SERIAL" install -r sample/android-app/build/outputs/apk/debug/android-app-debug.apk
simlock adb -s "$ANDROID_SERIAL" install -r sample/android-app/build/outputs/apk/androidTest/debug/android-app-debug-androidTest.apk
simlock adb -s "$ANDROID_SERIAL" shell am instrument -w dev.androidbroadcast.featured.sample.test/androidx.test.runner.AndroidJUnitRunner
simlock adb -s "$ANDROID_SERIAL" install -r providers/firebase/build/outputs/apk/androidTest/debug/firebase-debug-androidTest.apk
simlock adb -s "$ANDROID_SERIAL" shell am instrument -w dev.androidbroadcast.featured.firebase.test/androidx.test.runner.AndroidJUnitRunner
```

Проверка IDE выполнялась в новой копии автономного `maven-local`. Сначала опубликуйте тестовую AAR. Откройте проект в Android Studio и дождитесь завершения синхронизации. После первой сборки выберите соответствующий вариант приложения. В терминале из корня этой копии доступны команды Android CLI.

```sh
android studio check
./gradlew :app:assembleProdDebug :client:classes
./gradlew :app:assembleQaDebug :shared:compileKotlinJvm
main=app/src/main/kotlin/qa/app/MainActivity.kt
android studio open-file --project="$PWD" "$PWD/$main"
android studio analyze-file --project="$PWD" "$main"
android studio find-declaration --project="$PWD" --context-file="$main" --short AppFlags
android studio find-declaration --project="$PWD" --context-file="$main" --short getCount
android studio find-usages --project="$PWD" --context-file="$main" --short AppFlags
android studio find-usages --project="$PWD" --context-file="$main" --short getCount
```

Для выбранного в IDE prodDebug получены `app/build/generated/featured/prodDebug/qa/app/AppFlags.kt:4` и `library/build/generated/featured/debug/qa/library/LibraryFlags.kt:23`. Поиск использований показал обращения приложения и тестов. До генерации при чистой синхронизации эти файлы отсутствовали.

### Apple и Desktop

В симуляторе выполнены 8 тестов core, 38 NSUserDefaults, 3 testing, 3 overrides, один Compose, один sample. Дополнительно выполнен тест `SharedTest` из отдельного проекта через Maven Local. SwiftLint завершился без нарушений, Xcode выполнил 5 тестов Combine и собрал Release для симулятора. Проверены сборки фреймворков для устройства и симулятора. Сборка выводила предупреждения Kotlin/Native о символах отладки и недоступности необязательной аналитики SKIE.

```sh
./gradlew :core:linkDebugTestIosSimulatorArm64 :providers:nsuserdefaults:linkDebugTestIosSimulatorArm64 \
  :featured-testing:linkDebugTestIosSimulatorArm64 :featured-overrides:linkDebugTestIosSimulatorArm64 \
  :featured-compose:linkDebugTestIosSimulatorArm64 :sample:shared:linkDebugTestIosSimulatorArm64 \
  :core:linkDebugFrameworkIosSimulatorArm64 :core:linkDebugFrameworkIosArm64 \
  :providers:datastore:linkDebugFrameworkIosSimulatorArm64 :providers:datastore:linkDebugFrameworkIosArm64 \
  :sample:shared:linkDebugFrameworkIosSimulatorArm64 :sample:shared:compileKotlinIosArm64 \
  :featured-swift-dce-tests:test -PrequireSwiftDce=true --continue --max-workers=2
swiftlint lint --strict --config .swiftlint.yml
for dir in core providers/nsuserdefaults featured-testing featured-overrides featured-compose sample/shared
do
  simlock simctl spawn "$IOS_SIMULATOR_UDID" "$PWD/$dir/build/bin/iosSimulatorArm64/debugTest/test.kexe" || exit 1
done
bash .github/scripts/test-sample-ios.sh
./gradlew :sample:desktop:jvmTest
```

Для этих команд в Xcode 27 с изолированным набором симуляторов заданы `IOS_SIMULATOR_UDID` и `SIMLOCK_IOS_DEVICE_SET` из окружения Simlock. Для обычного набора доступных симуляторов используйте задачи `iosSimulatorArm64Test` из [AGENTS.md](../../../AGENTS.md). В автономном `maven-local` с тем же каталогом Maven запустите отдельно

```sh
./gradlew :shared:linkDebugTestIosSimulatorArm64 -Dmaven.repo.local="$repo"
simlock simctl spawn "$IOS_SIMULATOR_UDID" "$PWD/shared/build/bin/iosSimulatorArm64/debugTest/test.kexe"
```

В Desktop-тесте выполнены нажатия Freeze, Fetch и Activate, смена аккаунта и Refresh. Старый снимок остался на 40, активное значение перешло в 42, второй аккаунт показал 70 и затем 71. После возврата первый показал 42. Проверена очистка снимка при смене аккаунта.

## Передача и ограничения

| Материал | Для чего нужен |
|---|---|
| `featured-maven-local-2.0.0-alpha01.zip` | 27 координат из пустого локального репозитория. Архив не содержит тестовый `local.featured.qa:binary`, сторонние библиотеки или старое ядро |
| `featured-consumers-2.0.0-alpha01.zip` | Три проекта с wrapper, собственными settings и инструкцией. Нет путей к исходной сборке. `binary` публикуется самим многомодульным клиентом |
| `checkout-lab-2.0.0-alpha01-debug.apk` | Отладочная сборка Android с локальным провайдером и постоянными подменами. Перед установкой учтите возможные данные предыдущей установки sample |
| `Featured-2.0.0-alpha01.bundle` | Локальная Git-ветка со всеми родительскими коммитами. Проверка — `git clone -b 2.0 Featured-2.0.0-alpha01.bundle Featured-alpha01` |
| `Featured-2.0.0-alpha01.patch` | Бинарный diff к `1f3b74f`. Перед применением на этой базе используйте `git apply --check Featured-2.0.0-alpha01.patch` |
| `verification-2.0.0-alpha01.zip` | Сводки локальных тестов, результаты устройств, выдержки из сборок, сравнения байткода. Полные логи можно заново получить скриптом |
| `SHA256SUMS` | Проверка комплектности и целостности локальных файлов |

Опорные коммиты реализации — `0307ece` (runtime), `9ec375d` (DSL), `6a31aab` (Firebase), `0869797` (подмены), `02b2c5c` и `4be10a9` (тестовый API), `d1fe3c1` (Compose), `d9163d6` (IR), `472e971` и `4f8d7a6` (демо), `91ca85a` (автономная сборка), `f90b376` (публикации), `a7f38af` и `4b2a7f6` (Android 17 и Robolectric 23). Исправления и полный список доступны через `git log --oneline 1f3b74f..HEAD`.

Для интеграционной проверки в настоящем приложении начните с одной группы и тестового варианта. [Инструкция](07-integration.md) показывает, как изолировать локальную публикацию, использовать BOM и проверить разрешённые classpath. Сохраните один координатор хранилища на установку, один адаптер на экземпляр SDK и передавайте их явно в граф зависимостей.

Старая линейка провайдеров, отладочный инспектор и фабрики платформ оставлены на отдельном `legacy-core`. Смешивать два ядра в одном приложении нельзя из-за пересечения пакетов. Интеграция в конкретное приложение владельца, проверка его удалённого сервиса и выпуск релиза остаются за пределами этой локальной приёмки.
