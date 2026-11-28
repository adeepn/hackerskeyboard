# Стратегия тестирования v2

## Почему обычного UI smoke test недостаточно

IME работает внутри окон других приложений и зависит от их реализации
`InputConnection`. Ошибка может проявиться только с конкретным `inputType`, при
смене ориентации, в popup, при удержании двух клавиш или после пересоздания
service. Поэтому тесты разделены на быстрые детерминированные слои и device
matrix.

## Пирамида проверок

| Уровень | Что проверяется | Когда запускать |
|---|---|---|
| JVM unit | state machines, compose/dead keys, parsing, suggestions | каждый PR |
| Native host/device | dictionary format, malformed input, ABI | изменение C++/NDK и nightly |
| Instrumentation | IME lifecycle, resources, settings migrations | каждый migration PR |
| Screenshot | layouts, themes, popup/candidates geometry | resource/UI PR и nightly |
| Manual interoperability | реальные editors и terminal apps | alpha/beta/release |

## Реализованный Stage 1 application и native smoke

Instrumented tests запускаются на Android Emulator / API 24 и Gradle Managed
Device Pixel 2 / API 37. `ApplicationSmokeTest` подтверждает, что установленный
APK зарегистрирован системой как IME, а launcher/setup и legacy settings
activities запускаются и создают обязательные views. `BinaryDictionarySmokeTest`
проверяет lookup встроенного минимального словаря через полную границу Java →
JNI → C++. Локальные команды описаны в `android-build-toolchain.md`.

Эти smoke tests подтверждают установку test target, регистрацию IME, загрузку
основных UI resources, загрузку библиотеки, совместимость JNI signatures и один
positive/negative lookup. Они не вводят текст через экранную клавиатуру и не
заменяют Stage 3 lifecycle/input/layout matrix, тесты полноценного corpus,
невалидных словарей и bigrams, а также отдельную проверку 16 KB page size.

S1.25 добавляет быстрый identity guard в `prek`. Он фиксирует постоянные
`applicationId`/namespace, отсутствие исторического и отвергнутого временного
app identifier в Android inputs, новый JNI class path, сохранение
`org.pocketworkstation.DICT` и неизменность 66 legacy preference keys. Device
smoke дополнительно утверждает новый package name на API 24 и API 37. APK
manifest identity проверяется после сборки в CI.
S2.22a добавляет проверку identity release AAB до отдельной подписи и публикации.
Будущий settings export/import обязан иметь round-trip
tests для всех зафиксированных ключей, неизвестных/повреждённых значений и явно
доказывать, что он не пытается читать private storage пакета v1 напрямую.

## API и устройства

Минимальная обязательная матрица должна включать:

- нижнюю границу `minSdk`;
- Android 8/API 26 как legacy контроль, пока он поддерживается;
- Android 10/API 29;
- Android 12/API 31 — exported и pending intents;
- Android 13/API 33 — notifications и receiver APIs;
- Android 14/API 34 — runtime receiver restrictions;
- Android 15/API 35 — 16 KB support и window behavior;
- Android 16/API 36 — обязательная compatibility boundary;
- Android 17/API 37 — целевой релиз;
- минимум одно 16 KB page-size устройство/образ;
- phone и tablet profiles, portrait и landscape.

Если `minSdk` будет поднят, решение и данные о доле исключённых пользователей
фиксируются ADR.

## Критическая функциональная матрица

### Набор и редактор

- commit одного символа и последовательности;
- composing text и завершение слова;
- delete/backspace и delete surrounding text;
- cursor arrows, Home/End, Tab/Esc;
- Unicode, combining characters, RTL и surrogate pairs;
- отсутствие подсказок/истории в password fields.

### Состояния клавиатуры

- Shift tap, double tap, caps lock и chording;
- Ctrl/Alt/Meta/Fn отдельно и одновременно;
- sticky modifier preferences;
- смена языка и layout mode при активном модификаторе;
- повтор клавиши, multitouch и gesture cancellation.

### Геометрия

- 4-row, 5-row, compact, full, extension и phone layouts;
- popup у левого/правого/верхнего края;
- candidates visible/hidden;
- все темы, высоты и hint modes;
- orientation, split screen, display cutout и gesture insets.

