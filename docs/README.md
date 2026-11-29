# Hacker's Keyboard v2

Эта папка содержит план модернизации Hacker's Keyboard для актуального Android
без потери функциональности. Рабочая ветка программы — `v2`; `master` остаётся
контрольной точкой версии 1.x.

## Документы

- [Архитектура](architecture.md) — состав проекта, границы подсистем и основные
  технические риски.
- [План модернизации](modernization-plan.md) — цели, этапы 1–4, критерии
  завершения и последовательность релизов.
- [Стратегия тестирования](testing-strategy.md) — функциональная матрица и
  обязательные проверки для IME.
- [Gradle wrapper](gradle-wrapper.md) — версия, checksums, provenance и CI
  validation.
- [Android build toolchain](android-build-toolchain.md) — матрица JDK, Gradle,
  AGP и проверка разрешения plugin.
- [Android lint](android-lint.md) — обязательный локальный/CI gate, legacy
  baseline и классификация накопленного долга.
- [Manifest components](manifest-components.md) — минимальная политика
  `android:exported`, IME permission и автоматические regression checks.
- [Notification compatibility](notification-compatibility.md) — immutable
  intents, прямое открытие настроек и private runtime receivers.
- [Dictionary visibility](dictionary-visibility.md) — узкие package queries,
  сохранение старых протоколов и проверки manifest в APK/AAB.
- [Голосовой ввод](voice-input.md) — provider-neutral voice-IME и поэтапная
  замена legacy JAR без потери запасного recognizer route.
- [Миграция на AndroidX](androidx-migration.md) — инвентаризация Support
  Library, границы S2.02/S2.03 и обязательные regression checks.
- [Контракт хранения настроек](settings-contract.md) — зафиксированные keys,
  типы, defaults и автоматический guard миграции settings UI.
- [Подпись и выпуск v2](release-signing.md) — стабильная update chain,
  изоляция ключа, ручной workflow и проверка готового APK.
- [Доставка через Google Play](google-play-delivery.md) — приоритетный путь
  AAB → Internal testing → автоматические обновления после зелёного CI.
- [Target 36 bootstrap](target-36-bootstrap.md) — прямое повышение API для Play,
  16 KB gates и минимальные runtime fixes перед Internal testing.
- [Настройка окружения](developer-setup.md) — JDK 21, `JAVA_HOME` и локальные
  проверки.
- [Архив сравнения сторонних репозиториев](fork-research.md) — исторические
  findings и provenance; не обязательный этап разработки.
- [Архив сторонних issues и PR](upstream-research.md) — исторический срез,
  не действующий backlog и не обязательный поиск перед задачами или релизами.
- [Процесс разработки](development-process.md) — GitHub issues, PR, `prek`, CI,
  обязательные ревью и правила merge.
- [Лицензирование](licensing.md) — Apache-2.0, сохранение исходных copyright и
  attribution notices, provenance форков и требования к релизам.
- [Карта задач](work-breakdown.md) — milestones, epic issues и мелкие задачи
  каждого этапа.
- `adr/` — будущие Architecture Decision Records для необратимых решений.

- [Privacy behavior](privacy.md) — ограничения диагностики, обучения и внешних
  сервисов, Android vitals и release acceptance.
- [Privacy policy](privacy-policy.md) — опубликованный текст политики и
  границы проверки приложения.

## Целевое состояние v2

- воспроизводимая сборка на JDK 21 с Gradle wrapper;
- `compileSdk` и `targetSdk` 37;
- публикационная совместимость с требованиями Google Play 2026;
- AndroidX вместо старой Support Library;
- исправная работа на Android 7–17 при `minSdk 24` согласно ADR-0001;
- сохранение раскладок, compose/dead keys, модификаторов, popup-клавиш,
  словарей, подсказок и терминальных сценариев;
- тесты, позволяющие постепенно улучшать архитектуру и внедрять Kotlin.

## Правило принятия решений

Сначала обеспечивается измеримая функциональная совместимость, затем проводится
рефакторинг. Сам факт использования нового языка или UI toolkit не считается
улучшением, если он не снижает стоимость сопровождения либо не устраняет
конкретную проблему.

## Основная ветка

`v2` является основной интеграционной веткой проекта. Все рабочие ветки
создаются от актуальной `v2`, все PR направляются в `v2`. Ветка `master`
сохраняется как историческая база v1 и не используется для новой разработки.

Актуальность внешних требований в этих документах зафиксирована на 10 августа
2026 года. Перед публикацией нужно повторно проверить официальные требования
Android и Google Play.
