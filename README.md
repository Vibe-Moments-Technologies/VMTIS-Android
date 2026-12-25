# VMT Insider Store

Нативный Android-клиент для установки и обновления Android-приложений Vibe Moments Technologies и явно добавленных пользователем совместимых источников.

## Состояние

Реализован MVP: официальный каталог «Красава!», пользовательские HTTPS-источники, проверка APK перед установкой, установка через Android PackageInstaller и фоновые проверки обновлений. Остальные официальные приложения добавляются в `web/catalog.json` после появления и проверки их Android-фида. Утверждённый application ID: `ru.vibemoments.vmtis`.

## Стек и параметры сборки

Kotlin, Jetpack Compose, Material 3, Gradle Kotlin DSL (wrapper 8.11.1). Параметры приложения:

| Параметр | Значение |
| --- | --- |
| applicationId | `ru.vibemoments.vmtis` |
| minSdk | 26 (Android 8) |
| compileSdk / targetSdk | 35 |
| JDK | 17 |
| Версия приложения | `version.properties` |

Изменяйте `VERSION_NAME` для отображаемой версии и увеличивайте `VERSION_CODE` при каждой публикации. `VERSION_CODE` должен монотонно расти и не сбрасываться.

### Локальная сборка на Windows

1. Установите JDK 17 и Android SDK Platform 35 + build-tools 35.0.0 через Android Studio SDK Manager или `sdkmanager`.
2. Укажите путь к SDK в `local.properties` (игнорируется Git): `sdk.dir=E:\Android\Sdk`.
3. Соберите APK:

```powershell
.\gradlew.bat --no-daemon assembleDebug
```

APK появится в `app/build/outputs/apk/debug/app-debug.apk`.

### Локальный Android Emulator

Windows-настройка хранит SDK, AVD и Gradle cache на `D:\Android`. Переменные пользователя: `ANDROID_HOME`, `ANDROID_SDK_ROOT`, `ANDROID_USER_HOME`, `ANDROID_EMULATOR_HOME`, `ANDROID_AVD_HOME`, `GRADLE_USER_HOME`, `JAVA_HOME`; `android`, `adb`, `emulator` и build-tools добавлены в PATH.

Создан AVD `VMTIS_Pixel_8_API_37`: Pixel 8, Google APIs, Android 17/API 37.2 stable, x86_64, 4 ядра, 6 GB RAM, automatic GPU, быстрый запуск со snapshots. Это обычный образ Google APIs без Play Store и без root.

```powershell
.\tools\avd-start.ps1                 # окно эмулятора
.\tools\avd-start.ps1 -Headless       # без окна
.\tools\vmtis-device-check.ps1         # собрать, установить, запустить, снять 4 вкладки
adb devices
adb logcat
```

Скриншоты четырёх вкладок и XML дерева интерфейса сохраняются в `.refs/screenshots/`; эта папка исключена из Git. Android CLI доступен как `android`; пользовательский launcher добавляет `--no-metrics` ко всем командам. Его SDK-агентный skill установлен через `android init`.

Для Android Emulator подтверждена доступность WHPX (`emulator -accel-check`). Если QEMU не стартует, установите/восстановите официальный Microsoft Visual C++ Redistributable x64 и проверьте запреты запуска в endpoint security. Не отключайте WHPX, Hyper-V или защитные функции ради запуска.

## GitHub Actions

Workflow `.github/workflows/android.yml` запускается для pull request в `main`, push в `main` и вручную через **Actions → Android CI → Run workflow**. Он устанавливает JDK 17, Android SDK 35, собирает debug APK через Gradle wrapper и прикладывает его как артефакт `vmtis-debug-apk` на 14 дней.

Workflow сейчас собирает debug APK и не публикует релиз. Для подписанного релиза понадобятся отдельный защищённый keystore и GitHub Actions secrets; не коммитьте ключи, пароли или release APK. Перед добавлением release workflow надо закрепить отпечаток сертификата и проверить обновление на Android-устройстве.

## Источники и безопасность

Официальные источники хранятся в `web/catalog.json` и в резервном списке приложения. Формат Android-фида описан в [`docs/VMT-Android-Source-v1.md`](docs/VMT-Android-Source-v1.md).

- Разрешены только HTTPS-ссылки без учётных данных; каждый редирект проверяется отдельно; пользовательские URL не могут указывать на локальные/приватные хосты.
- Перед установкой проверяются размер, SHA-256, фактические packageName/version/versionCode/minSdk и (если заявлен) отпечаток сертификата подписанта. Установку выполняет Android PackageInstaller с обычными проверками согласия, подписи и защиты от отката.
- SHA-256 из фида не считается независимым подтверждением издателя. При первой установке без независимо доверенного отпечатка показывается явное предупреждение и требуется согласие пользователя.
- Пользовательские источники, настройки и кеш хранятся локально и не меняют официальный каталог. Неизвестные схемы и неподдерживаемые каналы не устанавливаются.
- Фоновые проверки обновлений выполняются WorkManager с интервалом не менее 6 часов; установка внешних APK всегда требует действия пользователя.

## Непроверенное в этой среде

Сборка debug APK и проверка манифеста через `aapt` выполнялись локально. Устройственные проверки (реальная установка/отказ, конфликт подписи, обновление с сохранением данных, работа PackageInstaller, уведомления и офлайн-поведение на устройстве), а также подписанный релиз и публикация GitHub Pages не выполнялись.

## Лицензия

GPL-3.0-only. Полный текст см. в [`LICENSE`](LICENSE).
