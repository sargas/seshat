# Seshat

**Seshat** is a calm, offline-capable Android rolling monthly bullet journal with real-time cross-device sync, built with Kotlin, Jetpack Compose, Material 3, Firebase Firestore, Google Sign-In (Android Credential Manager), and Jetpack DataStore. It preserves the tactile rhythm and healthy gravity of a paper bullet journal—always capturing into Today, flipping between newest-first daytime capture and oldest-to-newest reflection, keeping resolved tasks softly visible without visual noise, and treating missed days with zero guilt.

---

## Core Features

- **Always-Today Quick Capture**: Capture thoughts and tasks straight into Today on a newest-first **Feed**, with optional target dates (`by MMM d`) that stay neutral until within 7 days of due.
- **Guilt-Free Daily Reflection**: Switch into an oldest-to-newest **Daily Reflection** view to review the active month calmly from top to bottom. A non-blocking reflection prompt appears once per day when there are entries to review—with identical copy whether one day or many have passed (zero streaks or overdue counters) and an Undo snackbar if marked read by mistake.
- **Mindful Monthly Reflection & Rollover**: When a new calendar month begins, triage open tasks from prior months—either migrating them forward into the new month's **Monthly Spread** (via append-only rollover snapshots that preserve history) or letting them go cleanly.
- **Past Months Archive**: Browse closed months read-only to see completed (`x`), crossed-out (`•`), and migrated (`>`) entries without cluttering your active month.
- **Offline-First Cross-Device Sync**: Sign in with Google via Android Credential Manager to sync across devices through Firebase Firestore's persistent offline cache. Edits work seamlessly offline with a quiet `Offline · changes saved locally` indicator and sync automatically on reconnect.
- **Warm Paper & Ink Design**: Tactile Material 3 Light and Dark themes with optional Dynamic Color, bundled editorial typography (`Newsreader`, `Plus Jakarta Sans`, `JetBrains Mono`), and per-device appearance preferences.

---

## Getting Started

### Prerequisites

- **JDK 21**
- **Android SDK 37** (`minSdk = 35`, `compileSdk = 37`, `targetSdk = 36`)
- A **Firebase project** with Authentication (Google Sign-In enabled) and a named Cloud Firestore database (required for running the app against a live backend; not required for local unit/Robolectric tests)

### Local Setup

1. **Firebase Configuration** *(for running on a device or emulator)*:
   - To refresh `.github/firebase-deploy/package-lock.json`, use Node.js `22` to match the Firestore deploy workflow and run `npm install --package-lock-only --ignore-scripts --no-audit --no-fund --prefix .github/firebase-deploy`.
   - Place your Firebase Android config at `app/google-services.json` and ensure `firestore_database_id` in `app/src/main/res/values/firebase_applet_config.xml` matches your named Firestore database.
   - Deploy `firestore.rules` and `firestore.indexes.json` to your Firebase database (e.g., `firebase deploy --only firestore:rules,firestore:indexes`).
   - Never commit real credentials, API keys, `.env` files, or keystores to the repository.
2. **Debug Signing**:
   - Local debug builds sign with a gitignored `debug.keystore` at the repository root (alias `androiddebugkey`, store/key password `android`).
3. **Build & Verify**:
   ```bash
   # Build the debug APK
   ./gradlew :app:assembleDebug

   # Auto-format Kotlin and Gradle files (Spotless + ktlint)
   ./gradlew spotlessApply

   # Run static quality gates (Spotless, Detekt + Compose Rules, strict Android Lint)
   ./gradlew qualityCheck

   # Run full local verification (quality gates + unit, Konsist, and Robolectric UI/screenshot tests)
   ./gradlew :app:check
   ```
   When modifying `firestore.rules`, run `firestore.test.js` against the local Firebase Emulator to verify security rules.

---

## Architecture

Seshat follows **Decoupled MVI + Ports & Adapters (Hexagonal / Clean Architecture)** with strict dependency boundaries enforced automatically in unit tests via **Konsist**:

