# Журнал реализации · 2.0.0-alpha01

Локальная интеграционная сборка проверена 22 декабря 2026 года. Ветка `2.0` от `develop`, базовый коммит `1f3b74f`. Описание проверок и границ результата приведено в [итоговом отчёте](09-acceptance.md). Файлы `evidence/*.csv` в этом каталоге относятся к исследованию до начала реализации.

| Этап | Статус | Коммиты | Проверка и результат |
|---|---|---|---|
| Исходная сборка и перечень расхождений | Пройдено | 0f95a39, b04d700, 0587b49 | До замены API прошли 180 тестов ядра и тесты отдельной сборки плагина. Прежняя реализация сохранена в legacy-core |
| DSL, генерация, варианты, уникальность ключей | Пройдено | 9ec375d, 21f18d6, 7d7f087, ec1c474 | Шесть вариантов Android, AAR, KMP, JVM, диагностика до упаковки, кеши, навигация IDE |
| Runtime, resolver, провайдеры, Firebase | Пройдено локально | 0307ece, 6a31aab, 7241207, 44d4aa1, 48cc197 | Общий набор JVM и iOS, матрица клиента и два шаблона через Android SDK. Живой сервер не запускался |
| Снимки, наблюдение и несколько пользователей | Пройдено | 0307ece, 7241207, 4f8d7a6 | Барьеры публикации, закрытие, старые снимки, два аккаунта. Проверено в runtime и на экране |
| Отдельные подмены и хранилище | Пройдено | 0869797, 0290142, 7f9fa6b | Запись и повторное открытие на JVM, Android и iOS. Ошибка записи и сброса. Два перезапуска Android |
| Compose, testing, JUnit 4 | Пройдено | 02b2c5c, 4be10a9, d1fe3c1, 472e971, 76aad22, a7f38af | Первый кадр, смена сессии, UI Android 29, 36, 37.2 и Desktop, тесты Combine |
| IR включён, выключен и несовместимая версия | Пройдено | d9163d6, 64f2958, 81c952d | javap для sample и AAR, побочный эффект получателя, Kotlin 2.4.21, 2.4.20 и 2.3.0 |
| Maven Local, consumer, sample и документация | Пройдено | 91ca85a, da4af63, 8d5239d, 8f0e620, 30b5ae5, f90b376, 4b2a7f6 | 27 координат, оба marker POM, отдельные проекты, повторная компиляция и запуск из ZIP, Robolectric API 23 |

## Возобновление сессии

Этапы задания завершены. Для повторной локальной проверки сверить `git status` и `git log develop..HEAD`. Команды для стандартного и отдельного Maven Local есть в [07-integration.md](07-integration.md). Доступ к production-проекту пользователя и публикация релиза в эту работу не входят.

## Журнал проверок

По каждому ID ниже указан тест и наблюдаемый результат. [Отчёт](09-acceptance.md) содержит версии, команды и условия воспроизведения. Названия отдельных проверок сборки соответствуют логам `scripts/check-consumer.py`.