### Жизненный цикл и интеграции

- enable/select IME;
- start/restart/finish input и process death;
- dictionary pack install/remove/replace;
- optional notification и denied permission;
- settings upgrade со старой версии;
- system locale и выбранный input locale меняются независимо.

## Контроль производительности

Для baseline и каждого milestone измеряются:

- cold start service;
- время до первого input view;
- key-down → `InputConnection` commit;
- переключение языка/режима;
- загрузка основного и plugin dictionary;
- allocations и пропущенные frames при непрерывном наборе.

Порог допустимой регрессии определяется после первого воспроизводимого baseline.
До его определения любое заметное ухудшение требует расследования.

## Release evidence

Перед релизом сохраняются версии toolchain, hash коммита, результаты CI,
устройства/API, результат 16 KB test, список известных отклонений и ручной
checklist. Утверждение «работает на Android N» без устройства/образа и сценария
не считается проверкой.

Для каждого подписанного alpha APK workflow дополнительно проверяет package,
`versionCode`, `versionName`, SHA-256 сертификата и подпись `apksigner`, а также
сохраняет SHA-256 самого APK в `release-evidence.txt`. Release build проходит
R8/resource shrinking, JNI smoke на debug variant защищает Java/native
контракт, а keep guards фиксируют JNI class name и динамически найденный
`@raw/main`. Размер unsigned release ограничен CI budget 3 400 000 байт.

Первый APK со стабильным owner key проверяется свежей установкой. Если на
устройстве уже стоит CI/debug APK `com.baodeep.hackerskeyboard` с эфемерным
сертификатом, его нужно один раз удалить. Затем проверяются последовательные
обновления только APK, подписанными тем же owner key и с возрастающим
`versionCode`.

S1.29 фиксирует первый обязательный update-chain case: owner-signed alpha02 с
`versionCode 2000002` устанавливается поверх owner-signed alpha01 с
`versionCode 2000001` на OnePlus 13 / Android 16 без uninstall. После update
владелец проверяет сохранение настроек, enable/select state IME и базовый ввод.
Следующий кандидат alpha03 / `2000003` должен устанавливаться поверх этой
alpha02 тем же ключом; дополнительно вручную проверяются перенесённые AndroidX
экраны Actions, Feedback и View, включая открытие ползунков и сохранение
значений после закрытия экрана.

S2.03a добавляет быстрый settings-contract gate до миграции UI. Он сравнивает
фактические XML keys, semantic storage types, defaults, persisted list values,
navigation actions и два programmatic language keys с reviewed fixture. В
baseline входят 48 persisted XML keys (18 boolean, 30 string) и два string keys
вне XML; float и string-set значений нет. Unit mutation tests доказывают, что
удаление key и смена типа делают gate красным.

S2.03b расширяет application instrumentation smoke первым AndroidX settings
screen. Тест записывает существующее string value напрямую в
`com.baodeep.hackerskeyboard_preferences`, запускает
`${applicationId}.PREFS_ACTIONS`, проверяет выбранный entry/summary и выполняет
`Activity.recreate()`. После recreation должен существовать ровно один
восстановленный Fragment с тем же значением; это negative regression case
против ручного создания второго Fragment и хранения live Preference object.
Запуск на API 24 также защищает совместимый platform
`Theme.Material.NoActionBar`: Material/DeviceDefault с системным ActionBar
аварийно завершают inflate Toolbar до `Activity.onCreate()` на этой версии
Android.

S2.03c добавляет JVM characterization tests для legacy string parsing,
линейного step, logarithmic rounding и display formats. Device smoke запускает
`${applicationId}.PREFS_FEEDBACK` с ранее сохранённой строкой с суффиксом,
проверяет summary, Cancel без записи, pending slider value через
`Activity.recreate()` и запись чистой строки только после OK. Parent preference
Fragment и его дочерний dialog Fragment должны восстановиться по одному
экземпляру без `setTargetFragment` и без live objects в arguments.

