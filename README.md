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
- **Firestore Rules & Indexes CD (`.github/workflows/deploy-firestore.yml`)** *(after `Firestore Security Rules` succeeds on `main`, plus manual dispatch)*: Checks whether `firestore.rules`, `firestore.indexes.json`, `firebase.json`, or `.firebaserc` changed, authenticates to Google Cloud via Workload Identity Federation inside the `main`-restricted `firestore-deploy` GitHub Environment, and runs `firebase deploy --only firestore:rules,firestore:indexes --non-interactive` with the pinned Firebase CLI.
- **Dependency Submission (`.github/workflows/dependency-submission.yml`)** *(pushes to `main` and manual dispatch)*: Submits the resolved Gradle dependency graph via `gradle/actions/dependency-submission` to power GitHub Dependency Graph insights and security alerts.
- **Google Play Internal Testing CD (`.github/workflows/deploy-play-internal.yml`)** *(after `Android CI` succeeds on `main`, plus manual dispatch)*: Checks whether app or build files changed (skipping doc-, hosting-, or Firestore-rules-only commits), decodes the real `app/google-services.json` and upload keystore from the `main`-restricted `play-internal` GitHub Environment, computes a monotonically increasing `versionCode` / `versionName` via `SESHAT_VERSION_CODE` / `SESHAT_VERSION_NAME`, runs `:app:lintVitalRelease :app:bundleRelease`, authenticates to Google Cloud via Workload Identity Federation (`google-github-actions/auth`), and publishes the signed `.aab` to Google Play's `internal` track via Fastlane (`fastlane/Fastfile`).
- **Dependabot (`.github/dependabot.yml`)** *(weekly on Mondays at 5:00 PM Central Time)*: Automates GitHub Actions workflow bumps and grouped Gradle Version Catalog (`gradle/libs.versions.toml`) updates with a supply-chain cooldown and Conventional Commit prefixes, grouping tightly coupled toolchains (`kotlin-toolchain`, `androidx-and-compose`, `firebase-and-google`, `static-analysis`, `testing`) while ignoring major AGP upgrades and keeping Gradle Wrapper upgrades manual.

See [`AGENTS.md`](./AGENTS.md) for detailed CI, testing, and screenshot coverage rules.

---

## Backlog

Single unified todo list (unprioritized; engineering work includes dedicated unit/Robolectric tests as part of its scope):