| ID | Команда или ручная проверка | Среда | Статус | Результат |
|---|---|---|---|---|
| G01 | quick-start, matrix | Android | Пройдено | Два вида DSL и пять типов |
| G02 | ContractTest, запуск Activity | Android | Пройдено | Шесть вариантов, staging берёт release библиотеки |
| G03 | client:run, SharedTest, Activity, compileKotlinIosArm64 | KMP | Пройдено | Android 1, JVM 2, iosArm64 3 в скомпилированном коде, симулятор 4 |
| G04 | app-, library-, binary-, identical- и jvm-duplicate | Android, JVM | Пройдено | Конфликт до упаковки с именами обоих владельцев |
| G05 | remove-last, restore, восстановление после конфликтов | Android | Пройдено | У одного производителя одна запись. Нет устаревших ключей |
| G06 | warm, body, cache | Gradle 9.4.1 | Пройдено | Configuration Cache повторно использован, UP-TO-DATE и FROM-CACHE |
| G07 | DeclarationTest, шесть отрицательных сборок DSL | Gradle | Пройдено | Ошибочные правила отклонены |
| G08 | verify-ir.sh, javap, disabled, unsupported | Kotlin 2.4.21, 2.4.20, 2.3.0 | Пройдено | Константа только для forceFor. Получатель вычисляется один раз |
| G09 | production-negative, classpath, DEX | Android | Пройдено | Overrides только в qaDebug. Testing отсутствует во всех APK |
| G10 | find-declaration, find-usages | Android Studio 2026.2.2 Patch 1 | Пройдено | Доступно после сборки. Всплывающий список подсказок отдельно не проверялся |
| R01 | resolverMatrix, ResolverMatrixTest, decodeBoundsAndProvenance | JVM, Android unit, iOS | Пройдено | Все политики совпали с таблицей |
| R02 | parallelRefreshWithoutQueue, CheckoutUiTest | JVM, iOS, Android | Пройдено | Нет неявных команд, три параллельных обращения |
| R03 | lifecycleAndFailures, SessionTest, FirebaseConfigValueProviderTest | JVM, iOS, Android unit | Пройдено | Активация, восстановление, отмена и неподдержанные команды |
| R04 | layerChangesDuringCaptureAreRetried, activationDuringFirstReadIsObservedAndCloseDetaches | JVM, iOS | Пройдено | Повторный захват и 41 → 42 без потери |
| R05 | accountsShareWritesButRecoverTheirOwnActiveData | JVM, iOS | Пройдено | Подмена общая, после сброса 71 и 70 |
| R06 | failedPersistenceAndConcurrentChanges, файловые тесты, A07 | JVM, iOS, Android | Пройдено | Ошибка не меняет состояние, запись сохраняется до перезапуска и после |
| R07 | coherentPublicationAndClose | JVM, iOS | Пройдено | 40 и DEFAULT у старого снимка |
| R08 | CollectAsStateTest, CheckoutDesktopTest, CheckoutUiTest | JVM, iOS, Android | Пройдено | Первые кадры с null и initial, смена сессии |
| R09 | FirebaseConfigValueProviderTest, OfflineFirebaseSdkTest | Android unit и эмуляторы | Пройдено локально | A/B и настоящий SDK без сети. Сервис не запускался |
| R10 | check-publications.py и просмотр исходников | AAR, JAR, KMP | Пройдено | Нет runtime-рефлексии для флагов |
| R11 | 20 сценариев ниже | Несколько платформ | Пройдено | U01–04, A01–10, J01–06 |
| U01 | u01ToU04, wrong-type | JVM, iOS | Пройдено | Пять типов, неверная установка не компилируется |
| U02 | u01ToU04, ContractTest | JVM, iOS, Android unit | Пройдено | 40 и false для RemoteRequired без кандидата |
| U03 | ClientTest с IR и без | JVM | Пройдено | Подмена фиксации отклонена, чтение стабильно |
| U04 | u01ToU04 | JVM, iOS | Пройдено | Два независимых значения |
| A01 | CheckoutUiTest | Android | Пройдено | Первое чтение и пересоздание без запроса |
| A02 | a01ToA05AndA09 | JVM, iOS | Пройдено | Подготовлено 42, следующий refresh дал 70 |
| A03 | a01ToA05AndA09 | JVM, iOS | Пройдено | Одна пара true и 42 |
| A04 | a01ToA05AndA09 | JVM, iOS | Пройдено | 40 → 0 → 40 |
| A05 | a01ToA05AndA09 | JVM, iOS | Пройдено | 42 сохранено до восстановления с 70 |
| A06 | OverridesTest и сброс в sample | JVM, iOS, Android | Пройдено | 6 до сброса, затем 71 |
| A07 | Смена аккаунта, два force-stop | Pixel 9 API 36 | Пройдено | После записи 6, после сброса 30 с первого чтения |
| A08 | accountsShareWritesButRecoverTheirOwnActiveData | JVM, iOS | Пройдено | Второй ключ не затронут |
| A09 | a01ToA05AndA09 | JVM, iOS | Пройдено | Повторы и нерелевантные изменения подавлены |
| A10 | failedPersistenceAndConcurrentChanges | JVM, iOS | Пройдено | Ошибки записи и сброса сохранили 7 |
| J01 | j01J02J05, CheckoutUiTest | JVM, Android | Пройдено | Сессия установлена до Activity |
| J02 | j01J02J05, CheckoutUiTest | JVM, Android | Пройдено | Экран обновился при установке и сбросе |
| J03 | j03J04CleanupAndIsolation | JVM | Пройдено | Исключение, закрытие подписки, следующий тест |
| J04 | j03J04CleanupAndIsolation | JVM | Пройдено | Запуск остановлен до вложенного правила |
| J05 | j01J02J05, CheckoutUiTest | JVM, Android | Пройдено | Один Refresh с экрана дал 42 |
| J06 | j06NoDiskContamination | JVM | Пройдено | Диск сохранил 7 при тестовой подмене 9 |