- **`domain`**: Pure Kotlin models, outbound ports (repositories, clock, dispatchers), and business use cases with zero Android or framework dependencies.
- **`data`**: Concrete adapters implementing domain ports—Firebase Firestore (using a user-scoped named database and zero-trust `firestore.rules`), Firebase Auth, Android connectivity monitoring, and Jetpack DataStore for per-device appearance preferences.
- **`presentation` & `ui/theme`**: Jetpack Compose Material 3 screens and stateless components observing immutable `StateFlow` UI states, dispatching sealed MVI `Intent`s, and handling one-off `Effect`s, styled with Warm Paper & Ink M3 tokens.
- **`app`**: Composition root wiring concrete adapters, Android Credential Manager Google Sign-In, and session-scoped `ViewModel` factories.

For the full package layout, persistence/security contracts, architectural guardrails, and contributor coding guidelines, see [`AGENTS.md`](./AGENTS.md).

---

## Continuous Integration

Continuous integration runs on **GitHub Actions** across three modular workflows:

- **Android CI (`.github/workflows/ci.yml`)** *(every push or PR to `main`, plus manual dispatch)*:
  - **Zero-Secret Reproducible Builds**: Pins all third-party GitHub Actions to full commit SHAs with job timeouts, validates the committed Gradle Wrapper and pinned Gradle distribution checksum, and generates disposable keystores and a synthetic placeholder `app/google-services.json` on the fly so CI requires zero repository secrets.
  - **Debug Quality Gates, Coverage, Tests & UI Screenshots**: Runs `./gradlew :app:assembleDebug :app:check :app:koverHtmlReportDebug :app:koverXmlReportDebug` with Gradle build caching enabled (with UI screenshots tracked as a declared task output and a targeted screenshot-only fallback instead of blanket `--rerun`), executing Spotless formatting checks, type-resolved Detekt (`detektDebug`) + Compose Rules static analysis, strict Android Lint, Kover line/branch coverage reports, and the full JUnit, Konsist, and Robolectric UI/screenshot test suite.
  - **Parallel Release Build Verification**: Runs a concurrent job with an ephemeral per-run upload keystore to run `:app:lintVitalRelease` and build both the minified, resource-shrunk release APK (`:app:assembleRelease`) and Android App Bundle (`:app:bundleRelease`), verifying R8/ProGuard and resource-shrinking health and reporting output sizes in the Job Summary without uploading ephemeral release artifacts.
  - **GitHub Checks, Code Scanning & Live Screenshot Gallery**: Publishes Android unit and Robolectric JUnit XML results as a dedicated GitHub Check run on both Pull Requests and `main`-branch commits, uploads Lint and Detekt SARIF reports to GitHub Code Scanning, attaches downloadable debug/coverage/report artifacts, and deploys the interactive Light/Dark UI screenshot gallery to GitHub Pages on pushes to `main`.
