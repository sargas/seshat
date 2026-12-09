# Seshat — Agent & Contributor Instructions

This file is the authoritative engineering reference for Seshat's architecture, persistence and security model, coding guidelines, testing and screenshot coverage conventions, CI workflow, and documentation/backlog rules. Refer to [`README.md`](./README.md) for the user-facing overview, local setup, and the unified public **Backlog**.

## Quick Reminders for Agents

- **Never Commit Secrets**: This repository must **never** have secrets committed to it—no API keys, credentials, private Firebase configs, `.env` files, `debug.keystore`, upload keystores, or real user data. Always use generic synthetic placeholders (e.g., `Example User`, `example@example.com`, synthetic IDs/configs) in tests, screenshot journeys, and CI.
- **Architecture & Guardrails**: Strictly enforce Decoupled MVI + Ports & Adapters boundaries verified by `ArchitectureKonsistTest`, named Firestore database ID `R.string.firestore_database_id`, 1:1 alignment with `firestore.rules`, `Task.MAX_TITLE_LENGTH` = 500, and Material 3 / `SeshatThemeTokens.extendedColors` tokens. Update `ArchitectureKonsistTest` whenever introducing or changing architectural patterns, packages, MVI contracts, or persistence/design/security rules.
- **Quality Checks, Tests & Screenshot Coverage**: Format Kotlin/Gradle files with `./gradlew spotlessApply` and verify locally with `./gradlew :app:check` (Spotless, Detekt + Compose Rules, strict Android Lint, and `:app:testDebugUnitTest` including Konsist), plus `firestore.test.js` against the local emulator when touching `firestore.rules`. Whenever new UIs are added or materially changed, update the Robolectric screenshot tests (`SeshatScreenshotFlowRobolectricTest`) so generated screenshots cover that UI in both Light and Dark themes.
- **Backlog Hygiene**: Keep all todo items in the single unified **Backlog** list in [`README.md`](./README.md). **When a backlog item is done, remove it from the backlog list completely—never cross it out, strike it through, or leave it marked completed.**

---

## Architecture & Project Structure

Seshat uses **Decoupled MVI + Ports & Adapters (Hexagonal / Clean Architecture)**, enforced automatically in tests via **Konsist** (`ArchitectureKonsistTest`).

```text
app/src/main/java/net/neoturbine/seshat/
├── domain/          # Pure Kotlin ONLY — immutable models, outbound repository/clock ports, and pure business use cases
│   ├── model/       # Task, TaskStatus, MonthFeed, RolloverDecision, Archive models, DisplayPreferences, UserAccount
│   ├── port/        # TaskRepository, AuthSessionRepository, ConnectivityRepository, JournalPreferencesRepository, ClockProvider
│   └── usecase/     # BuildMonthFeedUseCase, BuildRolloverQueueUseCase, ExecuteMonthlyReflectionUseCase, BuildArchiveUseCase
├── data/            # Android & cloud persistence adapters implementing domain ports
│   ├── remote/      # Firestore DTOs, rule-aligned payload builders, and structured error logging
│   └── repository/  # FirestoreTaskRepository, FirebaseAuthSessionRepository, AndroidConnectivityRepository, DataStorePreferencesRepository
├── presentation/    # Jetpack Compose MVI UI depending strictly on domain & ui.theme
│   ├── journal/     # Feed & Daily Reflection MVI contract and ViewModel
│   ├── rollover/    # Monthly Reflection triage MVI contract and ViewModel
│   ├── archive/     # Past Months Archive MVI contracts and ViewModels (list & month detail)
│   ├── settings/    # Appearance & Google Account/Sync MVI contract and ViewModel
│   ├── navigation/  # Type-safe @Serializable routes and editorial transitions
│   ├── components/  # Reusable stateless composables (rows, quick capture, rollover banner/cards/commit bar, settings cards, offline pill, header menu, task editor sheet)
│   ├── screens/     # Auth, Feed, Daily Reflection, Monthly Reflection, Archive list/detail, and Settings screens
│   └── SeshatApp.kt # M3 NavigationBar shell, SnackbarHost, type-safe NavHost, and ON_RESUME clock refresh
├── ui/theme/        # Warm Paper & Ink M3 Light/Dark schemes, calibrated SeshatExtendedColors tokens, and bundled fonts
├── app/             # Composition root (SeshatApplication, SeshatContainer, GoogleCredentialAuthController)
└── MainActivity.kt  # Cold-start theme pre-draw gate, edge-to-edge system bars, and Google Sign-In auth gate
```

