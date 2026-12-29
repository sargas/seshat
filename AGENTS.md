# Seshat — Agent Instructions

Focused rules for working in this repo. See [`README.md`](./README.md) for the product overview, setup, CI summary, and the **Backlog**. When in doubt, the code, `ArchitectureKonsistTest`, `config/detekt/detekt.yml`, `firestore.rules`, and `.github/workflows/` are the source of truth.

## Non-Negotiables

- **No secrets or real data, ever.** No API keys, credentials, `google-services.json`, `.env`, keystores, or real personal data. Tests, screenshots, and CI use synthetic placeholders (`Example User`, `example@example.com`, `alice_uid_123`).
- **Privacy by default (strict GDPR/ePrivacy/CCPA reading).** No analytics, ads, or trackers. Any non-essential collection (e.g. Crashlytics) defaults **off**, requires explicit per-device opt-in stored outside backups, treats undecided users as opted out, never uploads pre-consent data, and is as easy to withdraw. Never log task text, UIDs, or emails in diagnostics; report only via the `DiagnosticReporter` port.
- **New synced user data → update all three lifecycle surfaces in the same change:**
  1. Export — Android (`FirestoreTaskRepository.fetchJournalExportData`, `BuildJournalExportUseCase`, `JsonJournalExportSerializer`) and Web (`hosting/public/firebase-web.js`, `journal-export-format.js` + its test).
  2. Deletion — Android (`FirestoreTaskRepository.deleteAllUserData`) and Web (`hosting/public/firebase-web.js`, `delete-account.js`).
  3. Disclosure — `hosting/public/privacy.html` (and `export.html` / `delete-account.html` if categories change).

## Architecture (Decoupled MVI + Ports & Adapters, enforced by Konsist & Detekt)

Package root: `app/src/main/java/net/neoturbine/seshat/`

- `domain` — pure Kotlin only (`kotlin.*`, `java.time.*`, `kotlinx.coroutines.*`): models, ports, use cases.
- `data` — adapters implementing domain ports; depends only on `domain`. Firestore DTOs/payload builders live in `data.remote`.
- `presentation` — Compose MVI; depends only on `domain` and `ui.theme`. `presentation.components` are stateless (no `ViewModel` params).
- `widget` — depends only on `domain`.
- `app` — the only composition root (`SeshatContainer`, one `viewModelFactory` per `UserSessionScope`).

**MVI:** one `@Immutable StateFlow<UiState>` per screen (`collectAsStateWithLifecycle()`), sealed `Intent`s via `onIntent(...)`, one-off events via `SharedFlow<Effect>`. Never expose mutable flows publicly.

**When you change architectural patterns, packages, MVI contracts, or persistence/design/security rules, update `ArchitectureKonsistTest` and `config/detekt/detekt.yml` in the same change.**

## Persistence & Security

- Initialize Firestore only with `R.string.firestore_database_id` (never unparameterized `getInstance()` / `Firebase.firestore`); keep it aligned with `firebase.json` and `hosting/public/firebase-web.js`.
- Client write payloads must match `firestore.rules` 1:1: omit `@DocumentId`, strip null optionals, use `FieldValue.serverTimestamp()`, single-write partial updates. Change rules and clients together and test with `firestore.test.js`.
- `Task.MAX_TITLE_LENGTH = 500` is enforced in UI, ViewModels, use cases, and rules alike.
- Data model: `users/{uid}/journal_meta/state`, `users/{uid}/archived_months/{YYYY-MM}` (immutable), `users/{uid}/tasks/{taskId}`. Rollover is append-only (`MIGRATED` + `originTaskId` + `carryoverCount + 1`); `MIGRATED` is terminal.
- Guard Undo so stale snackbars can't mutate closed/archived months.
- Use the injected `ClockProvider` for all time logic (no `Locale.getDefault`, no direct clock calls).
- **Errors:** recover quietly from transient/offline issues (Firestore retries `UNAVAILABLE`, `DEADLINE_EXCEEDED`). Crash loudly on data-risking failures: local storage errors and non-transient write rejections (`PERMISSION_DENIED`, `INVALID_ARGUMENT`, `FAILED_PRECONDITION`, `INTERNAL`, `DATA_LOSS`) while signed in. Route Firestore failures through `FirestoreErrorHandler`; always rethrow `CancellationException`.

## UI & Design

- Material 3 only: `MaterialTheme.colorScheme` and `SeshatThemeTokens.extendedColors`, never hardcoded colors.
- **Accessible to everyone:** colorblind users, screen-reader users, and those using large font/display sizes.
  - Never convey meaning by color alone; pair it with glyphs (`•`, `x`, `>`), strikethrough, icons, or text.
  - Every interactive or meaningful element has a clear TalkBack label/state (`contentDescription`, semantics) that conveys the same information as the visuals; mark decorative elements as such.
  - Layouts must survive large font scales (up to 200%) without clipping or truncating meaning: use `sp` for text, avoid fixed heights on text containers, and let content wrap or scroll.
  - 48dp minimum touch targets and stable `testTag`s.
- **Calm, guilt-free UI:** no progress bars, percentages, counts, or streaks. Chrome stays quiet (offline pill only when offline; header actions in one `⋮` menu). Reflection prompts look identical whatever the time elapsed.
- Adaptive layouts derive from `WindowSizeClass` (`SeshatWindowLayout`) only; reading columns cap at `640.dp`.
- Modern Android only (`minSdk 35`): no desugaring or legacy version branches. Keep dependencies minimal.

## Verification

- Format: `./gradlew spotlessApply`.
- Verify: `./gradlew :app:check` (Spotless, Detekt + Compose Rules, strict Lint, unit/Robolectric/Konsist tests). No baselines or broad suppressions; fix violations.
- New or materially changed UI → update `SeshatScreenshotFlowRobolectricTest` so it covers Light and Dark (run with `-PincludeScreenshots`).
- `firestore.rules` changes → run `firestore.test.js` against the emulator.
- Play Store metadata (`fastlane/metadata/android/en-US/`) → revisit store copy/icon whenever major features, positioning, icon art, or privacy disclosures change (verified via PR review and `play-metadata.yml` `validate_only: true` dry-run dispatch).

## Workflow Conventions

- Continuous delivery is the goal: keep changes small, tested, and shippable from `main`.
- Commits follow Conventional Commits (`type(scope): lowercase imperative summary`, no trailing period; explain *why* in the body).
- Backlog lives only in `README.md`. When an item is done, **delete it** — no strikethrough, checkboxes, or "done" notes.