- **Edge-Case UI & State Resilience Tests**: Add unit and Robolectric tests for remaining edge cases such as rapid multi-tap snackbar replacement timing, repeated rotation across all secondary screens, multi-year archive scroll/state resilience, and `StateRestorationTester` process-death coverage; back `editingTaskId` with `SavedStateHandle`, make `UndoAction` status reverts partial so they do not clobber subsequent edits, move `navigateToFeedTab()` outside `activeSnackbarJob` while dismissing snackbars on navigation, and serialize rapid per-task `toggleDone`/`toggleCrossedOut` calls against `latestActiveTasksById`.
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
- **Firebase Crashlytics & Non-Fatal Error Reporting**: Add Firebase Crashlytics to report crashes and PII-free non-fatal Firestore errors (via `FirestoreErrorHandler`), and update the privacy policy and Google Play Store Data Safety / store metadata accordingly.
- **Locale-Aware Formatting & Compose `@Preview` Readiness**: Replace `Locale.getDefault()` with `LocalConfiguration.current.locales[0]`, use Android `<plurals>` for carryover counts and `DateFormat.getBestDateTimePattern` for region-aware date formatting (e.g., US vs. UK English), and add `@PreviewLightDark` coverage for core components.
- **Non-English Localization & RTL Layout Support**: Prepare the app for non-English translations and RTL layouts, including `LayoutDirection`-aware horizontal navigation transitions in `SeshatRoute`.
- **Isolated Component & Missing ViewModel/Screen Tests**: Add focused Robolectric tests for core components (`TaskRow`, `ArchiveTaskRow`, `QuickCaptureBar`, `TaskEditorBottomSheet`, `RolloverTriageCard`, `AccountSyncCard`), consolidate `TaskRow` from 3 TalkBack focus stops to 1 with semantics tests, and cover missing ViewModel/UI/activity paths (stream error states, sign-out confirmation dialog, `AuthScreen` errors, `MonthlyReflectionScreen` retry/commit-error/all-clear states, and `MainActivity` pre-draw gate / `SeshatAuthenticatedRoot` lifecycle).
- **In-App Account & Cloud Data Deletion**: Add a Settings flow (aligned with Google Play's Account Deletion Policy) to delete all user tasks and `journal_meta/state` (updating `firestore.rules` accordingly) and delete the Firebase Auth account.
- **Cross-Month Journal Search**: Replace the unbounded `< beforeMonth` real-time Archive snapshot listener in `FirestoreTaskRepository.observeClosedMonthsTasks` with bounded/paginated or one-shot reads, and support fast local search across active and archived months to find past tasks without opening closed months one by one.
- **Late-Synced Prior-Month Open Tasks Recovery**: Surface or re-prompt for prior-month open tasks synced from a previously offline device after a monthly rollover has already advanced `activeYearMonth`, so they do not wait unseen in a closed archive month until the next calendar month.
- **Quiet Local Auto-Save for Quick Capture Drafts**: Persist unfinished Quick Capture text locally per signed-in user (using typed Jetpack DataStore) so interruptions such as incoming calls, app eviction, or device restarts never lose an in-progress capture.
- **Atomic, Idempotent Monthly Rollover**: Generate deterministic carried-task IDs per `(parentId, targetMonth)`, execute single-batch online rollovers inside a Firestore transaction with `OPEN` preconditions, block offline empty-cache rollovers, refresh `targetYearMonth` on `ON_RESUME` across month boundaries in `MonthlyReflectionViewModel` while validating `targetMonth` against `clockProvider.currentYearMonth()` in `ExecuteMonthlyReflectionUseCase`, and tighten `firestore.rules` so rollover cannot overwrite `DONE`/`CROSSED_OUT` tasks to `MIGRATED` (coordinating with *Late-Synced Prior-Month Open Tasks Recovery*).
- **Single-Write Atomic Task Updates & Meta-Bootstrap Simplification**: Merge the two mutually exclusive task-update allowlists in `firestore.rules` (details vs. status) into one allowlist so combined edits/undos commit atomically in a single Firestore write, and consolidate duplicated `journal_meta/state` bootstrap paths in `FirestoreTaskRepository`.
- **Auth Sign-Out & External Revocation Hardening**: Add an `isSigningOut` re-entrancy guard in `MainActivity`, clear rollover drafts and Firestore local persistence when auth is revoked externally (`account == null`), and handle `ClearCredentialException` without leaving silent auto-re-auth active.
- **Connectivity Callback & DataStore Stream Resilience**: Share a single `NetworkCallback` in `AndroidConnectivityRepository` using callback parameters rather than racy `activeNetwork` lookups, and prevent transient `IOException`s in `DataStorePreferencesRepository` (and `DataStoreRolloverDraftRepository`) from permanently terminating preference flows.
- **Firebase Hosting Workload Identity Federation & Environment Protection**: Migrate Firebase Hosting workflows (`.github/workflows/firebase-hosting-*.yml`) from static service-account keys to Workload Identity Federation with GitHub `environment:` protection.
- **Lockfile-Pinned `firebase-tools` in Firestore Deploy CD**: Pin `firebase-tools` transitive npm dependencies via a lockfile and `npm ci` in `.github/workflows/deploy-firestore.yml`.
- **Domain `Task` Invariants & Firestore Contract Hardening**: Enforce `Task` `init` invariants, reject unknown statuses and oversized titles instead of silently degrading in `FirestoreModels`, and optionally validate `firestore.test.js` against Kotlin-generated payloads.
- **Compose Recomposition Polish**: Extract `editingTask` out of `JournalUiState` and stabilize `TaskRow` item lambdas to minimize unnecessary list recompositions.