### Persistence, Cross-Device Sync & Security Model

- **Cloud-Synced Journal**: Active journal data lives in a user-scoped named Firebase Firestore database (`R.string.firestore_database_id`, never the default database):
  - `users/{uid}/journal_meta/state` tracks `activeYearMonth` (`"YYYY-MM"`) and optional `lastDailyReflectionDate` (`"YYYY-MM-DD"`).
  - `users/{uid}/tasks/{taskId}` stores each entry by its globally unique UUID (`Task.id`), modeling both **Daily Logs** (`carryoverCount == 0`) and the **Monthly Spread** (`carryoverCount >= 1`) via append-only rollover snapshots (`MIGRATED` + `originTaskId` + `carryoverCount + 1`).
  - Quick Capture always stamps `loggedDate` and `activeMonth` from the clock; active views show a rolling window (`activeMonth >= activeYearMonth`), while Monthly Reflection triages only prior-month open tasks (`activeMonth < targetMonth`) and commits changes alongside `activeYearMonth` and `lastDailyReflectionDate` in chunked Firestore write batches.
  - **Guilt-Free Daily Reflection**: When the active month has entries from another day to review, no Monthly Reflection is pending, and `lastDailyReflectionDate` is unset or earlier than today, Feed shows a calm, non-blocking Daily Reflection banner and the Daily Reflection screen shows an end-of-list completion control. Marking today read returns to Feed with an Undo snackbar and hides the prompt for the rest of the day across signed-in devices. UI copy and styling stay identical whether 1 day or many days have passed (zero streaks or overdue counts), and a pending Monthly Reflection (likewise gated on having entries from another day to review) suppresses the Daily Reflection prompt and covers that day's reflection once completed.
- **Authentication & Session Scoping**: Users sign in via Google Sign-In through Android Credential Manager (silent startup restore + explicit sign-in) bridged to Firebase Auth; anonymous auth is never used. Authenticated ViewModels and Firestore streams are scoped under `key(account.uid)` (`UserSessionScope`) so sign-out or account switches tear down listeners cleanly.
- **Zero-Trust Security Rules (`firestore.rules`)**: Global default-deny at root, strict `request.auth.uid == userId` isolation, field-type and length bounds (1–500 char non-whitespace titles), immutable creation fields, monotonic `activeYearMonth` progression, terminal `MIGRATED` update lock (plus blocking `MIGRATED` on create, and unlocking owner deletion of `MIGRATED` tasks only after `journal_meta/state` is deleted during account deletion), bi-directional `carryoverCount` ↔ `originTaskId` coupling without self-references, bounded server timestamps, and a single-write mutable-field update allowlist.
- **Self-Service Account & Cloud Data Deletion**: Both in-app (`SettingsScreen` → `GoogleCredentialAuthController.deleteAccount`, with interactive Google Credential Manager re-authentication before any Firestore writes) and web (`hosting/public/delete-account.html` + `delete-account.js` on static Firebase Hosting using `/__/firebase/init.json` and `inMemoryPersistence`) permanently delete `/users/{uid}/journal_meta/state`, batch-delete all `/users/{uid}/tasks/*` documents in ≤450-op chunks, and delete the Firebase Auth user.
- **Offline Continuity**: Firestore's persistent local cache keeps reads and writes responsive offline and syncs automatically on reconnect. `AndroidConnectivityRepository` tracks validated network availability so the UI stays quiet online and surfaces only an understated `Offline · changes saved locally` pill when offline.
- **Per-Device Preferences & Builds**: Jetpack DataStore holds local appearance settings (`themePreference`, `dynamicColor`) with automatic corruption/IO recovery; `MainActivity` holds the splash screen via `androidx.core:core-splashscreen` (`installSplashScreen().setKeepOnScreenCondition { displayPreferences == null }`) until preferences emit to avoid cold-start theme flashes. Android Auto Backup requires device encryption (`disableIfNoEncryptionCapabilities="true"`) for cloud backups. Release builds enable R8 code and resource shrinking with `-dontobfuscate` and preserved line numbers for readable stack traces.

---

## Coding Guidelines