- **Firestore Security Rules (`.github/workflows/firestore-rules.yml`)** *(parallel on every push or PR to `main`, plus manual dispatch)*: Runs `firestore.test.js` against the local Firebase Firestore Emulator using pinned `firebase-tools` and `@firebase/rules-unit-testing` versions with npm and emulator binary caching (zero cloud credentials) and publishes the JUnit XML results as a dedicated GitHub Check run on both Pull Requests and `main`-branch commits.
- **Firestore Rules & Indexes CD (`.github/workflows/deploy-firestore.yml`)** *(after `Firestore Security Rules` succeeds on `main`, plus manual dispatch)*: Checks whether `firestore.rules`, `firestore.indexes.json`, `firebase.json`, or `.firebaserc` changed, installs lockfile-pinned `firebase-tools` with `npm ci`, authenticates to Google Cloud via Workload Identity Federation inside the `main`-restricted `firestore-deploy` GitHub Environment, and runs `firebase deploy --only firestore:rules,firestore:indexes --non-interactive`.
- **Dependency Submission (`.github/workflows/dependency-submission.yml`)** *(pushes to `main` and manual dispatch)*: Submits the resolved Gradle dependency graph via `gradle/actions/dependency-submission` to power GitHub Dependency Graph insights and security alerts.
- **Google Play Internal Testing CD (`.github/workflows/deploy-play-internal.yml`)** *(after `Android CI` succeeds on `main`, plus manual dispatch)*: Checks whether app or build files changed (skipping doc-, hosting-, or Firestore-rules-only commits), decodes the real `app/google-services.json` and upload keystore from the `main`-restricted `play-internal` GitHub Environment, computes a monotonically increasing `versionCode` / `versionName` via `SESHAT_VERSION_CODE` / `SESHAT_VERSION_NAME`, runs `:app:lintVitalRelease :app:bundleRelease`, authenticates to Google Cloud via Workload Identity Federation (`google-github-actions/auth`), and publishes the signed `.aab` to Google Play's `internal` track via Fastlane (`fastlane/Fastfile`).
- **Dependabot (`.github/dependabot.yml`)** *(weekly on Mondays at 5:00 PM Central Time)*: Automates GitHub Actions workflow bumps and grouped Gradle Version Catalog (`gradle/libs.versions.toml`) updates with a supply-chain cooldown and Conventional Commit prefixes, grouping tightly coupled toolchains (`kotlin-toolchain`, `androidx-and-compose`, `firebase-and-google`, `static-analysis`, `testing`) while ignoring major AGP upgrades and keeping Gradle Wrapper upgrades manual.

See [`AGENTS.md`](./AGENTS.md) for detailed CI, testing, and screenshot coverage rules.

---

## Backlog

Single unified todo list (unprioritized; engineering work includes dedicated unit/Robolectric tests as part of its scope):

