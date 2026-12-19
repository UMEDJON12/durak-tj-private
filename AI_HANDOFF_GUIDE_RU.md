# Игра дурака 🇹🇯 (`tj.durak.game`) — Руководство для продолжения разработки (AI Handoff Guide)

## 1. Общие сведения о проекте
- **Отображаемое название (`app_name`)**:
  - `ru`: `Игра дурака 🇹🇯`
  - `tg`: `Бозии дурак 🇹🇯`
  - `en`: `Durak Game 🇹🇯`
- **Package / `applicationId`**: `tj.durak.game` (неизменен с v1.0.0)
- **Текущая версия**: `versionName = "1.2.0"`, `versionCode = 3`
- **Минимальный SDK**: Android 8.0 (API 26)
- **Целевой / Compile SDK**: Android 15 (API 35)
- **Стек**: Kotlin 2.0.21, AGP 8.7.3, Gradle 8.9, AndroidX + Material 3 Views (ViewBinding), Coroutines, Gson, JUnit 4.
- **Приватность**: 100% офлайн (`INTERNET` отсутствует), без рекламы, аналитики и `AccessibilityService`.

## 2. Что нового в версии 1.2.0
1. **Новое отображаемое название с флагом Таджикистана**: `Игра дурака 🇹🇯` (`ru`), `Бозии дурак 🇹🇯` (`tg`), `Durak Game 🇹🇯` (`en`) с полным сохранением `applicationId = "tj.durak.game"` и release-ключа подписи.
2. **Умная сортировка руки (`PrefsManager.playableCardsFirst = true`, `DurakEngine.sortHandSmart`)**:
   - Когда ход переходит к игроку и допустимые карты (`playableCards`) составляют непустое подмножество руки, они выносятся в самое начало (сначала некозырные по возрастанию, затем козырные), а остальные карты группируются по выбранному `HandSortMode` (в `BY_RANK` одинаковые номиналы всегда строго рядом).
   - `GameActivity` автоматически прокручивает ленту руки `handScroll` в начало (`scrollTo(0, 0)`) при обновлении списка подходящих карт.
3. **Стиль названий мастей для русского языка (`RussianSuitStyle`: `CLASSIC` / `FOLK`)**:
   - В `assets/voice/ru_alt/` добавлены 42 OGG-файла разговорного стиля (без сжатия `noCompress += listOf("ogg")`).
   - В `CardSpeechFormatter` и `VoiceOverManager` при русском языке и стиле `FOLK` синхронно используются «пики, сердце, кирпич, крест» (для карт — «Шестёрка пик», «Шестёрка сердце», «Дама кирпич», «Туз крест», с автоматическим резервом на `voice/ru/` для общих событий и пик).

## 3. Ключ цифровой подписи (Release Keystore)
Тот же ключ, что в v1.0.0 и v1.1.0 (обновление устанавливается поверх без удаления):
- **Файл ключа**: `signing/durak-tj-release.jks` (PKCS12, RSA 2048, SHA-256: `21:5C:EF:4A:28:A5:FE:AF:FA:25:83:8C:2A:E3:61:62:28:F2:73:B8:CA:71:80:7D:D1:25:F4:5C:16:70:70:00`)
- **Конфигурация**: `signing/keystore.properties`
- **Alias**: `duraktj`
- **Store Password / Key Password**: `DurakTJ#2026Release`

## 4. Локальная сборка и тестирование
```bash
chmod +x gradlew build-release-local.sh
./build-release-local.sh
```
Скрипт прогоняет все модульные тесты (`DurakEngineTest`) и собирает подписанный `Durak-TJ-1.2.0.apk`.
