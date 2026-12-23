# Parallel agent workflow

Use this workflow when the coordinator explicitly delegates bounded tasks to multiple agents. Do not spawn a worker just to do work that should remain a single coordinated change.

## Suggested ownership areas

| Workstream | Primary ownership | Scope |
| --- | --- | --- |
| App shell and visual design | `app/src/main/.../ui/`, themes, navigation | Four tabs, settings/about, Krasava design audit. No feed parsing or install code. |
| Feed and catalog | `app/src/main/.../catalog/`, source models, feed fixtures | Parse v1, validate records, official catalog and cache contracts. No UI or PackageInstaller. |
| User sources | `app/src/main/.../sources/`, DataStore | Add/preview/rename/remove, local persistence, URL normalization, source conflicts. Depends on catalog interfaces. |
| APK install and package state | `app/src/main/.../install/`, PackageManager integration | Download, integrity checks, signature identity, PackageInstaller and status recovery. Owns security review notes. |
| Updates and background work | `app/src/main/.../updates/`, WorkManager | Channel subscriptions, update queue and notifications; depends on catalog and installer interfaces. |
| CI and web | `.github/workflows/`, `tools/`, `web/` | Build/publish, generated catalog/feed artifacts, static site. No Android app code. |
| Integration and acceptance | Coordinator | Shared contracts, merge conflict handling, review, environment verification and release readiness. |

The paths above are ownership proposals; if actual project layout differs, coordinator updates the map before assigning work. Avoid overlapping file edits. A task may have one primary owner and one reviewer; the reviewer should not edit the same files during implementation.

## Assignment format

Every delegated task should state:

1. Goal and acceptance criteria.
2. Exact allowed files/directories and files explicitly out of scope.
3. Interfaces or data contracts to use; any shared interface change needs coordinator agreement first.
4. Required checks and what evidence counts.
5. Whether the worker may commit. Default: no commit, push, publish, or secret access.

## Handoff format

Return:

- Summary of behavior changed.
- Files changed.
- Commands actually run and their results; distinguish compile, unit, lint, device, CI, and visual checks.
- Known limitations, unresolved questions, or integration assumptions.
- Any contract changes that require dependent work.

## Integration sequence

1. Coordinator confirms repository state and assignment boundaries.
2. Agree shared model/API contracts before concurrent implementation.
3. Parallelize only independent workstreams.
4. Coordinator reviews diffs and security-sensitive changes; resolve shared-file conflicts centrally.
5. Integrate and run the checks available in this environment.
6. Report device, signing, remote CI, or publication checks as unverified unless directly observed.
