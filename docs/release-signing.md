# Подпись и выпуск Hacker's Keyboard v2

## Цель и постоянная identity

Публикуемый пакет — `com.baodeep.hackerskeyboard`. Первая alpha имеет
`versionCode 2000001` и `versionName 2.0.0-alpha01`. Любой следующий APK с тем
же application ID обязан быть подписан тем же owner-controlled ключом и иметь
строго больший `versionCode`; иначе Android не примет его как обновление.

Текущие `versionCode` и `versionName` определяются только свойствами
`appVersionCode` и `appVersionName` в корневом `gradle.properties`. Gradle
читает их напрямую, а signing workflow извлекает и проверяет фактические
значения из собранного APK. Для следующего выпуска нельзя дублировать номер или
имя версии в workflow.

Кандидат S2.22b, отслеживаемый в
[#81](https://github.com/adeepn/hackerskeyboard/issues/81), имеет
`versionCode 2000004` и `versionName 2.0.0-alpha04`. Он предназначен для
первой загрузки AAB в Play Console и обновления поверх owner-signed alpha03.
Это описание кандидата не считается фактом выпуска:
release evidence появляется только после зелёного `Quality gates` (`sign_release=true`) на
точном merge commit ветки `v2`.

Старый Hacker's Keyboard `org.pocketworkstation.pckeyboard` остаётся отдельным
приложением и может быть установлен одновременно. Ранее скачанные из CI debug
APK нового пакета подписывались эфемерными debug keys. Перед первой установкой
стабильно подписанного APK такой debug APK придётся один раз удалить. После
этого новые owner-signed версии должны устанавливаться поверх предыдущих.

## Где находятся ключ и публичная проверка

Приватный ключ не хранится в Git. В GitHub Environment `release` настроены:

| Имя | Kind | Содержимое |
|---|---|---|
| `V2_RELEASE_KEYSTORE_BASE64` | secret | Base64 одного PKCS12-контейнера с release key |
| `V2_RELEASE_KEY_ALIAS` | secret | alias ключа в контейнере |
| `V2_RELEASE_STORE_PASSWORD` | secret | пароль PKCS12; применяется и как key password |
| `V2_RELEASE_STORE_TYPE` | variable | `PKCS12` |
| `V2_RELEASE_CERT_SHA256` | variable | публичный SHA-256 сертификата |

Отдельный `KEY_PASSWORD` не требуется для текущего PKCS12. Если формат ключа
изменится, сначала меняются документация и workflow отдельным PR. Сами secret
values, приватный ключ и декодированный keystore нельзя печатать в logs,
прикладывать к issue/PR либо передавать агентам и моделям.

Environment разрешает только exact branch `v2`. По явному решению владельца у
него нет required reviewer. Поэтому security boundary строится не на pause,
а на минимальном scope и изоляции jobs:

1. `build-release` checkout’ит `v2`, запускает Gradle без secrets, проверяет
   identity, ABI и size budget, затем отдаёт unsigned APK и проверенный AAB;
2. `sign-release` получает Environment secrets, но не checkout’ит Git и не
   запускает Gradle или repository code;
3. keystore декодируется только в `$RUNNER_TEMP`, имеет mode `0600` и удаляется
   через `trap`;
4. `apksigner` подписывает подготовленный APK, сверяет публичный certificate
   SHA-256, package, обе версии и `debuggable=false`;
5. `jarsigner` подписывает AAB тем же ключом и выполняет strict verification
   с явно доверенным keystore/alias; SHA-256 сертификата проверяется до подписи;
6. payload AAB сравнивается побайтно с проверенным unsigned bundle; допустимы
   только JAR signature metadata, дубликаты ZIP entries запрещены;
7. наружу выгружаются только signed APK/AAB и публичные
   `release-evidence.txt` / `bundle-evidence.txt` с версиями, commit, hash файлов
   и сертификата. Ни keystore, ни пароли в artifact не входят.

Обычные `pull_request` и `push` jobs никогда не получают signing secrets.
Workflow и third-party actions для signing path закреплены полными commit SHA.

Package `com.baodeep.hackerskeyboard` и публичный app-signing certificate
SHA-256 зарегистрированы владельцем в Google Play Console. Сертификат Play
должен оставаться тем же, что проверяется `V2_RELEASE_CERT_SHA256`; отдельный
upload key для будущих AAB не меняет device-side app-signing identity.

## Оптимизация и функциональная безопасность

Release variant использует R8 (`minifyEnabled`) и resource shrinking. Это
компенсирует рост после AndroidX, не возвращая устаревшую Support Library.
Максимальный размер unsigned alpha APK — 3 400 000 байт; gate действует и в
обычном CI, и перед подписью.

Два legacy-механизма требуют явных keep contracts:

- native `JNI_OnLoad` ищет
  `com.baodeep.hackerskeyboard.BinaryDictionary` и методы по точным именам,
  поэтому класс сохраняется ProGuard/R8 rule;
- встроенный `@raw/main` выбирается через `Resources.getIdentifier`, поэтому
  resource keep XML запрещает shrinker удалить словарь.

Debug instrumentation smoke на API 24 и API 37 проверяет application/JNI.
Minified release дополнительно обязан собраться, пройти identity/ABI/size gates
и быть установлен вручную до признания alpha пригодной.

## Выпуск

Этот раздел описывает ручной APK+AAB path. Доставка prerelease через Google
Play вынесена вперёд отдельными S2.22a–c (#80–#82), см.
[Google Play delivery](google-play-delivery.md). S2.22b добавляет подпись AAB;
первый принятый Console upload и автопубликация пока не подтверждены.

1. Merge release change в `v2` только после зелёного CI, Codex review и approval
   владельца.
2. В GitHub Actions открыть `Quality gates` (`sign_release=true`), выбрать `Run workflow`, branch
   `v2`.
3. Убедиться, что сборка и подпись завершились успешно. Скачать artifact
   `hackers-keyboard-v2-<version>-<commit>-<run_attempt>`.
4. Сверить оба evidence files с commit в `v2`; при внешней публикации
   опубликовать SHA-256 APK/AAB и сертификата рядом с файлами. APK предназначен
   для прямой установки, AAB — для Play Console, на телефон его не установить.
5. Проверить свежую установку на поддерживаемой версии Android. Затем собрать
   тестовый APK с большим `versionCode` тем же workflow и проверить update без
   удаления данных/IME settings.

Первое обновление update chain проверяется переходом с `2.0.0-alpha01` /
`2000001` на `2.0.0-alpha02` / `2000002` на OnePlus 13 с Android 16. Alpha02
должна устанавливаться поверх alpha01 без удаления. После обновления проверяются
сохранение настроек, включённое состояние IME, выбор клавиатуры и базовый ввод.

Не следует публиковать обычный debug APK как v2 release: его сертификат не
стабилен между GitHub runners. Нельзя вручную переподписывать опубликованный
APK другим ключом или повторно использовать уменьшенный `versionCode`.

## Тесты подписи AAB

На проектном JDK 21 без Android SDK и без release secrets:

```sh
prek run --all-files --hook-stage manual bundle-signing-tests
```

Тесты извлекают фактический shell block подписи из workflow, создают временный
PKCS12 и проверяют успешную подпись/evidence, удаление временного keystore,
отказ на неверный сертификат, отсутствующий пароль и недопустимую версию.
Дополнительно strict verification должна отвергнуть изменение payload,
добавление неподписанного entry и неверный alias. Тот же prek gate запускается
в `Quality gates` на JDK 21; настоящий owner key используется только после
merge в отдельном `release` job.

[JDK 21 jarsigner: подпись и strict verification](https://docs.oracle.com/en/java/javase/21/docs/specs/man/jarsigner.html).

## Backup и восстановление

Владелец хранит оригинал ключевого материала и пароль вне GitHub как минимум в
двух независимых защищённых местах. GitHub secret является deployment copy, а
не единственным backup. Потеря private key делает дальнейшие обновления
существующей установки невозможными; смена сертификата требует отдельного
исследования Android signing key rotation и release-channel policy.
