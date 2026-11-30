# Доставка alpha-версий через Google Play

По решению владельца от 14 сентября 2026 года S2.22 вынесен вперёд: получение
обновлений через Play нужно во время модернизации, а не только после неё.
Tracking issue: [#79](https://github.com/adeepn/hackerskeyboard/issues/79).
Целевой канал — **Internal testing**. Публичный production rollout остаётся
отдельным решением после compatibility checks.

## Порядок выполнения

| Шаг | Результат | Зависимость |
|---|---|---|
| [S2.22a / #80](https://github.com/adeepn/hackerskeyboard/issues/80) | CI собирает и проверяет unsigned release AAB; артефакт доступен для следующего шага | Текущий toolchain; выполняется сразу после S2.04 |
| [S2.22b / #81](https://github.com/adeepn/hackerskeyboard/issues/81) | Первый подписанный AAB принят Play, владелец включён в internal testers, проверено обновление установленного APK | S2.22a, настройка Console и устранение фактических upload blockers |
| [S2.22c / #82](https://github.com/adeepn/hackerskeyboard/issues/82) | После merge и зелёного CI версия автоматически публикуется в internal | Подтверждённый первый выпуск и Play API access |

Нумерация S2.05–S2.21 сохраняется. Эти compatibility tasks продолжаются после
подготовки доставки; выявленные Play blockers получают приоритет. Не требуется
ждать всех фич этапа 4 или целевого API 37, чтобы начать настройку канала.

## Что уже есть и что ещё не подтверждено

Есть owner-signed APK, стабильный package `com.baodeep.hackerskeyboard`,
GitHub Environment `release` и CI на `ubuntu-latest`. Последний APK от
21 августа: commit `d9f33ce`, версия `2.0.0-alpha03`, код `2000003`.
Две разные сборки использовали этот код; для Play так делать нельзя.
Первый новый выпуск должен иметь код выше `2000003` и всех ранее загруженных
в Console кодов. Повторная сборка не должна создавать коллизию версий.

Владелец сообщил о регистрации package и сертификата. Это не доказательство
завершённой настройки **Play App Signing**, API access или первого выпуска.
На 14 сентября в проверенных repository/release GitHub settings нет настроек
Play API. Первая загрузка и автоматическая доставка ещё не проверены.

20 сентября владелец сообщил результат загрузки alpha04 / `2000004`: Console
блокирует публикацию из-за `targetSdk 26`, требуется минимум 36. Подпись не
является причиной отказа. Это подтверждённый blocker #81; автодоставка #82
ждёт compatibility migration до target 36 и первого принятого выпуска.
Дополнительно Console запрашивает декларацию Advertising ID. В проверенных
исходниках/зависимостях Advertising ID не используется; в декларации выбирается
«Нет», разрешение `AD_ID` не добавляется.

Alpha04 имела `targetSdk 26`. Приоритетный кандидат alpha05 / `2000005` в #95
поднимает target сразу до 36; compile 37 и min 24 сохраняются. Полная voice,
vibration/locale/PackageManager модернизация больше не является предварительным
условием — только выявленные runtime/upload blockers. Общая политика Google с 31 августа 2026 требует API
36+ для новых приложений и обновлений. В проверенных официальных документах не
найдено явного исключения для обычного Internal testing. Возможность загрузки
нашего bundle проверена в Console: публикация alpha04 отклонена; результат
сохранён в #81.
Следующая загрузка — только после merge #95, зелёных gates и отдельного запуска
подписи из `v2`. Успешная сборка alpha05 не является подтверждением Play acceptance.
Не поднимать target ради загрузки без runtime tests; если Play отклонит bundle,
нужные compatibility tasks становятся условием запуска канала.
[Требования target API](https://support.google.com/googleplay/android-developer/answer/11926878).

## AAB в CI и локально

В S2.22a обычный `Quality gates` job создаёт unsigned AAB после APK checks,
проверяет его и сохраняет отдельный artifact
`hackers-keyboard-unsigned-aab-<sha>` на 14 дней. PR artifact относится к
проверяемому GitHub merge SHA. Для выпуска используется только проверенный
commit `v2`. Unsigned AAB нельзя установить на телефон или считать готовым
публикационным артефактом.

При установленном Android SDK и проектном JDK 21:

```sh
prek run --all-files
prek run --all-files --hook-stage manual release-bundle
```

Вторая команда вызывает `bash scripts/build-release-bundle.sh`: Gradle
`:app:bundleRelease`, затем `scripts/verify-release-bundle.py`. Проверяются:

- структура bundle официальным `bundletool validate`;
- package, versionCode/versionName из `gradle.properties`, min/target из Gradle;
- release `debuggable=false` и наличие application;
- четыре native ABI с ELF `libjni_pckeyboard.so`;
- целостность ZIP и SHA-256 артефакта.

`bundletool` 1.18.3 загружается из официального `google/bundletool` release и
проверяется по опубликованному asset digest
`a099cfa1543f55593bc2ed16a70a7c67fe54b1747bb7301f37fdfd6d91028e29`
перед запуском. Кеш: `.gradle/bundletool/`. Можно указать заранее загруженный
JAR через `--bundletool`; SHA-256 проверяется и для него. Offline verifier tests
входят в обычный `prek`, загрузка JAR и Android build — только в manual gate/CI.
Это проверка сборки, не подтверждение Play acceptance, 16 KB совместимости или
поведения APK splits. Эти проверки входят в последующие шаги.

## Однократная настройка владельцем

В #81 фиксируем результаты следующих действий в Play Console:

1. Проверить app record и настройку Play App Signing. Device-side app signing
   certificate должен совпасть с текущим owner APK:
   `379073484D33DCDB34A2E67766A6A2836790071991DD2B65ADDF315447B2B50D`.
   Отдельный upload key допустим; он не заменяет ключ, которым Play подписывает
   APK для телефона. Смена device-side key не входит в этот план.
2. Загрузить первый signed AAB и завершить требуемые Console шаги. API Edits
   работает с уже заведённым приложением; первичная загрузка выполняется через
   Console. Возможный review Google не считается мгновенным или обходным.
3. Создать список internal testers с аккаунтом владельца, открыть opt-in link и
   включить автообновления в Play Store. Проверить update поверх установленной
   alpha03, сохранность настроек и состояния IME.
4. В #82 включить Google Play Developer API в Google Cloud и предоставить
   сервисному аккаунту права только на наше приложение и тестовые релизы.
   Предпочтительный доступ GitHub — OIDC / Workload Identity Federation; точные
   настройки и permission names будут проверены в implementation PR. Приватные
   credentials не передаются в чат; настройка производится в Cloud/GitHub.

AAB подписывается `jarsigner`, а не `apksigner`. Подпись остаётся отдельной
стадией после сборки: signing/API credentials не попадают в Gradle или PR jobs.
S2.22b расширяет `Quality gates` (`sign_release=true`): один запуск из `v2` создаёт APK и AAB
с одинаковой версией; первый кандидат — alpha04 / `2000004`. Артефакт
`hackers-keyboard-v2-<version>-<commit>-<run_attempt>` содержит оба файла и evidence подписи.
Bundle проходит проверку до подписи, strict signature verification и сравнение
payload после неё. Запуск workflow не публикует ничего в Play автоматически.
Для первой загрузки нужно распаковать artifact ZIP и выбрать `.aab`, не APK и
не ZIP. После загрузки сохранить фактические Console errors/acceptance в #81.
[Bundletool и подпись AAB](https://developer.android.com/tools/bundletool),
[начальная настройка API](https://developers.google.com/android-publisher/getting_started),
[границы Edits API](https://developers.google.com/android-publisher/edits).

## Автоматическая доставка после bootstrap

Целевая последовательность: approved PR → merge в `v2` → зелёные CI/security
checks того же commit → release AAB → отдельная подпись → публикация `internal`
→ обновление через Play Store. Повторное ручное создание release не требуется.
Расписание установки зависит от Play и настроек телефона.

Workflow должен проверять origin repository, событие `push`, ветку `v2` и SHA;
события от PR/fork не дают доступа к публикации. Deploy jobs сериализуются,
устаревшие запуски пропускаются. Нумерация строго возрастает, повторный запуск
обрабатывается без повторного использования кода для другого bundle. Evidence
связывает commit, CI run, versionCode, SHA-256 AAB и результат Play API.
Upload без опубликованного track release не считается доставкой пользователю.
Production track автоматически не обновляется.

Готовность #79 подтверждается двумя последовательными обновлениями через Play
после однократного opt-in владельца. До этого не отмечаем доставку выполненной.
[Internal testing и обновления](https://support.google.com/googleplay/android-developer/answer/9845334).

### Подключение GitHub Actions к Internal testing (#82)

Убедитесь, что в Play Console есть завершённый внутренний выпуск и телефон
получает его через однократный opt-in. Запишите наибольший загруженный
versionCode во всех треках и на устройствах тестеров. В Cloud Shell нужного
проекта выполните команды ниже под учётной записью администратора IAM.
Значение PROJECT берётся из выбранного в Cloud Shell проекта.

```bash
set -eu
PROJECT=$(gcloud config get-value project)
NUMBER=$(gcloud projects describe "$PROJECT" --format='value(projectNumber)')
SA="hkk-internal@${PROJECT}.iam.gserviceaccount.com"
POOL=hkk-github
PROVIDER=github-v2
gcloud services enable androidpublisher.googleapis.com iam.googleapis.com \
  iamcredentials.googleapis.com sts.googleapis.com --project="$PROJECT"
gcloud iam service-accounts create hkk-internal --project="$PROJECT"
gcloud iam workload-identity-pools create "$POOL" --location=global \
  --project="$PROJECT" --display-name="Keyboard internal testing"
gcloud iam workload-identity-pools providers create-oidc "$PROVIDER" \
  --project="$PROJECT" --location=global --workload-identity-pool="$POOL" \
  --display-name="GitHub v2 internal releases" \
  --issuer-uri=https://token.actions.githubusercontent.com \
  --attribute-mapping="google.subject=assertion.sub,attribute.repository_id=assertion.repository_id" \
  --attribute-condition="assertion.repository_owner_id=='64684523' && assertion.repository_id=='985195897' && assertion.ref=='refs/heads/v2' && assertion.event_name=='push' && assertion.environment=='play-internal' && assertion.workflow_ref=='adeepn/hackerskeyboard/.github/workflows/quality.yml@refs/heads/v2' && assertion.job_workflow_ref=='adeepn/hackerskeyboard/.github/workflows/release.yml@refs/heads/v2'"
gcloud iam service-accounts add-iam-policy-binding "$SA" --project="$PROJECT" \
  --role=roles/iam.workloadIdentityUser \
  --member="principalSet://iam.googleapis.com/projects/$NUMBER/locations/global/workloadIdentityPools/$POOL/attribute.repository_id/985195897"
echo "PLAY_WIF_PROVIDER=projects/$NUMBER/locations/global/workloadIdentityPools/$POOL/providers/$PROVIDER"
echo "PLAY_SERVICE_ACCOUNT=$SA"
```

Если пул или аккаунт уже существуют, проверьте их привязки перед повторным
использованием. В Play Console → Users and permissions пригласите email сервисного
аккаунта. Выберите только `com.baodeep.hackerskeyboard` и права приложения
**View app information (read-only)** и **Release apps to testing tracks**.
Настройку тестеров выполняет владелец. [Права Play Console](https://support.google.com/googleplay/android-developer/answer/9844686).

В GitHub Environment `play-internal` разрешите deployment из `v2` и запишите
две напечатанные переменные. В переменную **репозитория** `PLAY_VERSION_BASE`
однократно запишите максимум из 2000007, установленного и загруженных кодов.
К этой базе прибавляется расстояние от коммита слияния #108 по первой родительской
линии `v2`. Номер в имени alpha-выпуска увеличивается на ту же величину, что и versionCode
относительно значений в gradle.properties. Не меняйте базу между попытками. Ручная сборка по-прежнему использует
номер из gradle.properties. Для следующего ручного выпуска сверьте его номер
со всеми уже выделенными автоматическими номерами.

Включите repository variable `PLAY_INTERNAL_ENABLED=true` после настройки.
Следующий push в `v2` запускает публикацию после всех пяти групп CI и четырёх
анализов CodeQL. При ошибке API повторите failed jobs исходного push-run:
publisher читает подписанный artifact по ID, сверяет SHA-256, состояние трека
и актуальность ветки. Полный перезапуск сохраняет отдельный signed artifact.
Если Play уже подтвердил тот же SHA и код, workflow сохраняет хеш фактически
опубликованного bundle. При конкурирующем изменении Console или незавершённом
review Google проверьте состояние в Console и повторите failed jobs.

В evidence `play-result.json` сохраняются SHA, номер CI run, artifact ID кандидата,
versionCode, хеши и результат проверки состояния трека. Имя выпуска в Console
содержит SHA. Для этого приложения publisher использует трек `internal`. Запрос
к `edits.tracks.get` с именем `qa` вернул HTTP 404.
Завершение #82 требует двух обновлений на телефоне тестера с фиксацией кодов.
[Треки Google Play](https://developers.google.com/android-publisher/tracks),
[транзакции Edits](https://developers.google.com/android-publisher/edits),
[OIDC для CI](https://cloud.google.com/iam/docs/workload-identity-federation-with-deployment-pipelines).
