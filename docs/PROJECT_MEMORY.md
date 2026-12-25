# VMTIS project memory

Concise durable context for future development sessions and agents. Updated from the user's VMTIS technical specification and clarifications.

## Decisions confirmed by the user

- Repository: `Vibe-Moments-Technologies/VMTIS-Android`.
- Android application ID: `ru.vibemoments.vmtis` (approved; do not change).
- License: GPL-3.0-only is preferred and selected for the project.
- Official Android app sources currently include Krasava and Poisk MIREA. Poisk MIREA feed: `https://vibe-moments-technologies.github.io/poisk-mirea-app/apps-android.json`; it was checked with schemaVersion 1, platform android, and the supported `preview` channel on 2026-12-23.

## Product shape

VMT Insider Store is a lightweight native Android client and public web catalog for VMT Android APK feeds. It is not a public third-party marketplace and does not need a backend, account, analytics, or GitHub credentials on the device. User-added sources are explicit, local-only, and isolated from official sources.

The app has four top-level tabs: `Главная` (official VMT catalog), `Другие` (user-added feeds), `Обновления`, `Другое` (settings/about). Do not merge `Другие` and `Другое`.

## Source of truth and technical constraints

- Existing Krasava feed: `https://raw.githubusercontent.com/Vibe-Moments-Technologies/krasava-app/gh-pages/apps-android.json`. Preserve its contract and backward compatibility; inspect actual contents before claiming compatibility.
- Feed contract: [`VMT-Android-Source-v1.md`](VMT-Android-Source-v1.md). Root requires schemaVersion 1, platform android, and apps. Installation records require packageName, version, positive numeric versionCode, channel (`stable`, `beta`, `preview`), direct HTTPS downloadURL, 64-hex APK SHA-256, and positive size. Optional signingCertificateSha256 is a certificate fingerprint, not APK hash.
- One source plus packageName identifies a subscription. Group channels by packageName within that source. Never combine independent sources by package name or silently switch subscription source/channel.
- Android client: Kotlin, native Android (not KMP in MVP), Compose/Material 3, minSdk 26, approved ID above. Proposed stack includes coroutines/Flow, ViewModel, kotlinx.serialization, OkHttp, DataStore, WorkManager, PackageManager, PackageInstaller.
- Compare installed `longVersionCode` numerically; never compare versionName strings. Unknown channels/schema cannot install.
- Download APK privately and stream it. Check exact size and SHA-256, then inspect actual APK package/version/versionCode/minSdk/signing certificates. Use PackageInstaller and handle consent, cancellation, signature conflicts, insufficient space, and Android background restrictions.
- SHA-256 in the feed detects mismatch/corruption but is not publisher authentication if both feed and APK can be replaced. First install without an independently trusted fingerprint must clearly disclose that trust is unverified and require explicit consent. VMTIS self-update needs a trusted signing certificate fingerprint before release.
- User-added URLs/caches remain local. Restrict HTTPS, reject credentials/private or local hosts and unsafe schemes, and validate every redirect. Do not execute feed data. No external source may replace official VMT package sources or control VMTIS self-update.
- Background checks should be resource-conscious (roughly six-hour WorkManager interval), never a persistent polling service. External APK updates require user intent.
- Web catalog is static GitHub Pages backed by a hand-maintained catalog of approved source URLs. Do not add a feed merely because a repository exists.

## MVP boundaries and acceptance evidence

In MVP: signed single APKs only; no AAB/splits/APKS/XAPK, public third-party listings, IPA installation, private-feed auth, or guaranteed silent installation. Stable/Beta/Dev channel management, explicit user feed preview/add/remove, offline cache, install/update, self-update, CI/web catalog, and source contract documentation are in scope.

Treat the spec's Android checks as device-level acceptance: clean install, first install, same-signature update preserving data, refusal path, signature/downgrade conflict, VMTIS self-update with consecutive signed builds, offline/cancel/low-storage, and external-feed isolation. Mock PackageInstaller calls do not prove Android installation. Document SDK/device/signing limits precisely.

## Working note

The initial repository was empty when first inspected. Some local shell invocations then failed with an environment process-helper error, so previous starter files and remote state may not have been verified. Re-check the working tree and Git remote before modifying or pushing. Never describe a build or remote operation as successful without a completed command result.
