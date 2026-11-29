# Seshat

**Seshat** is a calm, local-first Android rolling monthly bullet journal built with Kotlin, Jetpack Compose, Material 3, Room, and Jetpack DataStore. It preserves the tactile rhythm and healthy gravity of a paper bullet journal—always capturing into Today, flipping between newest-first daytime capture and oldest-to-newest reflection, keeping resolved tasks softly visible without visual noise, and treating missed days with zero guilt.

---

## Architecture & Project Structure

Seshat uses **Decoupled MVI + Ports & Adapters (Hexagonal / Clean Architecture)**, enforced automatically in CI/local test runs via **Konsist** (`ArchitectureKonsistTest`).

```text
app/src/main/java/net/neoturbine/seshat/
├── domain/          # Pure Kotlin ONLY — zero Android, Room, DataStore, or Compose imports
│   ├── model/       # Immutable entities (Task, TaskStatus, MonthFeed, RolloverDecision, ArchivedMonthSummary/Detail, ThemePreference, DisplayPreferences, JournalStats)
│   ├── port/        # Outbound interfaces (TaskRepository, JournalPreferencesRepository, ClockProvider)
│   └── usecase/     # Pure business rules (BuildMonthFeedUseCase, BuildRolloverQueueUseCase, ExecuteMonthlyReflectionUseCase, BuildArchiveUseCase)
├── data/            # Android persistence adapters implementing domain ports
│   ├── local/       # Room TaskEntity & JournalMetaEntity (v2 with MIGRATION_1_2), TaskDao (atomic @Transaction rollover, rolling-window feed, archive & stats queries), SeshatDatabase, fail-loud non-PII mappers
│   └── repository/  # RoomTaskRepository, DataStorePreferencesRepository (appearance prefs with corruption/IO recovery)
├── presentation/    # Jetpack Compose MVI UI depending strictly on domain
│   ├── journal/     # JournalContract, JournalViewModel (isolated captureText flow, rolling-window feed, reflection, rollover detection)
│   ├── rollover/    # MonthlyReflectionContract, MonthlyReflectionViewModel (scrollable prior-month triage, atomic commit & error recovery)
│   ├── archive/     # ArchiveContract, ArchiveViewModel (closed months list & read-only snapshot viewer)
│   ├── settings/    # SettingsContract, SettingsViewModel (theme mode, Dynamic Color & local durability stats)
│   ├── components/  # Stateless composables (TaskRow, ArchiveTaskRow, QuickCaptureBar, RolloverBanner, JournalHeaderMenu, TaskEditorBottomSheet)
│   ├── screens/     # FeedScreen, DailyReflectionScreen, MonthlyReflectionScreen, ArchiveListScreen, ArchiveMonthScreen, SettingsScreen
│   └── SeshatApp.kt # Conditional M3 NavigationBar shell + non-blocking SnackbarHost + NavHost + ON_RESUME clock refresh
├── ui/theme/        # Warm Paper & Ink M3 Light/Dark schemes, SeshatExtendedColors calibrated ink tokens & bundled typography
└── app/             # Composition root (SeshatApplication, SeshatContainer) wiring adapters to UI
```

### Persistence Schema (`tasks` & `journal_meta`) & Backup Durability
Seshat stores all journal state in Room (`version = 2` with non-destructive `MIGRATION_1_2`): a `tasks` table modeling both **Daily Logs** (`carryover_count == 0`) and the **Monthly Spread** (`carryover_count >= 1`) via append-only rollover snapshots (`MIGRATED` + `origin_task_id` + `carryover_count + 1`), alongside a single-row `journal_meta` table storing `active_year_month` so closing-month updates, carried-over inserts, and advancing the active month commit atomically inside one Room `@Transaction`. Quick Capture always stamps `loggedDate` and `activeMonth` directly from the clock; main views render a rolling window (`activeMonth >= activeYearMonth`), while Monthly Reflection triages only prior-month open tasks (`activeMonth < targetMonth`). Jetpack DataStore holds appearance preferences only (`themePreference`, `dynamicColor`) with automatic corruption/IO recovery. Release builds enable R8 code and resource shrinking with `-dontobfuscate` and preserved line numbers for readable open-source stack traces. Device durability relies on **Android Auto Backup** (`disableIfNoEncryptionCapabilities="true"` for cloud backups) and device-to-device transfers (`backup_rules.xml` & `data_extraction_rules.xml`).

---

## Coding Guidelines