## Решения по ходу работы

Фиксировать только значимые отклонения, обоснование и влияние на API. Внешняя публикация не разрешена.

- Чистый clone develop 1f3b74f, ветка 2.0. Импорт из ZIP один раз. macOS arm64, JBR 17.0.9, Gradle 9.4.1, AGP 9.2.1, Kotlin 2.4.20, compileSdk 37, minSdk 24, Xcode 27.2.
- Конфликты с alpha01: scope и алиасы, публичная запись в core, холодный кеш, глобальный registry, build type вместо variant, R8 и Swift по default. Сохраняем старые провайдеры, платформенные фабрики и инспектор на изолированном legacy-core. В граф поставки alpha входят только новый core и его адаптеры. Проверки CI включают отдельную сборку плагина, Kover, Android API, Spotless, lint и Apple.
- Вертикальный срез: публичная CheckoutFlags в :sample:feature-checkout, чтение из :sample:shared и Kotlin/JVM-теста. Для KMP генерируется общий API и внутренняя реализация на каждый target.

- Kotlin 2.4.21 несовместим с SKIE 0.10.15 при конфигурации. SKIE 0.10.17 проверен на :legacy-core:jvmTest :featured-debug-ui:jvmTest. Первое покрытие core 89.80%, после теста повторного захвата прошёл порог 90%.

- :sample:shared:iosSimulatorArm64Test, :sample:feature-checkout:compileKotlinIosArm64, :featured-gradle-plugin:test и :featured-swift-dce-tests:test прошли. Проверена генерация для собственного target и сохранение динамического Swift-пути.
- R09: :providers:firebase:testDebugUnitTest :providers:firebase:koverVerify пройдены, две проверки с MockK и JSON A/B, удаление listener. Сервер не вызывался. Первый :core:publishToMavenLocal и :featured-gradle-plugin:publishToMavenLocal создали 8 POM включая оба маркера. Финальная публикация после IR обязательна.

- Один FeaturedOverrides на приватный файл передаётся через DI всем сессиям. Поддерживается один процесс. Внутренний API core требует opt-in. :android-api-compat:test и :featured-overrides:updateAndroidApi прошли.

- :featured-testing-junit4:test и :featured-testing-junit4:publishToMavenLocal пройдены. J01–06 проверены на JVM с вложенным Statement, восстановлением DI и реальным файлом. Activity ещё не проверена.

- R08: :featured-compose:jvmTest :featured-compose:iosSimulatorArm64Test :featured-compose:koverVerify пройдены. Recomposer и SideEffect фиксируют первый кадр при переключении сессии и параметра, initial и null для группы.

- Android API 36 Pixel 9 (Simlock), :sample:android-app:assembleDebug :sample:android-app:assembleRelease :sample:android-app:assembleDebugAndroidTest. CheckoutUiTest, OK (1 test), J01, J02, J05, A01. A07 вручную с force-stop: PID 4195, DEFAULT 30 → OVERRIDE 6, холодный PID 4621 OVERRIDE 6, сброс, холодный PID 5075 DEFAULT 30. Оба старта без команды refresh. Смена аккаунта отдельно на JVM/iOS.
- :sample:desktop:compileKotlinJvm и :sample:shared:linkDebugFrameworkIosSimulatorArm64 прошли. Прямой запуск Desktop и Xcode отдельно. Скриншот эмулятора просмотрен.

- :updateAndroidApi и все Kover-пороги прошли. SwiftLint и .github/scripts/test-sample-ios.sh через выделенный iPhone 17 iOS 27.2 в Xcode 27.2: 5 Combine-тестов и Release прошли после удаления устаревших Swift override/fetch.
- Независимая копия /private/tmp/FeaturedConsumer-alpha01 (собственные settings и wrapper, buildSrc только с Maven-зависимостями). :binary:publishToMavenLocal, :client:run, :client:test прошли. Первый :app:test выявил отсутствие подмен в qaDebugUnitTest из-за прямого extendsFrom двух classpath. Исправление через реализацию конкретного варианта. Остальные 5 тестовых вариантов прошли. G10 Android Studio Rabbit 2 2026.2.2 Patch 1: чистая синхронизация не создала файлы. Нужна проверка после генерации.

