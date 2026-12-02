# Seshat

**Seshat** is a calm, offline-capable Android rolling monthly bullet journal with real-time cross-device sync, built with Kotlin, Jetpack Compose, Material 3, Firebase Firestore, Google Sign-In (Android Credential Manager), and Jetpack DataStore. It preserves the tactile rhythm and healthy gravity of a paper bullet journal—always capturing into Today, flipping between newest-first daytime capture and oldest-to-newest reflection, keeping resolved tasks softly visible without visual noise, and treating missed days with zero guilt.

---

## Architecture & Project Structure

Seshat uses **Decoupled MVI + Ports & Adapters (Hexagonal / Clean Architecture)**, enforced automatically in tests via **Konsist** (`ArchitectureKonsistTest`).

```text
app/src/main/java/net/neoturbine/seshat/
├── domain/          # Pure Kotlin ONLY — immutable models, outbound repository/clock ports, and pure business use cases
│   ├── model/       # Task, TaskStatus, MonthFeed, RolloverDecision, Archive models, DisplayPreferences, JournalStats, UserAccount
│   ├── port/        # TaskRepository, AuthSessionRepository, ConnectivityRepository, JournalPreferencesRepository, ClockProvider, DispatcherProvider
│   └── usecase/     # BuildMonthFeedUseCase, BuildRolloverQueueUseCase, ExecuteMonthlyReflectionUseCase, BuildArchiveUseCase
├── data/            # Android & cloud persistence adapters implementing domain ports
│   ├── remote/      # Firestore DTOs, rule-aligned payload builders, and structured error logging
│   ├── local/       # Legacy Room schema & mappers (retained behind TaskRepository for potential local-only/plain-text adapters)
│   └── repository/  # FirestoreTaskRepository, FirebaseAuthSessionRepository, AndroidConnectivityRepository, DataStorePreferencesRepository, RoomTaskRepository
├── presentation/    # Jetpack Compose MVI UI depending strictly on domain & ui.theme
│   ├── journal/     # Feed & Daily Reflection MVI contract and ViewModel
│   ├── rollover/    # Monthly Reflection triage MVI contract and ViewModel
│   ├── archive/     # Past Months Archive MVI contract and ViewModel
│   ├── settings/    # Appearance & Google Account/Sync MVI contract and ViewModel
│   ├── navigation/  # Type-safe @Serializable routes, invalid-route guard helpers, and editorial transitions
│   ├── components/  # Reusable stateless composables (rows, quick capture, rollover banner, offline pill, header menu, task editor sheet)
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
  - **Guilt-Free Daily Reflection**: When the active month has entries to review, no Monthly Reflection is pending, and `lastDailyReflectionDate` is unset or earlier than today, Feed shows a calm, non-blocking Daily Reflection banner and the Daily Reflection screen shows an end-of-list completion control. Marking today read returns to Feed with an Undo snackbar and hides the prompt for the rest of the day across signed-in devices. UI copy and styling stay identical whether 1 day or many days have passed (zero streaks or overdue counts), and a pending Monthly Reflection suppresses the Daily Reflection prompt and covers that day's reflection once completed.
- **Authentication & Session Scoping**: Users sign in via Google Sign-In through Android Credential Manager (silent startup restore + explicit sign-in) bridged to Firebase Auth; anonymous auth is never used. Authenticated ViewModels and Firestore streams are scoped under `key(account.uid)` (`UserSessionScope`) so sign-out or account switches tear down listeners cleanly.
- **Zero-Trust Security Rules (`firestore.rules`)**: Global default-deny at root, strict `request.auth.uid == userId` isolation, field-type and length bounds (1–500 char titles), immutable creation fields, terminal `MIGRATED` lock, bounded server timestamps, and action-scoped update allowlists.
- **Offline Continuity**: Firestore's persistent local cache keeps reads and writes responsive offline and syncs automatically on reconnect. `AndroidConnectivityRepository` tracks validated network availability so the UI stays quiet online and surfaces only an understated `Offline · changes saved locally` pill when offline.
- **Per-Device Preferences & Builds**: Jetpack DataStore holds local appearance settings (`themePreference`, `dynamicColor`) with automatic corruption/IO recovery; `MainActivity` holds the first frame via `OnPreDrawListener` until preferences emit to avoid cold-start theme flashes. Android Auto Backup requires device encryption (`disableIfNoEncryptionCapabilities="true"`) for cloud backups. The legacy Room adapter (`RoomTaskRepository`) remains behind `TaskRepository` in case local-only or plain-text sync modes are wired later. Release builds enable R8 code and resource shrinking with `-dontobfuscate` and preserved line numbers for readable stack traces.

---

## Coding Guidelines

1. **Strict Layer Boundaries & Architectural Guardrails (Enforced by Konsist)**:
   - `domain` must stay **100% pure Kotlin** (`kotlin.*`, `java.time.*`, `kotlinx.coroutines.*` only)—never import `android.*`, `androidx.*`, Firebase, Room, DataStore, or Compose.
   - `data` may depend only on `domain` (never `presentation`). Keep Firestore DTOs/builders in `data.remote` and Room entities/DAOs in `data.local`.
   - `presentation` may depend only on `domain` and `ui.theme` (never `data`, Firebase, Room, or DataStore). Keep `presentation.components` stateless (no `ViewModel` parameters).
   - Only `app` (Composition Root) wires concrete `data` adapters and Credential Manager auth flows into `presentation` via a single type-safe Jetpack `viewModelFactory { initializer { ... } }` per `UserSessionScope` (revisit Hilt/Dagger only when multi-entry-point features such as WorkManager nudges, Glance widgets, or Wear OS land).
   - `ArchitectureKonsistTest` enforces layer boundaries, immutable `domain.model` properties, deterministic `ClockProvider` usage (no `.now()` / `System.currentTimeMillis()` in domain/presentation), 1:1 `UseCase` test coverage, MVI `ViewModel` contracts, unified `viewModelFactory` registration (no manual `ViewModelProvider.Factory` subclasses), stateless components, M3 theme tokens (no hardcoded `Color(0x...)`), Room placement, and zero-trust Firebase/Firestore guards. **Whenever you introduce or change architectural patterns, packages, MVI contracts, or persistence/design/security rules, update `ArchitectureKonsistTest` alongside the change so guardrails stay aligned with the codebase.**
2. **MVI Unidirectional Data Flow & Lifecycle Hygiene**:
   - Observe a single immutable `StateFlow<UiState>` per screen via `collectAsStateWithLifecycle()`.
   - Model user actions as sealed `Intent` types dispatched through `onIntent(...)`, and emit one-off UI events (Undo snackbars, rollover toasts, storage errors) via `SharedFlow<Effect>` rather than sticky state flags.
   - Never expose public `MutableStateFlow` or `MutableSharedFlow` properties from a `ViewModel`.
   - Execute sign-out cleanup inside `NonCancellable`, and build `GetCredentialRequest` with a single credential option per request for Android API 36 bottom-sheet responsiveness.
3. **Persistence Safety, Input Bounds & Privacy**:
   - Always initialize Firestore with `R.string.firestore_database_id` (never the default database) and keep client write payloads aligned 1:1 with `firestore.rules` (omit `@DocumentId`, strip `null` optional keys, use `FieldValue.serverTimestamp()`, and emit action-scoped partial updates).
   - Enforce `Task.MAX_TITLE_LENGTH` (`500` chars) consistently across UI inputs, ViewModels, domain use cases, and `firestore.rules`.
   - Guard Undo actions so stale snackbars cannot mutate tasks in closed/archived months.
   - Never log private user task text in crashes or diagnostics: route Firestore failures through `FirestoreErrorHandler` while rethrowing genuine `CancellationException`s, and keep local mappers fail-loud using column names only.
   - Never commit secrets or keystores (`.env`, `debug.keystore`, upload keystores, and emulator `*-debug.log` files remain gitignored).
4. **Visual Subtlety & Material 3 Rules**:
   - Never hardcode hex colors in composables; consume `MaterialTheme.colorScheme` and `SeshatThemeTokens.extendedColors`.
   - `DONE` (`x`) and `CROSSED_OUT` (`•`) rows share identical calibrated faded ink (`resolvedInk`) with strikethrough so resolved items recede without competing with `OPEN` bullets. In Past Months Archive, `MIGRATED` rows render with a right chevron (`>`) in `resolvedInk` **without strikethrough**.
   - Target-date pills (`by MMM d`) use neutral `outlineVariant` borders by default and shift to muted `tertiaryContainer` / `onTertiaryContainer` only when open and within 7 days of the target date.
   - Keep sync and navigation chrome quiet: show the offline pill only when offline (never flash "Syncing…" on online edits), keep header actions inside a single overflow menu (`⋮`) for **Past Months Archive** and **Settings**, name only the new month in the rollover banner without calling out missed months, and keep the Daily Reflection banner identical regardless of how many days have elapsed since the last reflection.
   - Preserve minimum `48dp × 48dp` touch targets (`minimumInteractiveComponentSize()`), meaningful `contentDescription` semantics, and stable `Modifier.testTag(...)` identifiers.
5. **Modern Android First (Zero Legacy Shims)**:
   - Target modern Pixel Android (`minSdk = 35`, `compileSdk = 36`, `targetSdk = 36`) using native `java.time` and Material You APIs without desugaring or legacy version branches.
   - Keep Gradle dependencies minimal—remove unused dependencies rather than commenting them out.
6. **Formatting, Static Analysis & Lint (Zero-Baseline, Gradle-First)**:
   - **Formatting (Spotless + ktlint)**: All Kotlin source files and Gradle Kotlin DSL scripts follow `ktlint_official` 4-space style (`.editorconfig`, max 120 chars). Auto-format with `./gradlew spotlessApply` and verify with `./gradlew spotlessCheck`.
   - **Static Analysis (Detekt 2.x + Compose Rules)**: Configured in `config/detekt/detekt.yml` with `io.nlopez.compose.rules:detekt`, `warningsAsErrors = true`, and HTML + SARIF report generation (`app/build/reports/detekt/`).
   - **Android Lint**: Configured strictly in `app/build.gradle.kts` (`abortOnError = true`, `warningsAsErrors = true`) with HTML + SARIF reports (`app/build/reports/lint-results-debug.*`).
   - **No Baselines**: Fix violations rather than introducing baseline files or broad suppressions. Run static quality gates via `./gradlew qualityCheck` (Spotless + Detekt + Android Lint) or the full verification suite via `./gradlew :app:check` (which adds `:app:testDebugUnitTest` including Konsist).
7. **Testing & Placeholder Conventions**:
   - **Placeholders & Fakes Only**: Never put real names, emails, personal task text, API keys, or live cloud credentials in tests, screenshot journeys, or CI. Use generic synthetic placeholders (e.g., `Example User`, `example@example.com`, `alice_uid_123` / `bob_uid_456`, synthetic IDs).
   - **Deterministic Time**: Inject `ClockProvider` for all date/time logic (using `MutableTestClock` / `TimeTravelTestHarness` for multi-month UI and screenshot journeys).
   - **Local Verification**: Run `./gradlew :app:check` for the complete Gradle-orchestrated quality and test suite (Spotless, Detekt + Compose Rules, strict Android Lint, JUnit 4, Konsist, coroutines-test, Room in-memory + Robolectric, Compose UI, and Light/Dark screenshot gallery generation under gitignored `app/build/reports/ui-screenshots/`), or `./gradlew :app:testDebugUnitTest` for unit/Konsist/Robolectric tests alone. Verify `firestore.rules` changes against the local emulator via `firestore.test.js`.
8. **Documentation & Backlog Convention**:
   - Until agent instructions and project docs are separated, `README.md` is the shared source of truth referenced by `AGENTS.md`, and all todos live in the single **Backlog** list below.
9. **Commit Messages (Conventional Commits)**:
   - Follow [Conventional Commits](https://www.conventionalcommits.org/) (`type(optional-scope): imperative summary`, e.g., `feat(navigation): migrate to type-safe serializable routes`, `perf(journal): offload feed projections to Dispatchers.Default`, `refactor(icons): replace material-icons-extended with local vectors`, `fix(rollover): guard stale cross-month undo`, `test(archive): add malformed route guard test`, `docs: add conventional commit guidelines`, `chore(deps): ...`).
   - Keep the subject line concise, lowercase, imperative, and without a trailing period; explain *why* in the commit body when non-obvious.

---

## Continuous Integration (GitHub Actions)

`.github/workflows/ci.yml` runs on every push or pull request to `main` (and via `workflow_dispatch`):

- Validates the committed Gradle Wrapper JAR via `gradle/actions/setup-gradle@v6` (`validate-wrappers: true`) and verifies the pinned Gradle 9.3.1 distribution SHA-256 (`distributionSha256Sum`) via `gradle/wrapper/gradle-wrapper.properties`.
- Generates a disposable debug keystore via `keytool` and a deterministic placeholder `app/google-services.json` on the fly so builds and tests require zero repository secrets.
- Runs `./gradlew :app:assembleDebug :app:check --rerun --stacktrace`, which executes Spotless formatting checks, Detekt + Compose Rules static analysis, strict Android Lint, and the full unit, Konsist, and Robolectric screenshot test suite.
- **GitHub Code Scanning (SARIF)**: Uploads Android Lint (`android-lint`) and Detekt (`detekt`) SARIF reports via `github/codeql-action/upload-sarif@v4` (non-blocking if Code Scanning is unavailable on the repository).
- **Live Screenshot Gallery (GitHub Pages, `main` only)**: Deploys the interactive Light/Dark HTML screenshot gallery (theme filter tabs, section jump pills, touch-swipeable lightbox) to GitHub Pages and posts a direct link in the Job Summary.
- Uploads five workflow artifacts retained for 30 days: **`seshat-ui-screenshots`**, **`seshat-unit-test-report`**, **`seshat-android-lint-report`**, **`seshat-detekt-report`**, and **`seshat-debug-apk`**.

---

## Backlog

Single unified todo list (unprioritized; engineering work includes dedicated unit/Robolectric tests as part of its scope):

- **Separate `README.md` and `AGENTS.md`**: Split agent/contributor coding guidelines, architecture guardrails, and backlog management out of `README.md` into dedicated agent/contributor documentation so `README.md` stays focused on project overview and usage.
- **Screen Modularization & Explicit `@Immutable` Presentation Contracts**: Extract Monthly Reflection triage cards and Settings preview/backup cards into focused subcomponent files (< 500 lines per file) and annotate presentation UI state classes with `@Immutable` while keeping Domain pure Kotlin.
- **Edge-Case UI & State Resilience Tests**: Add unit and Robolectric tests for remaining edge cases such as rapid multi-tap snackbar replacement timing, repeated rotation across all secondary screens, and multi-year archive scroll/state resilience.
- **Tablet & Foldable Adaptive Layouts**: Detect Material 3 Window Size Classes (`Compact`, `Medium`, `Expanded`), switch bottom `NavigationBar` to side `NavigationRail` on wider displays, upgrade Past Months Archive to a canonical two-pane List-Detail layout, and adapt Monthly Reflection triage cards for wide screens.
- **Narrow `androidTest` Integration Suite for Real Devices & Google Services**: Add a focused instrumented `androidTest` suite executed against real Android devices/emulators (separate from the fast, fully mocked JVM/Robolectric CI suite) to verify end-to-end Credential Manager Google Sign-In, live Firebase Auth + Firestore cross-device sync, offline persistence/reconnection, and live security-rule enforcement.
- **Commit Executable Bit (`100755`) on `gradlew`**: Run `git update-index --chmod=+x gradlew` from a local clone (and remove the temporary `chmod +x gradlew` workaround in `.github/workflows/ci.yml`) so fresh checkouts can invoke `./gradlew` directly without losing permissions during GitHub sync.
- **Two-Way Plain-Text Sync**: Support two-way sync with human-readable plain-text files compatible with **Obsidian** (`.md`) or **Emacs Org-mode** (`.org`).
- **Home-Screen Widget (Jetpack Glance)**: Display open task count, quick-add trigger, and recent open items.
- **Gentle Daily Review Nudge**: Optional morning notification to prompt top-down reflection on non-commute days.
- **Fixed, Lightweight Context Tags**: Add optional lightweight tags (e.g., `Home`, `Errand`, `Quick`, `Deep`) for filtering the Monthly Spread on weekends.
- **Wear OS Companion UIs**: Build smartwatch companion views, including an optional quick voice-capture tile or companion sync.
- **Cross Out vs. Delete UX Refinement**: Refine the distinction between crossing out and deleting tasks, with optional visual distinction controls.
- **Inline Natural-Language Date Parsing**: Support lightweight inline date parsing during quick capture (e.g., `"by Friday"`).
- **Launcher Icon Illustration Refinement**: Refine the custom monochrome Seshat launcher icon illustration.
