# Featured 2.0.0-alpha03 · Android · проверка Featured с сервером Firebase Remote Config

[#375](https://github.com/androidbroadcast/Featured/issues/375) дополняет [локальную проверку R09](../2.0-alpha01/09-acceptance.md).
[Стенд](../../../integration/firebase-live) запускается отдельно от сборки библиотеки и CI.
[Скрипт](../../../scripts/check-firebase-live.py) проверяет код из текущего checkout. Для успешного
прогона с сервером нужна строка `LIVE PASS` после **двух** инструментальных тестов.

## Что подготовить

1. Выделите отдельный тестовый проект Firebase без пользователей и производственных данных.
   Зарегистрируйте в нём [Android-приложение](https://firebase.google.com/docs/android/setup)
   с точным идентификатором `dev.androidbroadcast.featured.firebase.live`. Суффикс `.test`
   относится к инструментальному APK и в Firebase не нужен.
2. Скачайте клиентский `google-services.json` для этого приложения **вне репозитория**.
   Запишите Project ID из настроек проекта. Запускающему достаточно ID и локального пути.
   Сервисный аккаунт, закрытый ключ и доступ к консоли из скрипта не нужны. Не прикладывайте
   файл, его содержимое и полный logcat к issue или чату.
3. Проверьте доступность Firebase Installations API, Firebase Remote Config API и
   [Firebase Remote Config Realtime API](https://firebase.google.com/docs/remote-config/android/get-started).
   Если ключ имеет [ограничения](https://firebase.google.com/docs/projects/api-keys), проверьте
   доступ для тестового пакета, его debug-подписи и этих API.
4. Нужен человек с правом публиковать параметры **в тестовом проекте**. Он вручную публикует
   A перед запуском, затем B и C по подсказкам. Скрипт не загружает шаблоны и не меняет
   настройки сервера. В режиме `--live` SDK выполняет обычный обмен с Firebase Installations
   и Remote Config.
5. Нужны JDK 17, Python 3.9+, Android SDK с платформой 37, заданный `ANDROID_HOME` и
   `adb` из Platform Tools в `PATH`. Подойдёт разблокированный тестовый эмулятор или
   устройство с Android API 23+, доступом к сети и разрешённой отладкой. На нём не должно
   быть пакета стенда и его `.test`. Используйте отдельное устройство, чтобы не затронуть
   данные другого запуска.

## Параметры и порядок публикаций

В Firebase Console откройте Remote Config для **клиента**. Добавьте четыре параметра без
условий, экспериментов и персонализации. Каждую колонку публикуйте целиком за один раз.
На протяжении прогона исключите другие публикации. A, B и C обозначают состояния данных,
номера версий шаблона в консоли могут отличаться.

| Ключ | Тип | A до запуска | B по сигналу | C по сигналу |
| --- | --- | --- | --- | --- |
| `featured_375_stage` | String | `A` | `B` | `C` |
| `featured_375_limit` | Number | `42` | удалить параметр | оставить удалённым |
| `featured_375_zero` | Number | `7` | `0` | `0` |
| `featured_375_title` | String | `alpha` | пустая строка | пустая строка |

Для `title` в B задайте серверное значение длины 0. Оставьте параметр и очистите поле
значения, без кавычек и пробела. Вариант «использовать значение по умолчанию в приложении»
изменит [источник](https://firebase.google.com/docs/remote-config/parameters) и проверка
завершится ошибкой. В C меняется только `stage`. Не импортируйте JSON из каталога
[локальных фикстур](../2.0-alpha01/fixtures).

## Запуск

Выполняйте команды из корня репозитория. Подставьте серийный номер выделенного устройства,
ID проекта и путь к файлу. Для устройства под управлением Simlock используйте окружение
выданной аренды и добавьте `--simlock` к командам с `--device`. Флаг `--offline-gradle`
ограничивает только разрешение зависимостей Gradle и требует заполненного кэша.

```sh
export SERIAL='emulator-5554'
export PROJECT_ID='your-test-project-id'
export CLIENT_FILE="$HOME/.config/featured-375/google-services.json"

python3 scripts/check-firebase-live.py --live \
  --device "$SERIAL" --project "$PROJECT_ID" --config "$CLIENT_FILE"
```

1. До команды опубликуйте A. Оставьте экран разблокированным, приложение на переднем плане,
   консоль откройте на другом устройстве. [Real-time соединение](https://firebase.google.com/docs/remote-config/android/real-time)
   приостанавливается в фоне.
2. Дождитесь `PUBLISH B` в терминале или на экране. Опубликуйте B. На доставку каждого
   изменения отводится четыре минуты с момента подсказки.
3. Только после `PUBLISH C` опубликуйте C. Дождитесь автоматического перезапуска и итога
   `LIVE PASS`. Ручное переключение сети не требуется.
4. После проверки при необходимости удалите четыре тестовых параметра вручную. Для повтора
   снова опубликуйте A, включая удалённый `limit`.

## Что доказывает результат

| Контрольная точка | Ожидаемое поведение |
| --- | --- |
| `first`, `fetched, inactive` | В порядке таблицы видны `local`, `40`, `5`, `fallback`. У Featured источник `DEFAULT` и кандидат `MISSING`. SDK даёт `DEFAULT` со значением `99` только для `limit`, для остальных `STATIC`. В режиме `--live` статус SDK меняется с `NO_FETCH_YET` на `SUCCESS`, фиксируется `fetchTimeMillis`. Вызов `fetch()` сохраняет прежнюю активную версию. |
| `activated A` | После явного `activate()` все четыре значения получены из Remote Config. Обе сессии используют один адаптер. |
| `pending B`, `activated B` | Два подписчика получили изменённые ключи, обе сессии всё ещё видят A. После активации первой сессией обе видят B. Для `limit` Featured возвращает `40`, SDK возвращает `99`. Ноль и пустая строка сохраняют источник `REMOTE` и статус `PRESENT`. |
| `pending C`, `activated C` | Закрытие первой сессии завершило её поток. Вторая получила изменение `stage` и до активации видит B. После активации видна C. Оба потока завершены, снимки LOCAL, A и B доступны и неизменны после закрытия. |
| `restart C` | Процесс остановлен, APK заменён с сохранением данных. Тест проверил маркер этого запуска, другой PID и отсутствие разрешения `INTERNET`. При первом чтении после обычного `Featured.create` видны C и прежние источники без повторных `setDefaultsAsync`, `fetch`, `activate` и `reloadActive`. |

На устройстве [сценарий](../../../integration/firebase-live/src/androidTest/kotlin/dev/androidbroadcast/featured/firebase/live/Scenario.kt)
отслеживает завершение потоков адаптера и число активных подписок `2 → 1 → 0`. Публичный
API SDK не показывает внутренний список слушателей. Скрипт отдельно запускает
[тест с MockK](../../../providers/firebase/src/test/kotlin/dev/androidbroadcast/featured/firebase/FirebaseConfigValueProviderTest.kt)
`overflowInvalidatesOnceAndClosingOneSessionKeepsTheOtherListener`. Он проверяет по одному
вызову `remove()` на регистрацию в нужном порядке. Состояние сетевого соединения после
отписки напрямую не измеряется.

Скрипт собирает core и адаптер во временный Maven-каталог и использует их в изолированном
Android-проекте. Значение `VERSION_NAME` может совпадать с опубликованной версией.
Конфигурация Firebase не попадает в Gradle, APK и аргументы instrumentation. Скрипт сверяет
проект, номер отправителя и пакет, требует один подходящий клиент с одним ключом. Минимальный
набор полей передаётся через stdin в приватный каталог приложения `no_backup` и удаляется
сразу после чтения. После прогона скрипт удаляет установленные им APK.

## Без тестового проекта

```sh
python3 -B -m unittest discover -s scripts/tests
python3 scripts/check-firebase-live.py --build-only
python3 scripts/check-firebase-live.py --rehearse --device "$SERIAL"
```

Первая команда проверяет защиту от случайного запуска и ложного успеха. Вторая собирает
оба варианта и выполняет Android lint без устройства. Третья репетирует сценарий на
эмуляторе или устройстве без доступа приложения к сети. Режимы не принимают конфигурацию
Firebase. Обычный [OfflineFirebaseSdkTest](../../../providers/firebase/src/androidTest/kotlin/dev/androidbroadcast/featured/firebase/OfflineFirebaseSdkTest.kt)
также сохраняет свой запрет `INTERNET`.

`REHEARSAL PASS` подтверждает локальную активацию SDK, проверки значений, снимков, подписок
на тестовый поток и чтения сохранённого кэша в новом процессе. [Репетиция](../../../integration/firebase-live/src/androidTestOffline/kotlin/dev/androidbroadcast/featured/firebase/live/RehearsalTest.kt)
помещает данные в локальный кэш SDK и подаёт синтетические уведомления. На чистом устройстве
без сети нет токена Firebase Installations, поэтому репетиция читает активный кэш через
`reloadActive()`. [Живой тест](../../../integration/firebase-live/src/androidTestOnline/kotlin/dev/androidbroadcast/featured/firebase/live/LiveTest.kt)
и его [перезапуск](../../../integration/firebase-live/src/androidTestOffline/kotlin/dev/androidbroadcast/featured/firebase/live/RestartTest.kt)
используют штатную инициализацию.

## Если прогон прервался

- При ошибке проекта проверьте Project ID, Android-пакет, номер проекта и клиентский файл.
  Для `403` проверьте включённые API и ограничения ключа. При ограничении частоты запросов
  дождитесь окончания интервала, указанного Firebase.
- Если нет события, проверьте момент публикации, значения параметров, доступ к сети и
  активность окна. При тайм-ауте или пропуске теста скрипт возвращает ошибку.
- Если после обрыва связи пакеты остались, проверьте принадлежность установки и удалите со
  своего тестового устройства только `dev.androidbroadcast.featured.firebase.live.test` и
  `dev.androidbroadcast.featured.firebase.live`. При следующем запуске скрипт откажется
  заменять уже существующую установку.

В [#375](https://github.com/androidbroadcast/Featured/issues/375) запишите ревизию
`git rev-parse HEAD`, Android API, версию `firebase-config` из вывода, режим и последнюю
успешную контрольную точку. Отдельно укажите результаты серверного fetch, доставки B и C
и чтения C после офлайн-перезапуска. Для каждого пропущенного этапа укажите причину.