- :app:assemble :app:test :shared:compileKotlinIosArm64 :client:run :client:test --continue --max-workers=4 --refresh-dependencies в независимой сборке пройдены, все шесть вариантов и QA-тест подмен. В prodStaging javap показывает iconst_1 и iconst_0 из двух библиотек, Function0.invoke и isSafeEnabled сохранены. G10 после сборки и открытия MainActivity: Android Studio CLI нашла AppFlags, библиотечный getCount и usages из MainActivity.
- Изоляция Android-классов плагина проверена на чистом Kotlin/JVM без AGP, 2.4.20: предупреждение Featured IR disabled, Fallback OK. :featured-gradle-plugin:test, корневые test jvmTest checkAndroidApi :android-api-compat:test и assembleDebug lint прошли.

- python3 scripts/check-consumer.py --offline: PASS, новая сборка featured-independent-86tt6cq6, без includeBuild. Положительные и отрицательные проверки G01–02, G04–06, G08–09, проверка DEX всех APK, последний ключ, clean repeat. Kotlin/JVM 2.3.0 также отработал с отключением IR. SpotlessApply исправил форматирование, полную проверку повторить после финальных правок.

- Повторная проверка Apple через Simlock, iPhone 17 iOS 27.2. Задачи linkDebugTestIosSimulatorArm64 и линковка фреймворков прошли. На симуляторе core 6, NSUserDefaults 38, testing 3, overrides 2, Compose 1 и sample 1 тест прошли. G03 отдельно пройден в shared независимой сборки с targetNumber = 4 на симуляторе. iosArm64 только скомпилирован.

- R06 на iOS дополнен реальным циклом записи в приватный каталог симулятора, повторным открытием, заменой и очисткой файла. Все 3 теста featured-overrides на iOS прошли.

- R02–R04, R07. После сбоя инициализации успешный fetch оставляет активный статус ERROR до activate или refresh. Проверены обновление во время первого чтения (41 → 42), завершение конечного потока updates, снятие подписки при close. :core:jvmTest :core:koverVerify, JVM-тесты Compose, testing и overrides прошли. На iPhone 17 прошли 8 тестов core.

- G04, G05, G08. Проверка ключей подключена к jar/run JVM-приложения и preBuild Android. Повторный scripts/check-consumer.py --offline, PASS в featured-independent-w_s63blk. Совпадающие декларации bridge.badge, включая одинаковые имя и default, отклонены до APK. JVM-конфликт shared.target показал обоих владельцев. На Pixel 9 API 36 запущены APK этой сборки. Текст Compose в qaDebug — 40 / 2, prodDebug — 30 / 2, qaStaging — 80 / 3. Во всех трёх случаях группа показала Pay.

- R09. :providers:firebase:assembleDebugAndroidTest и OfflineFirebaseSdkTest на Pixel 9 API 36 прошли. A и B записаны только в fetched-кеш тестового APK через внутренний API SDK, activate и getAll настоящие. 40 → 42 → 42 → 40, пустая строка и ноль, снимок 42, повторный NoChanges и внешний reloadActive проверены. AAPT и сам тест подтвердили отсутствие INTERNET. Сетевой fetch и live real-time не запускались, подготовленного Firebase-проекта с доступом нет.

- G01, G08, R10. Добавлен отдельный android-quick-start без buildSrc. На API 36 обе связки AGP 9.2.1 / Gradle 9.4.1 / Kotlin 2.4.21 и 9.0.0 / 9.1.0 / 2.3.0 собрали debug, release и прошли testDebugUnitTest после явного minCompileSdk = 36 в AAR. На второй APK запущен, Limit 40 · checkout false. D8 сообщает о Kotlin metadata 2.4, проверка продолжена. Отдельно прошёл JVM 2.3.0 на Gradle 9.0.0. В коде библиотек и генерации динамического поиска нет. runBlocking только при установке Rule на тестовом потоке.

- Публикации runtime собраны компилятором Kotlin 2.4.21 с languageVersion и API stdlib 2.3. Плагины используют версию компилятора 2.4.21. В свежем Maven Local проверены POM, быстрый Android-проект с AGP 9.0.0 собран без предупреждений D8 о metadata, прошли тесты и запуск на Pixel 9. Осталось предупреждение SDK XML. checkAndroidApi пройден.