1. **Strict Layer Boundaries & Architectural Guardrails (Enforced by Konsist)**:
   - `domain` must stay **100% pure Kotlin** (`kotlin.*`, `java.time.*`, `kotlinx.coroutines.*` only)—never import `android.*`, `androidx.*`, Firebase, DataStore, or Compose.
   - `data` may depend only on `domain` (never `presentation`). Keep Firestore DTOs/builders in `data.remote`.
   - `presentation` may depend only on `domain` and `ui.theme` (never `data`, Firebase, or DataStore). Keep `presentation.components` stateless (no `ViewModel` parameters).
   - Only `app` (Composition Root) wires concrete `data` adapters and Credential Manager auth flows into `presentation` via a single type-safe Jetpack `viewModelFactory { initializer { ... } }` per `UserSessionScope` (revisit Hilt/Dagger only when multi-entry-point features such as WorkManager nudges, Glance widgets, or Wear OS land).
   - `ArchitectureKonsistTest` enforces layer boundaries, domain/presentation import bans, immutable `domain.model` properties, explicit `@Immutable` presentation `UiState` contracts, MVI `ViewModel` contracts, stateless components, M3 theme tokens (no hardcoded `Color(0x...)`), `DateTimeFormatter.ofPattern` centralization, and zero-trust Firebase/Firestore guards (while Detekt `ForbiddenMethodCall` enforces deterministic `ClockProvider` usage and bans `Locale.getDefault` in production code). **Whenever you introduce or change architectural patterns, packages, MVI contracts, or persistence/design/security rules, update `ArchitectureKonsistTest` alongside the change so guardrails stay aligned with the codebase.** Keep screens, components, and repositories cohesive without imposing arbitrary line-count ceilings.
2. **MVI Unidirectional Data Flow & Lifecycle Hygiene**:
   - Observe a single `@Immutable` `StateFlow<UiState>` per screen via `collectAsStateWithLifecycle()`.
   - Model user actions as sealed `Intent` types dispatched through `onIntent(...)`, and emit one-off UI events (Undo snackbars, rollover toasts, storage errors) via `SharedFlow<Effect>` rather than sticky state flags.
   - Never expose public `MutableStateFlow` or `MutableSharedFlow` properties from a `ViewModel`.
   - Execute sign-out cleanup inside `NonCancellable`, and build `GetCredentialRequest` with a single credential option per request for Android API 36 bottom-sheet responsiveness.
3. **Persistence Safety, Input Bounds, Secrets & Privacy**:
   - **Never Commit Secrets**: This repository must **never** have secrets committed to it. Never commit API keys, OAuth secrets, service-account JSON, `.env` files, `debug.keystore`, upload keystores, emulator `*-debug.log` files, or real personal user data.
   - Always initialize Firestore with `R.string.firestore_database_id` (never the default database) and keep client write payloads aligned 1:1 with `firestore.rules` (omit `@DocumentId`, strip `null` optional keys, use `FieldValue.serverTimestamp()`, and emit single-write partial updates).
   - Enforce `Task.MAX_TITLE_LENGTH` (`500` chars) consistently across UI inputs, ViewModels, domain use cases, and `firestore.rules`.
   - Guard Undo actions so stale snackbars cannot mutate tasks in closed/archived months.
   - Never log private user task text in crashes or diagnostics: route Firestore failures through `FirestoreErrorHandler` while rethrowing genuine `CancellationException`s.
   - **Error-Handling Philosophy (Quiet Recovery vs. Loud Crash)**: Handle recoverable/transient issues gracefully and quietly—for example, queueing writes locally when offline and letting Firestore retry transient network errors (`UNAVAILABLE`, `DEADLINE_EXCEEDED`) in the background without blocking or alarming the user. Conversely, **crash loudly** (propagating an uncaught exception so Android Vitals captures the crash and offers the user a bug report) on unrecoverable errors that put user data at risk or indicate a software bug or hardware/local-storage failure—including local storage read/write failures and unexpected non-transient Firestore write rejections (`PERMISSION_DENIED`, `INVALID_ARGUMENT`, `FAILED_PRECONDITION`, `INTERNAL`, `DATA_LOSS`) while still signed in as the same user.
4. **Visual Subtlety & Material 3 Rules**:
   - Never hardcode hex colors in composables; consume `MaterialTheme.colorScheme` and `SeshatThemeTokens.extendedColors`.
   - `DONE` (`x`) and `CROSSED_OUT` (`•`) rows share identical calibrated faded ink (`resolvedInk`) with strikethrough so resolved items recede without competing with `OPEN` bullets. In Past Months Archive, `MIGRATED` rows render with a right chevron (`>`) in `resolvedInk` **without strikethrough**.
   - Target-date pills (`by MMM d`) use neutral `outlineVariant` borders by default and shift to muted `tertiaryContainer` / `onTertiaryContainer` only when open and within 7 days of the target date.
   - Keep sync and navigation chrome quiet: show the offline pill only when offline (never flash "Syncing…" on online edits), keep header actions inside a single overflow menu (`⋮`) for **Past Months Archive** and **Settings**, name only the new month in the rollover banner without calling out missed months, and keep the Daily Reflection banner identical regardless of how many days have elapsed since the last reflection.
   - Preserve minimum `48dp × 48dp` touch targets (`minimumInteractiveComponentSize()`), meaningful `contentDescription` semantics, and stable `Modifier.testTag(...)` identifiers.