1. **Strict Layer Boundaries (Enforced by Konsist)**:
   - `domain` must remain **100% pure Kotlin** (`kotlin.*`, `java.time.*`, `kotlinx.coroutines.*` only). Never import `android.*`, `androidx.*`, Room, DataStore, or Compose into `domain`.
   - `data` may depend only on `domain` (never `presentation`). All Room `@Entity` and `@Dao` classes belong strictly inside `data.local`.
   - `presentation` may depend only on `domain` and `ui.theme` (never `data`, `androidx.room.*`, or `androidx.datastore.*`).
   - Only `app` (Composition Root) wires concrete `data` implementations into `presentation` factories.
2. **MVI Unidirectional Data Flow**:
   - Every screen observes a single immutable `StateFlow<UiState>` via `collectAsStateWithLifecycle()`.
   - User interactions are modeled as discrete sealed `Intent` types dispatched through `onIntent(...)`.
   - One-off UI events (e.g., Undo snackbars, rollover completion navigation/toast) are emitted via `SharedFlow<Effect>`, never stored as sticky flags in `UiState`.
   - `ViewModel` classes must never expose public `MutableStateFlow` or `MutableSharedFlow` properties.
3. **Visual Subtlety & Material 3 Rules**:
   - Never hardcode hex colors inside composables; consume `MaterialTheme.colorScheme` and `SeshatThemeTokens.extendedColors` defined in `ui/theme/Color.kt` and `Theme.kt`.
   - `DONE` (`x`) and `CROSSED_OUT` (`•`) rows intentionally share identical calibrated faded ink (`SeshatThemeTokens.extendedColors.resolvedInk` — tuned separately for Archival Parchment daylight legibility, Evening Desk OLED contrast, and Material You Dynamic Color) with strikethrough so resolved items recede softly and never compete with `OPEN` bullets.
   - In the read-only Past Months Archive, `MIGRATED` rows render with a classic right chevron (`>`) in the same calibrated `resolvedInk` **without strikethrough**, keeping carried-forward history distinct from completed and crossed-out entries.
   - Optional target-date pills (`by MMM d`) use neutral `outlineVariant` borders by default and shift to muted `tertiaryContainer` / `onTertiaryContainer` only when open and within 7 days of the target date.
   - All interactive controls must preserve a minimum `48dp × 48dp` touch target (`minimumInteractiveComponentSize()`), meaningful `contentDescription` semantics, and stable `Modifier.testTag(...)` identifiers.
4. **Modern Android First (Zero Legacy Shims)**:
   - Targets modern Pixel Android (`minSdk = 35`, `compileSdk = 36`, `targetSdk = 36`) using native `java.time` (`LocalDate`, `YearMonth`, `Instant`) and native Material You dynamic color APIs without desugaring or legacy version branches.
   - Keep Gradle dependencies minimal—actively remove any unused dependencies rather than leaving them commented out.
5. **Testing Conventions**:
   - Run all verification locally via `gradle :app:testDebugUnitTest` (JUnit 4, Konsist, `kotlinx-coroutines-test`, Room in-memory + Robolectric, Compose UI test).
   - Inject `ClockProvider` for all date/time logic so day boundaries, 7-day deadline shifts, and month rollovers remain deterministic under test.

---

## Delivery Milestones

### Milestone 1: Usable Core Feed *(Implemented)*
- Clean Gradle project (`minSdk = 35`, zero unused dependencies), Room 11-column schema, Jetpack DataStore preferences, Warm Paper & Ink editorial theme with bundled local fonts (`Newsreader`, `Plus Jakarta Sans`, `JetBrains Mono`), custom minimalist adaptive launcher icon, and pure-Kotlin domain/MVI architecture enforced by Konsist.
- **Feed Tab (Newest-First)**: Editorial active-month header with open-task counter, persistent plain-text Quick-Capture Bar directly below the header, Daily Log sections grouped newest-first (omitting empty days), and carried-over Monthly Spread section below.
- **Daily Reflection Tab (Oldest-to-Newest)**: Opens directly at the top of the carried-over Monthly Spread followed by Daily Logs ascending down to Today, with in-place task actions.
- **Task Lifecycle & Editing**: `OPEN` (`•`), `DONE` (`x`), and `CROSSED_OUT` (`•`) toggles with unified faded strikethrough styling, Undo snackbar, long-press / overflow contextual menu, and clean Material 3 Modal Bottom Sheet editor with UTC Material 3 DatePicker for optional target dates.
- **Automated Verification**: Konsist architecture guardrails, pure-Kotlin domain & ViewModel unit tests, Room in-memory DAO tests, and Robolectric Compose UI tests.