- A06–07 повторены со сменой пользователя в общем sample. Android 36 Simlock, PID 6064 Alex 30 → override 6 → Sam 6, после force-stop PID 6168 Alex 6 → Sam 6 → refresh → reset → Sam 71 REMOTE, Alex 30 DEFAULT, после второго force-stop PID 6262 Alex 30 DEFAULT. Вручную проверен сброс видимого снимка при смене пользователя. Instrumentation OK (1 test). После просмотра скриншота задан светлый фон системной строки с тёмными значками, проверка следующей сборкой.

- G01–09, R10. python3 scripts/check-consumer.py --compatibility --offline --repo /private/tmp/featured-compat-publish — PASS, featured-independent-eot7tm9n. Фактически выполнены 6 отрицательных конфигураций DSL, JVM 9.0.0, Android 9.0.0, прямая установка, матрица двух flavor и трёх build type, сравнение IR, проверка classpath и DEX, 4 отрицательных коллизии Android, коллизия JVM, восстановление из кеша и чистая повторная сборка.

- G08–10. Повторный автономный прогон featured-independent-tkyzvoth — PASS. Проверены все 12 classpath шести вариантов, ровно 6 APK и сравнение javap с IR и без для Boolean, Int.MIN_VALUE, Long.MIN_VALUE, -0.0 и многострочной строки. Android Studio find-usages getCount нашёл обращения в MainActivity и в ContractTest независимого проекта. Сам список автодополнения не проверялся.

- Desktop. :sample:desktop:jvmTest — CheckoutDesktopTest прошёл, повтор с Compose JUnit v2 прошёл без пропуска. Compose Desktop запущен через тестовый раннер, нажатия Fetch, Freeze, Activate, Refresh и смена пользователей дали 40 → 42 → 70 → 71 → 42. Снимок прежнего аккаунта скрыт.

- Поставка. Добавлены 07-integration.md, 08-api.md, новые README библиотек и sample с проверенным изображением. На новом Pixel 9 повторно прошли CheckoutUiTest (Compose JUnit v2) и OfflineFirebaseSdkTest, переключение светлого status bar видно на снимке. APK из featured-independent-tkyzvoth дали qaDebug 40 / 2 и prodStaging 20 / 3.

- Руководства для разработчиков, changelog, runbook IR и перечень 11 Android API-файлов обновлены. Предыдущие спецификации сохранены как история. SwiftLint 0 нарушений, линковка Apple-фреймворков и тест проверки динамической ветки Swift прошли. На iPhone 17 iOS 27.2 прошли 54 Kotlin-теста в шести модулях и один отдельный тест shared из Maven Local. Swift Combine прошёл 5 из 5.

- CI. Сохранены существующие jobs, добавлены гейты legacy-core и overrides, проверка IR, сборка двух test APK, остальные Native tests и отдельный consumer с пустым Maven Local. actionlint .github/workflows/ci.yml успешно. GitHub Actions удалённо не запускались.

- R01. Новый ResolverMatrixTest отработал через Maven Local при двух дефолтах × пяти политиках × четырёх состояниях источника на шести вариантах приложения. XML подтверждает 6 запусков без ошибок. Повторный scripts/check-consumer.py завершился PASS в featured-independent-hlux7xyb. Xcode подтвердил Release после 5 тестов Combine.

- spotlessApply привёл модули и тесты к формату репозитория. Первый общий прогон после обновления руководств выявил отсутствие явного правила версионирования в CLAUDE.md. Политика восстановлена, повторный :android-api-compat:test прошёл. Все 9 KoverVerify успешны, у core 158/166 строк.

- Итоговый прогон full3. 750 задач, все JVM/Android unit, 11 Android API-файлов, отдельные сборки, покрытие, Spotless, assembleDebug, lint, два instrumentation APK и release sample прошли. bash scripts/verify-ir.sh прошёл. Штатный publishToMavenLocal 851 задача и :featured-gradle-plugin:publishToMavenLocal успешны. scripts/check-publications.py подтвердил 27 alpha-публикаций с BOM, обоими маркерами, таргетами и IR в двух локальных репозиториях.