S2.03d добавляет device smoke для `${applicationId}.PREFS_VIEW`. До запуска в
default SharedPreferences записываются существующие `pref_hint_mode` и
`pref_top_row_scale`, причём slider содержит принятый старым parser суффикс.
На API 24 и API 37 тест проверяет все шесть AndroidX widgets, list/slider
summaries, отсутствие eager rewrite, актуальное render-mode state и ровно один
восстановленный preference Fragment после `Activity.recreate()`. Static guard
отдельно сохраняет ветку unavailable summary для устройств без renderer API.

S2.03e запускает `${applicationId}.INPUT_LANGUAGE_SELECTION` с legacy строкой
`en_US,ru_PH,` и отдельным текущим `input_language`. На API 24 и API 37 тест
доказывает fallback `en_US` → checkbox `en` без eager rewrite, отсутствие keys
и individual persistence у всех динамических checkbox, сохранение добавленного
языка только через consolidated trailing-comma string при recreation и
неизменность `input_language`. Затем снятие всех checkbox проверяет прежнее
удаление/null behavior для пустого выбора. После recreation должен существовать
ровно один восстановленный language preference Fragment.

S2.03f запускает `${applicationId}.SETTINGS` с заранее сохранёнными main-screen
строками. На API 24 и API 37 тест проверяет один Fragment, root key, list/edit
summaries, string-backed seek-bar value с legacy-суффиксом, отсутствие eager
rewrite и разрешение всех четырёх nested actions в ожидаемые Activity. Затем он
меняет list/edit values, проверяет listener-driven summary/storage update и
доказывает сохранение одного Fragment и значений после `Activity.recreate()`.

S2.03g переводит три runtime preference readers на AndroidX без изменения
вызовов или имени `${applicationId}_preferences` и удаляет пять больше не
используемых platform widgets. Расширенный AndroidX gate сканирует production
source, lint baseline и bundled JAR: `android.preference`, `PreferenceActivity`
и удалённые legacy source files больше не могут вернуться. Settings-contract
gate повторно подтверждает те же 66 XML entries, 48 persisted XML keys и два
programmatic string keys; API 24/API 37 application smoke повторно проходит все
пять AndroidX settings flows и существующие значения.

S2.04 добавляет manifest-component gate с mutation tests. Он фиксирует семь
filtered components, разрешает `exported=true` только защищённому
`BIND_INPUT_METHOD` сервису `LatinIME` и launcher activity `Main`, а пять
settings activities требует оставить внутренними. Gate также проверяет IME
action/meta data, launcher category и `settingsActivity`. API 24/API 37 smoke
читает `ServiceInfo`/`ActivityInfo` установленного APK, подтверждает permission
и exported flags, а через `InputMethodInfo` — регистрацию IME и settings class.
Уже существующие same-app launch/recreation tests всех settings screens должны
оставаться зелёными.

S2.22a выносит сборку AAB вперёд после S2.04. Offline tests
`scripts/test-release-bundle.py` проверяют отказ на неверный package/version,
debuggable release, неожиданный SDK, отсутствующие/лишние JNI ABI, не-ELF
библиотеку, APK вместо AAB и неверный checksum bundletool. Manual prek gate
`release-bundle` локально и в CI выполняет `bundleRelease`, официальный
`bundletool validate` и проверку decoded manifest/ZIP. AAB публикуется только
как unsigned CI artifact. Установка APK splits, Play acceptance и 16 KB
runtime compatibility пока этим gate не проверяются; первый Play update test
описан в [google-play-delivery.md](google-play-delivery.md).

S2.22b добавляет manual gate `bundle-signing-tests` на JDK 21 (также в CI).
Временный тестовый PKCS12 проверяет реальный signing block workflow:
подпись/evidence/payload, неверный сертификат, отсутствующий пароль,
недопустимые версии, tampering, unsigned entries и неправильный signer alias.
Ни один тест не использует production secrets. Проверка Play acceptance и
обновления с сохранением настроек остаётся отдельной задачей владельца в #81.

S2.05/S2.06 добавляет source/mutation guards и `NotificationActionsTest`:
настоящая доставка package-scoped SHOW через immutable PendingIntent с отказом
на fill-in extras, прямой settings Activity entry point, проверка private
manifest Activity и игнорирование null/неизвестных actions. Они входят в
существующие prek и API 24/API 37 CI jobs. Границы автоматизации и ручные случаи
описаны в [notification-compatibility.md](notification-compatibility.md).