- **Tablet & Foldable Adaptive Layouts**: Detect Material 3 Window Size Classes (`Compact`, `Medium`, `Expanded`), switch bottom `NavigationBar` to side `NavigationRail` on wider displays, upgrade Past Months Archive to a canonical two-pane List-Detail layout, adapt Monthly Reflection triage cards for wide screens, and make pinned Feed chrome (header, banners, and quick capture) scroll or adapt cleanly in landscape and compact heights.
- **Narrow `androidTest` Integration Suite for Real Devices & Google Services**: Add a focused instrumented `androidTest` suite executed against real Android devices/emulators (separate from the fast, fully mocked JVM/Robolectric CI suite) to verify end-to-end Credential Manager Google Sign-In, live Firebase Auth + Firestore cross-device sync, offline persistence/reconnection, live security-rule enforcement, and real-device/emulator API 34+ Compose ATF (`enableAccessibilityChecks()`) pixel-contrast and accessibility-service audits.
- **Custom `:baselineprofile` Generator Module**: Add a dedicated Macrobenchmark `:baselineprofile` module (`androidx.baselineprofile`) run on a real Android device or Gradle Managed Device to generate and verify an app-specific `baseline-prof.txt` alongside `androidx.profileinstaller`.
- **Commit Executable Bit (`100755`) on `gradlew`**: Run `git update-index --chmod=+x gradlew` from a local clone (and remove the temporary `chmod +x gradlew` workarounds in `.github/workflows/ci.yml` and `.github/workflows/dependency-submission.yml`) so fresh checkouts can invoke `./gradlew` directly without losing permissions during GitHub sync.
- **Two-Way Plain-Text Sync**: Support two-way sync with human-readable plain-text files compatible with **Obsidian** (`.md`) or **Emacs Org-mode** (`.org`).
- **Home-Screen Widget (Jetpack Glance)**: Display open task count, quick-add trigger, and recent open items.
- **Gentle Daily Review Nudge**: Optional morning notification to prompt top-down reflection on non-commute days.
- **Fixed, Lightweight Context Tags**: Add optional lightweight tags (e.g., `Home`, `Errand`, `Quick`, `Deep`) for filtering the Monthly Spread on weekends.
- **Wear OS Companion UIs**: Build smartwatch companion views, including an optional quick voice-capture tile or companion sync.
- **Inline Natural-Language Date Parsing**: Support lightweight inline date parsing during quick capture (e.g., `"by Friday"`).
- **Firebase Crashlytics & Non-Fatal Error Reporting**: Add Firebase Crashlytics to report crashes and PII-free non-fatal Firestore errors (via `FirestoreErrorHandler` / `logFirestoreFailure`), and update the privacy policy and Google Play Store Data Safety / store metadata accordingly.
- **Non-English Localization & RTL Layout Support**: Prepare the app for non-English translations and RTL layouts, including `LayoutDirection`-aware horizontal navigation transitions in `SeshatRoute`.
- **Cross-Month Journal Search**: Replace the unbounded `< beforeMonth` real-time Archive snapshot listener in `FirestoreTaskRepository.observeClosedMonthsTasks` with bounded/paginated or one-shot reads, and support fast local search across active and archived months to find past tasks without opening closed months one by one.
- **Late-Synced Prior-Month Open Tasks Recovery**: Surface or re-prompt for prior-month open tasks synced from a previously offline device after a monthly rollover has already advanced `activeYearMonth`, so they do not wait unseen in a closed archive month until the next calendar month.
- **Atomic, Idempotent Monthly Rollover**: Generate deterministic carried-task IDs per `(parentId, targetMonth)`, execute single-batch online rollovers inside a Firestore transaction with `OPEN` preconditions, block offline empty-cache rollovers, refresh `targetYearMonth` on `ON_RESUME` across month boundaries in `MonthlyReflectionViewModel` while validating `targetMonth` against `clockProvider.currentYearMonth()` in `ExecuteMonthlyReflectionUseCase`, and tighten `firestore.rules` so rollover cannot overwrite `DONE`/`CROSSED_OUT` tasks to `MIGRATED` (coordinating with *Late-Synced Prior-Month Open Tasks Recovery*).
- **Firebase Hosting Workload Identity Federation, Environment Protection & JS Syntax Check**: Migrate Firebase Hosting workflows (`.github/workflows/firebase-hosting-*.yml`) from static service-account keys to Workload Identity Federation with GitHub `environment:` protection, and add a required `actions/setup-node` (Node 22) + `node --check hosting/public/delete-account.js` check to both workflows (keeping `.github/workflows/ci.yml` and `.github/workflows/firestore-rules.yml` free of `paths:` filters so required checks never deadlock non-matching PRs).
- **Streamline Firestore & Android CI/CD Workflows**:
  - Fold `.github/workflows/deploy-firestore.yml` into `.github/workflows/firestore-rules.yml` (`deploy-firestore` job with `needs: firestore-rules-test`, `environment: firestore-deploy`, and `id-token: write`), computing `deploy=true/false` at the end of `firestore-rules-test` via the existing `gh api` last-successful-`firestore-rules.yml`-run SHA query on `main` (not `github.event.before`, so prior failed runs are still caught automatically) plus `workflow_dispatch`, and delete `deploy-firestore.yml`.
  - In `.github/workflows/firestore-rules.yml`, drop the separate `FIREBASE_TOOLS_VERSION` pin and install `firebase-tools` via `npm ci` from `.github/firebase-deploy/package-lock.json` (keying npm/emulator caches on its hash; optionally move `@firebase/rules-unit-testing` into `.github/firebase-deploy/package.json` `devDependencies`, regenerate `package-lock.json`, and pass `--omit=dev` on deploy).
  - In `.github/workflows/deploy-play-internal.yml`, replace the `should-deploy` `grep -Ev` denylist with an explicit app/build/workflow allowlist (`app/src/(main|release)/`, `app/build.gradle.kts`, `app/proguard-rules.pro`, `app/compose_compiler_config.conf`, `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`, `gradlew`, `gradle/`, `fastlane/`, `Gemfile*`, `.github/actions/setup-android-ci/`, `.github/workflows/deploy-play-internal.yml`), and reuse `.github/actions/setup-android-ci/action.yml` by adding `inputs.generate-placeholder` (default `'true'`, passed as `'false'` from `deploy-play-internal.yml`).
  - Remove the redundant `keytool` `debug.keystore` generation step (`app/build.gradle.kts` falls back to `~/.android/debug.keystore`) and `SeshatScreenshotFlowRobolectricTest --rerun` fallback (`ScreenshotDirArgumentProvider` already declares `@get:OutputDirectory`) from `.github/workflows/ci.yml`, updating CI docs in `README.md` and `AGENTS.md`. Verify with YAML syntax checks, `firestore.test.js` against the local emulator, and `./gradlew qualityCheck :app:assembleDebug` without `debug.keystore`.
