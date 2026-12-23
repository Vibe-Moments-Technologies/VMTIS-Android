# VMT Insider Store

Нативный Android-клиент для установки и обновления Android-приложений Vibe Moments Technologies и явно добавленных пользователем совместимых источников.

## Состояние

Проект находится в начальной разработке. Подключён только проверенный по ТЗ источник «Красава!». Остальные приложения добавляются в `catalog.json` после появления и проверки их Android-фида. Утверждённый application ID: `ru.vibemoments.vmtis`.

## Стек и параметры сборки

Kotlin, Jetpack Compose, Material 3, Gradle Kotlin DSL. Параметры приложения:

| Параметр | Значение |
| --- | --- |
| applicationId | `ru.vibemoments.vmtis` |
| minSdk | 26 (Android 8) |
| compileSdk / targetSdk | 35 |
| JDK | 17 |
| Gradle | 8.11.1 |
| Версия приложения | `version.properties` |

Изменяйте `VERSION_NAME` для отображаемой версии и увеличивайте `VERSION_CODE` при каждой публикации. `VERSION_CODE` должен монотонно расти и не сбрасываться.

### Локальная сборка на Windows

1. Установите JDK 17 и Android SDK Platform 35 через Android Studio SDK Manager.
2. Откройте корень проекта в Android Studio либо используйте Gradle 8.11.1.
3. Соберите APK:

```powershell
gradle --no-daemon assembleDebug
```

APK появится в `app/build/outputs/apk/debug/app-debug.apk`. Укажите путь к SDK локально в `local.properties`; файл игнорируется Git.

## GitHub Actions

Workflow `.github/workflows/android.yml` запускается для pull request в `main`, push в `main` и вручную через **Actions → Android CI → Run workflow**. Он устанавливает JDK 17, Gradle 8.11.1 и Android SDK 35, затем собирает debug APK. Готовый APK прикладывается к запуску Actions как артефакт `vmtis-debug-apk` на 14 дней.

Чтобы включить проверку pull request и защиту `main`, в **Settings → Branches** создайте ruleset для `main` и потребуйте успешный job `build`. GitHub Pages публикует содержимое `web/` отдельным workflow `pages.yml`; в **Settings → Pages → Build and deployment** выберите **GitHub Actions**. Для публикации workflow нужны Pages и Actions в настройках репозитория.

Workflow сейчас собирает debug APK и не публикует релиз. Для подписанного релиза понадобятся отдельный защищённый keystore и GitHub Actions secrets; не коммитьте ключи, пароли или release APK. Перед добавлением release workflow надо закрепить отпечаток сертификата и проверить обновление на Android-устройстве.

## Источники и безопасность

Официальные источники хранятся в `web/catalog.json`. Формат Android-фида описан в [`docs/VMT-Android-Source-v1.md`](docs/VMT-Android-Source-v1.md). Перед установкой клиент обязан сверять размер, SHA-256 и фактические метаданные APK, а установку выполнять через Android PackageInstaller. Хеш из того же фида не считается независимым подтверждением издателя.

Пользовательские источники должны храниться локально и оставаться отделёнными от официального каталога. Неизвестные схемы и неподдерживаемые каналы не устанавливаются.

## Лицензия

GPL-3.0-only. Полный текст см. в [`LICENSE`](LICENSE).