5. **Modern Android First (Zero Legacy Shims)**:
   - Target modern Pixel Android (`minSdk = 35`, `compileSdk = 37`, `targetSdk = 36`) using native `java.time` and Material You APIs without desugaring or legacy version branches.
   - Keep Gradle dependencies minimal—remove unused dependencies rather than commenting them out.
6. **Formatting, Static Analysis & Lint (Zero-Baseline, Gradle-First)**:
   - **Formatting (Spotless + ktlint)**: All Kotlin source files and Gradle Kotlin DSL scripts follow `ktlint_official` 4-space style (`.editorconfig`, max 120 chars). Auto-format with `./gradlew spotlessApply` and verify with `./gradlew spotlessCheck`.
   - **Static Analysis (Detekt 2.x + Compose Rules)**: Configured in `config/detekt/detekt.yml` with `io.nlopez.compose.rules:detekt`, `warningsAsErrors = true`, all-sources analysis via `:app:detekt` plus type-resolved analysis via `:app:detektDebug`, HTML report generation (`app/build/reports/detekt/{detekt,debug}.html`), and merged SARIF report generation via `:app:detektReportMergeSarif` (`app/build/reports/detekt/merged.sarif`).
   - **Android Lint**: Configured strictly in `app/build.gradle.kts` (`abortOnError = true`, `warningsAsErrors = true`, `checkReleaseBuilds = true`) with HTML + SARIF reports (`app/build/reports/lint-results-debug.*`) and release vital checks (`:app:lintVitalRelease`). Release builds also fail fast if `app/google-services.json` is missing.
   - **Code Coverage (Kover)**: Configured via `org.jetbrains.kotlinx.kover` in `app/build.gradle.kts` (excluding Android-generated classes, `BuildConfig`/`R`, and `@Preview` functions) to produce HTML (`app/build/reports/kover/htmlDebug/`) and XML (`app/build/reports/kover/reportDebug.xml`) reports via `:app:koverHtmlReportDebug` and `:app:koverXmlReportDebug`.
   - **No Baselines**: Fix violations rather than introducing baseline files or broad suppressions. Run static quality gates via `./gradlew qualityCheck` (Spotless + Detekt + Android Lint) or the full verification suite via `./gradlew :app:check` (which adds `:app:testDebugUnitTest` including Konsist).
7. **Testing, Screenshot Coverage & Placeholder Conventions**:
   - **Placeholders & Fakes Only**: Never put real names, emails, personal task text, API keys, or live cloud credentials in tests, screenshot journeys, or CI. Use generic synthetic placeholders (e.g., `Example User`, `example@example.com`, `alice_uid_123` / `bob_uid_456`, synthetic IDs).
   - **Deterministic Time**: Inject `ClockProvider` for all date/time logic (using `FakeClockProvider` / `SeshatUiTestHarness` for multi-month UI and screenshot journeys).
   - **UI Screenshot Coverage (Required for New UIs)**: Whenever new UIs (screens, sheets, banners, dialogs, adaptive layouts, or significant visual states) are added or meaningfully changed, update the Robolectric screenshot tests (`SeshatScreenshotFlowRobolectricTest`) so generated Light and Dark screenshots cover that UI.
   - **Local Verification**: Run `./gradlew :app:check` for the fast local quality and test suite (Spotless, Detekt + Compose Rules, strict Android Lint, JUnit 4, Konsist, coroutines-test, and Robolectric Compose UI tests), or pass `-PincludeScreenshots` (`./gradlew :app:testDebugUnitTest -PincludeScreenshots`) to also generate the Light/Dark UI screenshot gallery under gitignored `app/build/reports/ui-screenshots/` (CI always runs with `-PincludeScreenshots`). Verify `firestore.rules` changes against the local emulator via `firestore.test.js`.