### Milestone 2: Monthly Rollover & Archive *(Implemented)*
- **Month-Change Detection & Guilt-Free Banner**: Automatically detects `YearMonth.now() > activeYearMonth` (including foreground `ON_RESUME` clock refresh) and surfaces a calm top-of-feed banner naming only the new month (`"<Month> is here — Start Rollover"`) without blocking quick capture or calling out missed months. A single minimal header overflow menu (`⋮`) houses **Past Months Archive** and **Settings**.
- **Monthly Reflection (Rollover Gate)**: Full-screen scrollable checklist ordered oldest-to-newest with a target-month-only header, universal low-pressure `"Carry forward as-is, edit into a smaller next step, or drop (cross out)?"` nudge, carryover history badges (`>= 1` month), explicit per-item decisions (**Carry over**, **Edit & carry** with inline title editor + optional target date defaulting to the existing date only if upcoming and clearing past dates without guilt while preserving original archival history, **Mark done**, **Cross out**), zero-open-tasks fast path, and an atomic Room `@Transaction` commit bar at the bottom using the append-only snapshot model (`MIGRATED` + `origin_task_id` + `carryover_count + 1`).
- **Multi-Month Gaps & Year Boundaries**: Advances directly across 2+ skipped calendar months (e.g., Sep → Dec) and year boundaries (Dec → Jan) in a single pass with zero empty intermediate months.
- **Read-Only Past Months Archive**: Lists closed `YearMonth` snapshots in reverse chronological order with summary counts (`done · carried · dropped`) and opens a strictly read-only month view rendering `DONE` (`x` strikethrough), `CROSSED_OUT` (`•` strikethrough), and `MIGRATED` (`>` faded, no strikethrough).
- **Automated Verification**: Pure-Kotlin domain unit tests covering multi-month gaps, empty/all-resolved months, year boundaries, edit/date history preservation, and early-rollover guards; ViewModel unit tests; Room transactional DAO Robolectric tests; Compose UI Robolectric tests; and Konsist architecture verification.

### Milestone 3: Durability & Visual Polish *(Implemented)*
- **Settings & Appearance Preferences**: Full-screen **Settings** route accessible from the header overflow menu (`⋮`) with DataStore-persisted **System / Light / Dark** theme mode selection, reactive edge-to-edge system bar icon contrast syncing, a **Material You Dynamic Color** toggle, an inline **Live Ink Preview** card showing open vs. resolved contrast in real time, and an editorial **Data & Backup** status card summarizing local entries and archived months.
- **Calibrated Light & Dark Contrast Tokens**: Replaced the single flat `0.36f` alpha with dedicated `SeshatExtendedColors` tokens (`resolvedInk`, `resolvedOutline`, `resolvedContainer`, `mutedActionIcon`) calibrated separately for *Archival Parchment* daylight scanning (`#8C857A`), *Evening Desk* OLED legibility (`#6E6960`), and Material You Dynamic Color palettes across active rows and Past Months Archive views.
- **Android Auto Backup Hardening**: Audited and updated `backup_rules.xml` and `data_extraction_rules.xml` (`cloud-backup` and `device-transfer`) to back up the full SQLite database directory (ensuring Room WAL/SHM journals stay consistent with `seshat.db`) alongside Jetpack DataStore preferences. Manual JSON export/import was intentionally omitted for v1 in favor of Android Auto Backup, with plain-text two-way sync deferred to the v2 backlog.
- **Automated Verification**: ViewModel unit tests (`SettingsViewModelTest`), Room journal-stats DAO Robolectric tests, Compose UI Robolectric tests covering Settings navigation and live preference toggles, and Konsist architecture verification.

---

## Continuous Integration (GitHub Actions)

The `.github/workflows/ci.yml` workflow runs automatically on every push or pull request targeting `main` (and can also be triggered manually via `workflow_dispatch`):

- Generates a fresh, disposable debug signing keystore via `keytool` and a deterministic placeholder `app/google-services.json` on the fly so JVM and Robolectric tests always run repeatably with mocked external services and zero repository secrets.
- Builds the debug APK (`:app:assembleDebug`) and runs the full JVM test suite (`:app:testDebugUnitTest`, covering Konsist architecture rules, pure-Kotlin domain/ViewModel tests, Room DAO tests, and Robolectric multi-month UI & sync screenshot journeys).
- **Live Mobile-Friendly Screenshot Gallery (GitHub Pages, `main` only)**: On successful `main` branch runs, deploys the interactive Light/Dark HTML gallery (with theme filter tabs, section jump pills, and a touch-swipeable fullscreen lightbox) directly to GitHub Pages and prints a clickable link in the Job Summary. Enable once in your repo via **Settings → Pages → Build and deployment → Source: GitHub Actions**.
- Retains three downloadable workflow artifacts for 30 days (useful for PRs and historical runs):
  - **`seshat-ui-screenshots`**: Full Light & Dark PNG set plus interactive `index.html` gallery.
  - **`seshat-unit-test-report`**: JUnit HTML test report.
  - **`seshat-debug-apk`**: Compiled debug APK (uploaded on successful builds).