- **Idempotent Firestore Deletes, Simplified Error/Meta Policy & Offline `NOT_FOUND` Fix**:
  - In `firestore.rules`, inline `isSignedIn()` into `isOwner(userId)` (dropping 9 redundant `isSignedIn() &&` prefixes), match `journal_meta/state` literally, remove `hasImmutableTaskFieldsUnchanged()` and duplicate `createdAt` equality checks already covered by `affectedKeys().hasOnly(...)`, and allow `resource == null` on `delete` (`journal_meta/state`: `isOwner(userId)`; `tasks`: `isOwner(userId) && isValidId(taskId) && (resource == null || existing().status != 'MIGRATED' || !exists(...))`). Drop the redundant pre-delete `getDoc`/`get(Source.SERVER)` read in `hosting/public/delete-account.js` (plus unused `getDoc` import) and `FirestoreTaskRepository.deleteAllUserData()`, and update missing-doc delete tests in `firestore.test.js` (`assertSucceeds`) and `FirestoreTaskRepositoryTest`.
  - Delete `OperationType.kt` and replace `FirestoreErrorHandler.kt`'s unused JSON/FirebaseAuth logger with a concise `logFirestoreFailure(path, error)` helper that skips `CancellationException` and transient `UNAVAILABLE`/`DEADLINE_EXCEEDED` and redacts `users/<uid>`. Simplify `FirestoreTaskRepository.checkMetaExistence` to pass `DocumentLookupResult<*>` directly to `resolveMetaExistence` in `FirestoreWritePolicy.kt` (dropping `DocumentLookupResult<Boolean>` double-mapping while keeping `MetaExistence`'s 3-state logic).
  - Fix the latent offline `NOT_FOUND` crash when `MetaExistence.UNKNOWN` (offline + cache miss before `journal_meta/state` exists) triggers `metaRef.update(...)`: pass `ignoreNotFound = (metaExistence == MetaExistence.UNKNOWN)` to `commitWrite(...)` in `setLastDailyReflectionDate` and `applyRollover`, and catch `Code.NOT_FOUND` in `setLastDailyReflectionDate` (creating `journal_meta/state` if `date != null`). Update `FirestoreErrorHandlerTest` and `FirestoreWritePolicyTest`, and verify with `firestore.test.js` against the local emulator, `node --check hosting/public/delete-account.js`, and `./gradlew :app:check`.