S2.07 добавляет пять offline tests с visibility mutations и единый verifier для
source manifest, собранных debug/release APK и release AAB. Device
`PackageVisibilityTest` читает queries из установленного manifest на API 24/37.
Он не доказывает discovery под фильтрацией, пока target остаётся 26; отдельный
обязательный integration scenario для target >=30 и сторонних пакетов описан в
[dictionary-visibility.md](dictionary-visibility.md).

S2.08a добавляет device regression test повторного enable/disable уведомления
с настоящей регистрацией receiver. Это service-context harness, не полный IME
lifecycle и не тест диалога разрешений. Source mutation guard защищает cleanup
на `onDestroy`; границы и ручной сценарий описаны в
[notification-compatibility.md](notification-compatibility.md).

S2.08b добавляет JVM notification policy matrix, device app-op denial/recovery,
settings blocked state/recreation и scoped refresh. Runtime permission выдаётся
fixture только disposable test APK; реальный target >=33 OS-dialog flow и ввод
при denial требуют отдельного checkpoint. Команды: `prek run --all-files`,
`prek run --all-files --hook-stage manual android-unit` и существующие device
gates. Подробные ограничения и manual cases — в notification compatibility.

S2.09a добавляет пять device tests voice-IME selection/dispatch с настоящими
Android metadata и fake system-service boundary, а также mutation test нового
узкого query. Они не записывают звук и не доказывают реальное переключение IME;
provider acceptance и условия удаления JAR описаны в [voice-input.md](voice-input.md).

Target 36 bootstrap (#95) расширяет CI API 36/16 KB image с проверкой фактической
page size и JNI lookup. Добавлены повторные Activity insets и real IME-session
smoke, плюс offline ELF/ZIP tests и проверки native alignment APK/AAB.
Команды и незакрытые manual acceptance cases: [target-36-bootstrap.md](target-36-bootstrap.md).

The navigation-overlap regression in PR #102 extends the real target-36 IME
session smoke with live key bounds and bottom navigation inset handling. It
checks repeated, changed and removed insets without shrinking key rows or
applying the editor IME/status-bar inset. Owner-device landscape, gesture
navigation and popup checks remain manual; see target-36-bootstrap.md.

## Очередь callback настроек и lifecycle

`SettingsListenerLifecycleTest` воспроизводит snapshot listener в настоящем
`SharedPreferences`: фоновый `commit()` завершается при занятом main thread,
после чего fragment останавливается или удаляется до доставки callback.
Главный экран дополнительно проверяет остановленный, но ещё attached fragment
и восстановление обновлений summary после `onStart`. Матрица удаления включает
экраны Actions, Feedback и View. Тест выполняется в disposable install, вносит
и удаляет только отдельный synthetic boolean; пользовательский ввод не используется.

Проверка 28 ноября 2026 на disposable API 36 x86_64: исходный код воспроизвёл
crash `requireContext()` у Actions и изменение summary остановленного главного
экрана; guard активной регистрации дал `OK (2 tests)`. Это не подмена обязательной
API 24/37 CI-матрицы. Канонический upstream поиск issues/PR по
`SharedPreferences fragment` и `settings crash` совпадений не дал; код не переносился.

Ручной regression case: открыть каждый из четырёх экранов, изменить настройку,
сразу выйти/открыть другой экран, вернуться и повторить после rotation. Не должно
быть crash или UI-обновления остановленного fragment; изменения после возврата
должны отражаться в summary. Ключи preferences и backup transport не изменяются.

Дополнительный regression backup: recording `BackupManager` через factory seam
подсчитывает `dataChanged()` при active, stopped, restarted и detached callback
каждого из четырёх экранов. На том же disposable API 36 до исправления guard
терял второй запрос backup после stop (`expected 2, was 1`); application-scoped
manager и отделение backup от UI guard дали `OK (3 tests)`. Маркер summary
главного экрана остаётся неизменным после stop/detach, обновления после restart
сохранены. Проверяется запрос backup, а не выполнение транспорта или restore.