---

### Engineering & Polish Backlog

Tracked architectural, performance, and adaptive-UI enhancements (each item includes dedicated unit/Robolectric tests as part of its scope):

1. **Offload Feed & Archive Projections to `Dispatchers.Default`**: Inject a `DispatcherProvider` and apply `.flowOn(defaultDispatcher)` on month feed and archive summary/detail flows so sorting large multi-year histories stays off the main thread *(includes unit tests with an injectable test dispatcher)*.
2. **Smooth Editorial Navigation Transitions**: Add subtle, fast (< 250 ms) directional slide + fade transitions for drill-down screens (Monthly Reflection, Archive, Settings) and gentle crossfade between Feed and Daily Reflection tabs *(includes navigation UI tests)*.
3. **Room Schema Export, Composite Indexing & Migration Test Harness**: Enable `exportSchema = true` with committed Room schema JSONs and add a composite index on `(active_month, status, logged_date)` for faster feed/archive queries *(includes Room migration & schema verification tests)*.
4. **Type-Safe `@Serializable` Navigation & Invalid-Route Guard**: Migrate string routes to Kotlin Serialization `@Serializable` route definitions in Navigation Compose and add a safe fallback/pop guard if an archive month parameter is ever malformed *(includes navigation argument tests)*.
5. **Screen Modularization & Explicit `@Immutable` Presentation Contracts**: Extract Monthly Reflection triage cards and Settings preview/backup cards into focused subcomponent files (< 500 lines per file) and annotate presentation UI state classes with `@Immutable` while keeping Domain pure Kotlin *(includes Konsist & UI regression verification)*.
6. **Replace `material-icons-extended` With Local Vector Drawables & Rename Starter Theme**: Export the ~11 used extended icons as lightweight local vector drawables, remove the heavy `material-icons-extended` dependency for faster debug builds, and rename `Theme.MyApplication` to `Theme.Seshat` *(includes UI & build verification)*.
7. **Existing Pre-Audit Test Coverage Gaps**: Add unit and Robolectric tests for remaining untested pre-audit edge cases (such as rapid multi-tap snackbar replacement timing, repeated rotation across all secondary screens, and multi-year archive scroll/state resilience).
8. **Tablet & Foldable Adaptive Layouts**: Detect Material 3 Window Size Classes (`Compact`, `Medium`, `Expanded`), switch bottom `NavigationBar` to side `NavigationRail` on wider displays, upgrade Past Months Archive to a canonical two-pane List-Detail layout, and adapt Monthly Reflection triage cards for wide screens *(includes adaptive layout Robolectric tests)*.
9. **Narrow `androidTest` Integration Suite for Real Devices & Google Services**: Add a focused instrumented `androidTest` suite executed against real Android devices/emulators (kept separate from the fast, fully mocked JVM/Robolectric CI suite) to verify end-to-end Credential Manager Google Sign-In, live Firebase Auth + Firestore cross-device sync, offline persistence/reconnection, and live security-rule enforcement.

---

## Future / v2 Backlog *(Post-Usage Validation)*

Only pursue after daily v1 usage validates real need:

- Embed Gradle Wrapper files (`gradlew`, `gradlew.bat`, and `gradle/wrapper/gradle-wrapper.jar`) so local contributors and CI can invoke `./gradlew` directly even though AI Studio runs `gradle` without the wrapper by default.
- Two-way sync with human-readable plain-text files compatible with **Obsidian** (`.md`) or **Emacs Org-mode** (`.org`).
- Home-screen widget via Jetpack Glance (open count, quick-add trigger, recent open items).
- Single gentle daily review nudge (optional morning notification to prompt top-down reflection on non-commute days).
- Fixed, lightweight context tags (e.g., `Home`, `Errand`, `Quick`, `Deep`) for filtering the Monthly Spread on weekends.
- Optional Wear OS quick voice-capture tile or companion sync.
- Cross Out vs. Delete UX refinement and optional visual distinction controls.
- Wear OS / smartwatch companion UIs.
- Lightweight inline natural-language date parsing during quick capture (e.g., `"by Friday"`).
- Custom monochrome Seshat launcher icon illustration refinement.