- **Consolidate Local Draft DataStores & Fail-Loudly Error Handling**:
  - Delete `QuickCaptureDraftStoreSerializer.kt`, `RolloverDraftStoreSerializer.kt`, and `DataStoreStreamResilience.kt`. Back `DataStoreQuickCaptureDraftRepository` and `DataStoreRolloverDraftRepository` with a shared `preferencesDataStore("seshat_drafts")` (keyed by `quick_capture_<uid>` and `rollover_<uid>` JSON string with malformed-JSON fallback; already excluded from backup by `data_extraction_rules.xml`'s `<include>` allowlist), and replace infinite exponential `retryWhen` loops in `DataStorePreferencesRepository` (including `isSilentSignInSuppressed()`) with `.catchIoAsEmpty()`, removing `advanceTimeBy` retry tests (note: renaming the draft store drops unfinished local drafts once on upgrade).
  - Remove silent `try/catch` in `SettingsViewModel.onIntent` so local DataStore write failures propagate loudly (updating `SettingsViewModelTest`), and unify the 6 draft `try/catch` blocks in `QuickCaptureDraftController` and `MonthlyReflectionViewModel` via a `runDraftIo` helper catching only `IOException` (after rethrowing `CancellationException`).
  - Remove `rethrowIfPureCancellation` in `JournalViewModel` and `ArchiveViewModel`. In `JournalViewModel.runMutation`, rethrow `CancellationException` and `RuntimeException` (`IllegalArgumentException`/`IllegalStateException` fail loudly) while catching checked `Exception`s (`FirebaseException`, `IOException`) so `ShowStorageError` remains intact for transient `UNAVAILABLE` during `get(Source.DEFAULT)` without importing `com.google.firebase.*` in `presentation`. Update `FakeTaskRepository`, `FakeQuickCaptureDraftRepository`, `FakeRolloverDraftRepository`, and `JournalViewModelTest` to throw `IOException`, and verify with `./gradlew :app:check`.
- **Replace Custom Pre-Draw Gate with `core-splashscreen` & Simplify Auth/Session Wiring**:
  - Adopt `androidx.core:core-splashscreen` (`installSplashScreen().setKeepOnScreenCondition { displayPreferences == null }` + `Theme.SplashScreen` in `themes.xml`) and remove `MainActivity`'s custom `OnPreDrawListener`, `LifecycleEventObserver`, `SideEffect`, 500ms timeout coroutine, and `MainActivityPreDrawGateRobolectricTest`.
  - Delete `SeshatAuthActions.kt` (removing `SeshatApplication.authActions`), `UserSessionManager.kt`, `UserSessionManagerTest.kt` (already covered by `SeshatContainerTest`), and `SignOutReentrancyGuard`.
  - Make `GoogleCredentialAuthController` instantiable and overridable via `SeshatContainerOverrides.authController` with a shared `fetchGoogleAuthCredential(...)` helper across `attemptAutoSignIn`, `signInInteractively`, and `reauthenticateInteractively`. Inline `ActiveUserSession` management into `SeshatContainer`, flatten `AuthSessionCleanup.onAccountChanged`'s 4-nested `try/finally` into a cleanup step loop, and close `SignOutConfirmationDialog` immediately on confirm (`showSignOutConfirm = false`) in `SettingsScreen`. Update `SeshatContainerTest`, `AuthSessionCleanupTest`, and `MainActivityRobolectricTest`, and verify with `./gradlew :app:check -PincludeScreenshots`.
- **Split `ArchiveMonthViewModel`, Remove `DispatcherProvider` & Trim ViewModel/Navigation Boilerplate**:
  - Split `ArchiveMonthViewModel(yearMonth: YearMonth, taskRepository, buildArchiveUseCase)` out of `ArchiveViewModel` (registered in `SeshatContainer` via `createSavedStateHandle().toRoute<SeshatRoute.ArchiveMonth>()` -> `YearMonth.parse(route.yearMonth)`), exposing `ArchiveMonthUiState` + `ArchiveMonthIntent.RetryLoad` for MVI uniformity. Remove `SelectMonth`/`ClearSelectedMonth`, `selectedMonthFlow`, `DisposableEffect`, `archiveEntry` lookup, `SeshatNavigationActions`'s `detail?.takeIf` (keep `ArchiveMonthScreen`'s `takeIf` guard), and `parseArchiveYearMonthOrNull` (along with malformed-route tests in `SeshatNavigationTest` and `SeshatUiRobolectricTest`), splitting detail tests into `ArchiveMonthViewModelTest`.
  - Delete `DispatcherProvider.kt` and remove `.flowOn(dispatcherProvider.default)` + constructor wiring from `SeshatContainer`, `JournalViewModel`, `ArchiveViewModel`, and their tests (`TrackingDispatcher`, `TestDispatcherProvider`, and UI test harnesses; coordinate with *Consolidate UI Test Harnesses & Decouple `FakeTaskRepository`*).
  - Remove unused `RolloverTriageSummary` counts (`totalCount`, `decidedCount`, `carryOverCount`, `markDoneCount`, `crossOutCount`) and `typealias RolloverChoice` in `MonthlyReflectionContract` (updating `RolloverTriageCard` and tests). Make ViewModel dependencies non-null (`JournalViewModel`, `MonthlyReflectionViewModel`, `SettingsViewModel`), defaulting `savedStateHandle = SavedStateHandle()` to delete `fallbackEditingTaskId`. Replace `MetaEmission` + `journalMetaFlow.first {}` in `JournalViewModel` with `shareIn` + `latestJournalMeta` (preserving `metaSubscriptionCount == 1`, `taskMutationMutexes`, and `activeTasksById`).
  - Remove the 6 redundant `Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter)` wrappers in `*Destination` (`SeshatNavigationActions.kt`, already provided by `SeshatApp`), inline `FeedDestination`/`DailyReflectionDestination` and `TaskEditorFormState`/`TaskEditorActions`/`TaskEditorForm` (`TaskEditorBottomSheet.kt`), and keep `SeshatNavigationGraph` under Detekt's `LongParameterList` limit (max 8 non-default parameters) by keeping `JournalNavigationContent` or adding defaults to `onSignOut`, `feedListState`, and `reflectionListState`. Verify with `./gradlew :app:check`.
