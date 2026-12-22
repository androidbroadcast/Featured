# Журнал реализации · 2.0.0-alpha01

Исходный статус — подготовлены требования. Реализация новой альфы в этой ветке не проверялась. Файлы evidence относятся к отдельному историческому эксперименту.

| Этап | Статус | Коммит или изменённые пути | Проверка и результат |
|---|---|---|---|
| Исходная сборка и перечень расхождений | Пройдено | 1f3b74f → 0f95a39 | :core:jvmTest 180 тестов, :featured-gradle-plugin:test, BUILD SUCCESSFUL 2m53s |
| DSL, генерация, варианты, уникальность ключей | Первое чтение | featured-gradle-plugin, sample | :sample:shared:jvmTest прошёл, :sample:android-app:verifyFeaturedKeysDebug обнаружил 8 деклараций. Матрица внешнего consumer далее |
| Runtime, resolver, провайдеры, Firebase | Локально пройдено | core | :core:jvmTest :core:koverVerify пройдены, первая серия 5 тестов прошла на iOS Simulator |
| Снимки, наблюдение и многопользовательские сценарии | Базовые проверки | RuntimeTest | R01–R04, R07, повтор захвата при смене слоя, закрытие подписки. R05 с диском далее |
| Отдельные подмены и хранилище | Библиотека проверена | featured-overrides | :featured-overrides:jvmTest :featured-overrides:iosSimulatorArm64Test :featured-overrides:koverVerify, R05, A06, A08, A10. A07 процесс отдельно |
| Compose, testing, JUnit 4 | Библиотеки проверены | featured-testing | :featured-testing:jvmTest :featured-testing:iosSimulatorArm64Test :featured-testing:koverVerify пройдены, U01–04 и A01–05, A09 на уровне runtime |
| IR и проверка вариантов с плагином и без | JVM KMP проверен | featured-compiler-plugin, scripts/verify-ir.sh | :sample:shared:jvmTest с -PskipFeaturedIr и без него. javap показывает Function0.invoke в обоих, iconst_0 вместо isRestrictedEnabled только с IR. Динамический getter остаётся. Другие версии далее |
| Maven Local, consumer, sample и документация | Публикация и sample пройдены | sample, iosApp, featured-overrides | publishToMavenLocal успешен после переноса FileSystem.SYSTEM в actual. Впереди внешний проект и полные проверки |

## Возобновление сессии

Прочитать git status, последние коммиты и этот журнал. Проверить, какие изменения уже есть в коде. Продолжить первый незавершённый доступный этап. Перед паузой указать следующую конкретную задачу, незакоммиченные правки и внешние ограничения. Не записывать токены и секреты.

## Журнал проверок

Добавлять строки для ID из 04-acceptance.md и 03-testing.md. Статусы — пройдено, не пройдено, не запускалось, блокер среды.

| ID | Команда или ручная проверка | Среда | Статус | Доказательство и следующий шаг |
|---|---|---|---|---|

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

- Все 11 Android API-файлов генерируются с пустой строкой в конце и проверяются побайтно. Для **/api/android/*.api закреплены LF и допустимая строка формата Kotlin ABI в .gitattributes. checkAndroidApi :android-api-compat:test spotlessCheck и git diff --check develop прошли, сами эталоны не правились.
