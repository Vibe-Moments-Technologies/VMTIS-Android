# VMTIS agent instructions

## Project truth

- Treat `docs/PROJECT_MEMORY.md` as the concise project contract and `docs/VMT-Android-Source-v1.md` as the source-feed contract. Read them before taking a task.
- The user's approved Android application ID is `ru.vibemoments.vmtis`.
- License choice is GPL-3.0-only. The only approved official app source so far is Krasava's Android feed at `https://raw.githubusercontent.com/Vibe-Moments-Technologies/krasava-app/gh-pages/apps-android.json`.
- Poisk MIREA is being rebuilt. Do not list it until a real compatible Android feed exists and has been inspected. Do not invent other sources.
- The full original specification was supplied outside the repository. Its requirements are summarized in `docs/PROJECT_MEMORY.md`; if a detail matters and is absent there, ask the coordinator to provide or import the relevant source text.

## Multi-agent work

- The coordinating agent assigns each worker one bounded deliverable and one primary ownership area from `docs/AGENT_WORKFLOW.md`.
- Before editing, each worker reports its intended files and public interfaces. Do not have two workers edit the same file at once. Coordinate shared model/API changes first, then assign dependent work.
- Keep commits and changes within the assigned area. Do not rename package IDs, change feed semantics, or broaden MVP scope without coordinator approval.
- The coordinator integrates work, resolves conflicts, reviews security-sensitive changes, and owns final acceptance. Workers must report changed files, behavior, checks performed, and blockers. Do not state that something was tested unless the check actually ran.
- Never push, publish a release, consume signing secrets, or change GitHub settings as part of an agent task unless the user specifically authorizes that external action.

## Product and safety rules

- Official VMT sources and user-added sources stay separate. User source URLs and cache remain local; they never modify the official catalog or get uploaded by the app.
- Treat feeds as untrusted data. Do not execute HTML or scripts from feeds. Require HTTPS, validate redirects and bounded responses, and reject malformed schemas and unsafe URLs.
- Before installing an APK, verify byte length, SHA-256, actual package name/version/versionCode/minSdk/signing certificate, then hand installation to Android PackageInstaller. A hash in the same feed does not independently prove publisher identity.
- Never bypass Android signature checks, downgrade protection, installation consent, TLS validation, or background activity restrictions. External APK installation requires explicit user intent.
- Do not claim silent installation, signature trust, cross-device visual fidelity, or successful release publication without direct evidence.
- Preserve the current real `apps-android.json` compatibility. Ignore unknown fields, reject unsupported schema versions, and isolate invalid records/sources.
- Keep UI aligned with the actual Android app Krasava reference. Do not invent design details if the reference cannot be inspected; record the limitation.

## Development discipline

- Prefer small, reviewable changes and existing dependencies. Avoid needless modules and frameworks.
- Keep credentials, signing keys, tokens, and user data out of source, logs, artifacts, and memory notes.
- Follow the repository's build instructions. If Android SDK, signing key, network, or device access is missing, complete independent work and report exactly what remains unverified.
- The coordinator decides which checks to run for each task. A check is evidence only when its command completes successfully.