8. **Documentation & Backlog Convention**:
   - **`README.md` vs `AGENTS.md`**: Keep `README.md` focused on project overview, core features, local setup, broad architecture and CI descriptions, and the public **Backlog**. Keep authoritative engineering rules, package-level architecture specs, persistence/security contracts, coding guidelines, testing/screenshot rules, and detailed CI specs here in `AGENTS.md`.
   - **Single Unified Backlog**: Keep all planned work in the single unified **Backlog** section in [`README.md`](./README.md).
   - **Remove Completed Backlog Items**: When a backlog item is done, **remove it completely from the Backlog list**—never cross it out (no `~~strikethrough~~`), do not convert it into a checked box (`[x]`), and do not leave a "Done" annotation behind.
9. **Commit Messages (Conventional Commits)**:
   - Follow [Conventional Commits](https://www.conventionalcommits.org/) (`type(optional-scope): imperative summary`, e.g., `feat(navigation): migrate to type-safe serializable routes`, `perf(journal): offload feed projections to Dispatchers.Default`, `refactor(icons): replace material-icons-extended with local vectors`, `fix(rollover): guard stale cross-month undo`, `test(archive): add malformed route guard test`, `docs: separate README and AGENTS instructions`, `chore(deps): ...`).
   - Keep the subject line concise, lowercase, imperative, and without a trailing period; explain *why* in the commit body when non-obvious.

---

## Continuous Integration (GitHub Actions)

Seshat uses three GitHub Actions workflows, all zero-secret, least-privilege, bounded by `timeout-minutes`, and with all third-party Actions pinned to full commit SHAs:

1. **Android CI (`.github/workflows/ci.yml`)** *(every push or pull request to `main`, plus `workflow_dispatch`)*:
   - Validates the committed Gradle Wrapper JAR via `gradle/actions/setup-gradle@v6` (`validate-wrappers: true`) and verifies the pinned Gradle 9.3.1 distribution SHA-256 (`distributionSha256Sum`) via `gradle/wrapper/gradle-wrapper.properties`.
   - **`build-and-test` job** (`timeout-minutes: 30`): Generates a disposable debug keystore via `keytool` and a deterministic placeholder `app/google-services.json`, then runs `./gradlew :app:assembleDebug :app:check :app:koverHtmlReportDebug :app:koverXmlReportDebug --stacktrace` (with Gradle caching enabled and `app/build/reports/ui-screenshots` registered as a declared task output of `testDebugUnitTest`, plus a targeted screenshot-only `--rerun` fallback if `manifest.json` is ever missing after a cache restore—never clobbering the full JUnit reports).
   - **GitHub Checks Test Reporting**: Publishes `app/build/test-results/testDebugUnitTest/TEST-*.xml` via `mikepenz/action-junit-report@v6` (`Android Unit & Robolectric Tests`, bound to `${{ github.event.pull_request.head.sha || github.sha }}` with `annotate_only` fallback on fork PRs) so test results appear on both PR Checks tabs and `main`-branch commit checks.
   - **GitHub Code Scanning (SARIF)**: Uploads Android Lint (`android-lint`) and merged Detekt (`detekt`, `app/build/reports/detekt/merged.sarif` combining `:app:detekt` and `:app:detektDebug`) SARIF reports via `github/codeql-action/upload-sarif@v4` (non-blocking if Code Scanning is unavailable on the repository).
   - **`verify-release-build` job (parallel, `timeout-minutes: 20`)**: Generates an ephemeral RSA upload keystore under `$RUNNER_TEMP` (cleaned up with `if: always()`) and runs `./gradlew :app:lintVitalRelease :app:assembleRelease :app:bundleRelease --stacktrace` to verify release vital lint, R8 minification, `proguard-rules.pro`, and resource shrinking, logging output APK/AAB sizes to the Job Summary without uploading ephemeral release artifacts.
   - **Live Screenshot Gallery (`deploy-screenshots-page`, `main` only, `timeout-minutes: 10`)**: Deploys the interactive Light/Dark HTML screenshot gallery (theme filter tabs, section jump pills, touch-swipeable lightbox) to GitHub Pages and posts a direct link in the Job Summary.
   - Uploads seven workflow artifacts retained for 30 days: zipped directories **`seshat-ui-screenshots`**, **`seshat-unit-test-report`**, and **`seshat-coverage-report`**, plus direct unzipped single-file uploads (`archive: false`) **`lint-results-debug.html`**, **`detekt-debug.html`**, **`detekt.html`**, and **`app-debug.apk`**.
2. **Firestore Security Rules (`.github/workflows/firestore-rules.yml`)** *(parallel on every push or pull request to `main`, plus `workflow_dispatch`, `timeout-minutes: 15`)*:
   - Installs pinned `firebase-tools` and `@firebase/rules-unit-testing` versions into `$RUNNER_TEMP` (keeping the Android repo root free of Node manifests), caches `~/.npm` and `~/.cache/firebase/emulators`, runs `firestore.test.js` against the local Firestore Emulator (`--project demo-no-project --only firestore`) using Node 22's dual `spec` + `junit` reporters, and publishes `build/reports/firestore-rules/junit.xml` as a dedicated GitHub Check (`Firestore Security Rules Tests`) on both PRs and `main` commits.
3. **Firestore Rules & Indexes CD (`.github/workflows/deploy-firestore.yml`)** *(triggered by `workflow_run` after `Firestore Security Rules` succeeds on `main`, plus `workflow_dispatch`, `timeout-minutes: 10`)*:
   - Runs a zero-secret `should-deploy` eligibility job that deploys on `workflow_run` only when `firestore.rules`, `firestore.indexes.json`, `firebase.json`, or `.firebaserc` changed (always deploys on `workflow_dispatch`), then runs `deploy-firestore` inside the `main`-restricted `firestore-deploy` GitHub Environment (`permissions: contents: read, id-token: write`, `concurrency: firestore-deploy` with `cancel-in-progress: false`).
   - Uses Node.js `22` and installs lockfile-pinned `firebase-tools` with `npm ci` into `$RUNNER_TEMP`, authenticates via Google Cloud Workload Identity Federation (`google-github-actions/auth` using `vars.GCP_WORKLOAD_IDENTITY_PROVIDER` and `vars.GCP_FIREBASE_DEPLOY_SERVICE_ACCOUNT`), and runs `firebase deploy --project seshat-neoturbine --only firestore:rules,firestore:indexes --non-interactive` without `--force`.
4. **Dependency Submission (`.github/workflows/dependency-submission.yml`)** *(pushes to `main` and `workflow_dispatch` only, `timeout-minutes: 15`)*:
   - Runs with isolated `permissions: contents: write` (keeping write permissions out of PR workflows) and submits the resolved Gradle dependency graph via `gradle/actions/dependency-submission@v6` (`validate-wrappers: true`, `cache-provider: basic`).
5. **Google Play Internal Testing CD (`.github/workflows/deploy-play-internal.yml`)** *(triggered by `workflow_run` after `Android CI` succeeds on `main`, plus `workflow_dispatch`, `timeout-minutes: 20`)*:
   - Runs a zero-secret `should-deploy` eligibility job that skips docs/hosting/Firestore-rules-only commits on `workflow_run` (always deploys on `workflow_dispatch`), then runs `deploy-internal` inside the `main`-restricted `play-internal` GitHub Environment (`permissions: contents: read, id-token: write`, `concurrency: play-internal-deploy` with `cancel-in-progress: false`).
   - Decodes `GOOGLE_SERVICES_JSON_BASE64` (`app/google-services.json`) and `PLAY_UPLOAD_KEYSTORE_BASE64` (`$RUNNER_TEMP/play-upload-key.jks`, cleaned up with `if: always()`), sets `SESHAT_VERSION_CODE=$((10 + GITHUB_RUN_NUMBER))` and `SESHAT_VERSION_NAME="0.1.${SESHAT_VERSION_CODE}"`, runs `./gradlew :app:lintVitalRelease :app:bundleRelease`, authenticates via Google Cloud Workload Identity Federation (`google-github-actions/auth`), and uploads the signed AAB to the `internal` track via `bundle exec fastlane android deploy_internal` (`Gemfile`, `fastlane/Appfile`, `fastlane/Fastfile`).
   - Keeps `ci.yml` (`verify-release-build`) completely zero-secret and unaffected.
6. **Dependabot (`.github/dependabot.yml`)** *(Mondays, Thursdays, and Saturdays at 17:00 `America/Chicago`)*:
   - Automates `github-actions` (prefix `chore(ci)`, 3-day cooldown, minor/patch grouped into `github-actions`, major bumps isolated) and `gradle` (prefix `chore(deps)`, 3-day default / 7-day major release cooldown) updates.
   - Groups tightly coupled Version Catalog dependencies into six mutually exclusive groups (`kotlin-toolchain`, `androidx-and-compose`, `firebase-and-google`, `static-analysis`, `testing`, `security-constraints`), isolates AGP (`com.android.application*` / `com.android.tools.build:*`) with `version-update:semver-major` ignored, and isolates Gradle Wrapper (`distributionSha256Sum`) updates.