- **Adopt `FlowRow` for Responsive Banners/TopBar & Extract Shared `TargetDatePickerDialog`**:
  - Replace `LARGE_FONT_SCALE_THRESHOLD` `Column`/`Row` splits in `AuthScreen` (`AuthStatusBanner`, `AuthErrorBanner`—keeping icon+text inside a nested `Row` so the icon cannot orphan), `JournalPromptBanner`, and `EditorialTopBar` with `FlowRow` (without `Modifier.weight(1f)` so items wrap naturally on both `2x` font scaling and narrow/verbose-locale screens). Preserve `SettingsScreen.ThemePreferenceSelector` (`SingleChoiceSegmentedButtonRow` cannot wrap) and `TaskEditorLifecycleActions` (`weight(1f)` equal-width 2-button row) for accessibility.
  - Extract `TargetDatePickerDialog` in `presentation/components/` (forwarding `modifier` to `DatePickerDialog`) to replace `MonthlyReflectionDatePicker` (`MonthlyReflectionScreen`) and `TaskEditorDatePicker` (`TaskEditorBottomSheet`), and drop `NullableLocalDateSaver` (`LocalDate` is `Serializable`).
  - Run `./gradlew :app:check -PincludeScreenshots` and inspect the Light/Dark `2x` (`fontScale = 2.0f`) screenshot gallery and `SeshatAccessibilityRobolectricTest` to confirm visual alignment (wrapped `"Dismiss"` button left-alignment, vertically centered `AuthErrorIcon`, `JournalPromptBanner` on wide screens, and `EditorialTopBar` `"Read-only"` pill wrapping in `ArchiveMonthScreen`) with zero accessibility or clipping regressions.
- **Consolidate UI Test Harnesses & Decouple `FakeTaskRepository`**:
  - Unify `TimeTravelTestHarness`, `SeshatResilienceRobolectricTest.ResilienceHarness`, and `SeshatUiRobolectricTest.TestHarness` into a single configurable `SeshatUiTestHarness` in `testutil/` (preserving `"task-${nextTaskNumber++}"` IDs expected by `SeshatScreenshotFlowRobolectricTest` and `simulateProcessDeathForJournalViewModel()`), and merge `MutableTestClock` into `FakeClockProvider` (adding optional `monotonicIncrementSeconds`, `jumpTo`, `advanceDays`, and `advanceMonths`), updating all 4 Robolectric UI/screenshot/accessibility/resilience test suites.
  - Extract `Task.isValidId(id)` in `Task.kt` and reuse it in `FirestoreModels.kt` (removing the duplicate regex). Replace `FakeTaskRepository`'s `data.remote` payload-builder imports with `Task.isValidId` + `status != TaskStatus.MIGRATED` checks, and delete `FakeTaskRepositoryTest.kt`. Verify with `./gradlew :app:check -PincludeScreenshots`.