- Поставка. Независимый прогон в стандартном Maven Local (featured-independent-daiemgn2) прошёл. В отдельный пустой Maven Local опубликованы только 27 координат альфы. Содержимое ZIP сверено после распаковки побайтно. check-publications.py и check-consumer.py --compatibility --offline прошли на распакованном каталоге (featured-independent-v87yn8p5).

- Android 10 API 29 и Android 17 API 37.2 с 16 КБ. На API 29 автономный qaDebug показал 40 / 2 · Pay, на API 37.2 prodStaging из распакованной публикации показал 20 / 3 · Pay. На API 37.2 первый запуск CheckoutUiTest обнаружил NoSuchMethodException в Espresso 3.5.0. В тестовый APK подключена версия 3.7.0 из существующего каталога. Повторные CheckoutUiTest и OfflineFirebaseSdkTest на обеих системах прошли.

- На API 36 оба инструментальных теста также прошли с Espresso 3.7.0. Все выделенные устройства освобождены. Повторный полный прогон full4 прошёл за 2m12s, 750 задач. В XML JVM и Android unit 492 теста без ошибок и пропусков. Пороги Kover сохранены.

- Добавлен MinSdkTest в qaDebug автономного клиента. Robolectric 4.16.1 на Android 6.0.1 API 23 проверил readers, перезагрузку файла после записи и сброса и отложенное чтение снимка. Нативного запуска на API 23 не было. Повторная чистая сборка клиента теперь с --rerun-tasks. В featured-independent-tkv0ldug проверена распакованная альфа, 14 Android unit, один JVM, два Quick Start, 471 задача при повторе, полный скрипт PASS.

- Все 11 Android API-файлов генерируются с пустой строкой в конце и проверяются побайтно. Для `**/api/android/*.api` закреплены LF и допустимая строка формата Kotlin ABI в .gitattributes. checkAndroidApi :android-api-compat:test spotlessCheck и git diff --check develop прошли, сами эталоны не правились.

- Стандартный scripts/check-consumer.py --compatibility --offline повторно прошёл в featured-independent-bh94ck58. Распакованы две поставки в пустой каталог. С --no-build-cache и собственными wrapper успешно прошли Quick Start, публикация AAR потребителя, clean :app:assemble :app:test :client:run :client:test и JVM fallback. Проверены все 41 ID и ссылки в новой документации. Сводка и ограничения в 09-acceptance.md.

## Публикация в Maven Central по отдельному запросу

- После локальной приёмки ветка `2.0` на `7f8309f` отправлена в origin. По последующему запросу владельца начата отдельная публикация `2.0.0-alpha01` только в Maven Central. Слияние веток, создание тегов, GitHub Release и Gradle Plugin Portal не предусмотрены.
- В чистой копии `7f8309f` все 363 задачи сборки публикаций выполнены без Build Cache. Проверены 27 координат, 138 подписей, 71 ссылка Gradle Module Metadata. Модули Android и JVM совпадают с локально проверенной поставкой, в KLIB изменились пути исходников сборки. Автономный `check-consumer.py --compatibility --offline` прошёл. В Maven Central на момент проверки этой версии нет.
- Локальная загрузка отклонена Central Portal до создания deployment. Для существующего workflow Publish добавлен явный параметр `central_alpha`. Проверены точная версия и ветка, отклонение другой ветки, версии и запуска по тегу с заполненным параметром, сохранение прежних веток исполнения при пустом вводе. `actionlint` и `--offline --dry-run` прошли. В графе ровно 27 публикаций из 9 Gradle-проектов.

- [Запуск Publish](https://github.com/androidbroadcast/Featured/actions/runs/51009998758) для коммита `0d192c3`, ветки `2.0` и версии `2.0.0-alpha01`. Шаг XCFramework пропущен. В Maven Central первыми появились `featured-gradle-plugin` и два маркера. Все семь файлов совпали с предварительной сборкой побайтно, их GPG-подписи проверены. Изолированный Android-проект с пустым локальным репозиторием и без `mavenLocal()` загрузил маркер и плагин по HTTPS из `repo.maven.apache.org`. Команда `./gradlew help --task generateConfigParamDebug` нашла `GenerateConfigParamTask`.

- 22 декабря 2026 года GitHub Actions завершил Publish со статусом `success`. Sonatype подтвердил `PUBLISHED` для обоих пакетов. В [журнале задачи](https://github.com/androidbroadcast/Featured/actions/runs/51009998758/job/157483618919) есть подтверждение для каждого. Тег, GitHub Release и публикация на Gradle Plugin Portal не создавались. Разовый параметр `central_alpha` удалён после успешной публикации. Workflow снова совпадает с `7f8309f`, проверка `actionlint` прошла.
- Через `https://repo.maven.apache.org/maven2/` скачаны [BOM](https://repo.maven.apache.org/maven2/dev/androidbroadcast/featured/featured-bom/2.0.0-alpha01/featured-bom-2.0.0-alpha01.pom), [ядро](https://repo.maven.apache.org/maven2/dev/androidbroadcast/featured/featured-core/2.0.0-alpha01/featured-core-2.0.0-alpha01.pom) и остальные публикации. Проверены 27 координат через `scripts/check-publications.py`, 138 GPG-подписей и контрольные суммы 71 файла в вариантах Gradle Module Metadata. С предварительной сборкой побайтно совпали 122 файла из 138. В восьми KLIB после разбора `default/ir/strings.knt` выявлены только 20 различий путей к исходникам на машине сборки. Ещё восемь файлов `.module` отражают соответствующие размеры и хеши.

- Проверка загрузки из Central. В отдельной копии Quick Start без `mavenLocal()`, с пустым локальным репозиторием, `--no-build-cache` и `--rerun-tasks` собраны debug, release и выполнен тест. Для остальных проверок скопированы только потребители и wrapper. В `pluginManagement`, `dependencyResolutionManagement` и `buildSrc` группа `dev.androidbroadcast.featured` со всеми подгруппами разрешалась через `exclusiveContent` только из Maven Central. В локальный репозиторий попал один тестовый `local.featured.qa:binary:1.0`. Нет `includeBuild` и ссылок на исходники Featured.
- В `featured-independent-lp4fsj9w` прошёл `check-consumer.py --compatibility` с этими настройками. Собраны 6 вариантов Android, JVM и `iosArm64`. Успешны 14 тестов приложения, один JVM, два Quick Start на AGP 9.2.1 и 9.0.0, проверка IR, ошибочных конфигураций, classpath, DEX и повторная сборка. Пройден тест `SharedTest.simulatorValue` на iPhone 17 с iOS 27.2 в симуляторе. На Pixel 9 API 36 проверены Quick Start (`Limit 40 · checkout false`), qaDebug 40/2, prodDebug 30/2, qaStaging 80/3 и prodStaging 20/3 с заголовком Pay.
- Обновлены README, инструкция подключения, отметка в отчёте о локальной приёмке и changelog. Из `featured-2.0.0-alpha01-central-consumers.zip` в пустой каталог распакованы три автономных проекта. Все команды из README архива повторены с `--no-build-cache`. Сборка и тесты прошли, JVM напечатал `target=2, fixed=true, calls=1`, клиент на Kotlin 2.4.20 напечатал `Fallback OK`. SHA-256 архива `def2c24e23464a472be1b46939dd664a95ee2c0cda2c470dd6ba01ccbd09d05d`.

## README и руководства по применению

- Главная страница ветки `2.0` теперь показывает подключение к существующему приложению Android и к Kotlin Multiplatform, декларацию и выбор экрана оформления заказа. Извлечённые из README блоки проверены в независимых проектах без `mavenLocal()` и `includeBuild`. Для KMP отработала короткая запись `commonMainImplementation`. Полная запись с `kotlin { sourceSets { commonMain.dependencies { … } } }` также прошла.
- С `--no-build-cache --rerun-tasks` на AGP 9.2.1 со встроенным Kotlin собраны Android debug и release. На Kotlin 2.4.21 в KMP прошла компиляция для Android, JVM, iosArm64 и iosSimulatorArm64. В Android unit и KMP jvmTest проверен результат `checkout` при `default = false` и `checkout/v2` при `default = true`. На этапе подготовки из теста Android убрана несовместимая с версией встроенного Kotlin тестовая зависимость. Использован JUnit 4.13.2.

- [Wiki Featured 2.0](https://github.com/androidbroadcast/Featured/wiki/V2) опубликована в отдельном репозитории `androidbroadcast/Featured.wiki.git`, коммит `8b0dd34`. Подготовлены оглавление и 16 страниц по задачам, включая справочник, выбор экранов, разрешение значений, обновления, Compose, Firebase, тестирование, варианты сборки, модули, KMP и Swift. Ссылки 1.x сохранены. Прежняя вводная статья и заметка о SwiftPM 1.2.0 доступны в [разделе 1.x](https://github.com/androidbroadcast/Featured/wiki/V1).
- Для проверки использованы Kotlin- и Gradle-блоки из Wiki в автономных проектах с Maven Central. На JVM получено `Classic checkout, limit 20`. Пройдены 5 тестов сессий, обновлений и собственного провайдера и отдельная проверка `RemoteRequired`. Объявление в модуле и применяемом скрипте дало одинаковый результат `checkout.limit=:checkout:example.checkout.CheckoutFlags`.
- В Android проверены примеры с Compose, Flow, постоянной подменой, двумя пользователями, ошибками удалённых значений и тестовыми сессиями. Варианты debug и release проверены с обычным resolver и с `resolverFor("debug", Resolver.DefaultOnly)`. На Pixel 9 API 36 прошёл инструментальный тест с `FeaturedRule` и Activity, включая переход с 20 на 6 и возврат к классическому checkout. Пример подключения Firebase скомпилирован, живой сервер не использовался.
- В самостоятельном [KMP-примере](https://github.com/androidbroadcast/Featured/wiki/V2-Multiplatform) собраны Android, JVM и два фреймворка `StoreShared` для iOS. На JVM получен лимит 40. В симуляторе iPhone 17 iOS 27.2 пройдены Kotlin/Native-тест и запуск написанного в Wiki вызова из Swift с результатом 35. Устройства Simlock освобождены.
- GitHub отдал HTTP 200 и ожидаемые заголовки всех 17 страниц раздела 2.0, Home и V1. Проверены 15 прямых переходов к разделам, боковое меню и изображение демо. Локальная сверка путей документации и исходников прошла. В проекте успешны `checkAndroidApi :android-api-compat:test spotlessCheck`.

- В XML автономных проверок примеров 22 успешных тестовых запуска без ошибок и пропусков. Дополнительно прошли один тест на эмуляторе Android, один Kotlin/Native-тест и Swift-вызов на симуляторе iOS. Для локальной передачи собран `featured-2.0.0-alpha01-examples.zip` с собственными wrapper в трёх проектах. Проверены команды из README после распаковки, включая `./gradlew run` на JVM, Android debug с тестом и KMP для четырёх таргетов.

### Переключение экранов Compose и примеры конфигурации

- В README добавлены две строки для выбора экрана по `newCheckout` и четыре примера настроек. В [руководстве по Compose](https://github.com/androidbroadcast/Featured/wiki/V2-Compose#switch-checkout-screens) опубликован полный пример с импортами и пояснением про снимок на время заказа (коммит Wiki `2402cd7`). Проверены HTTP 200 и якоря всех 14 страниц Wiki, на которые ведёт README, и совпадение обеих строк кода.
- В девяти независимых проектах с Featured `2.0.0-alpha01` из Maven Central без `mavenLocal()` и `includeBuild` прошли 15 запусков локальных тестов без пропусков. Проверены оба базовых значения, изменяемый `defaultFor("debug", true)`, фиксированный `forceFor("release", false)` и `RemoteRequired` при `default = true`. С `defaultFor(target("jvm"), true)` тест на JVM выбрал `checkout/v2`, а Kotlin/Native на симуляторе iPhone 17 с iOS 27.2 сохранил `checkout`.
- Собраны Android debug и release с примером Compose. Этот же пример скомпилирован в `commonMain` для Android, JVM, iosArm64 и iosSimulatorArm64. На эмуляторе Pixel 9 API 36 прошёл тест с `TestRemoteConfig` и двумя тестовыми экранами. После `fetch()` остался классический экран, после `activate()` появился новый, после `refresh()` с `false` вернулся классический. Снимок заказа сохранил исходный выбор. Обе аренды Simlock завершены. В репозитории прошли `checkAndroidApi :android-api-compat:test spotlessCheck`.

- В разделе [Configure the rollout](https://github.com/androidbroadcast/Featured/blob/2.0/README.md#configure-the-rollout) таблица заменена тремя короткими примерами Kotlin DSL с комментариями. Блоки для Android, KMP и `RemoteRequired` скопированы из README в три независимых проекта с Maven Central. Повторно прошли восемь Android-тестов в debug и release и один JVM-тест KMP. Общий код скомпилирован для Android, iosArm64 и iosSimulatorArm64. Остальные разделы README и все ссылки сохранены.
