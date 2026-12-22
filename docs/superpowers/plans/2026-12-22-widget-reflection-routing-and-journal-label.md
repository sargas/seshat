# Widget Reflection Routing & "Journal" Label Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Route Reflection Status widget taps (`DAILY_PENDING`, `MONTHLY_PENDING`) directly into Daily Reflection or Monthly Reflection using live journal state (with reactive external-completion catch-up), and rename user-facing `"Feed"` copy to `"Journal"`.

**Architecture:** Introduce a pure-Kotlin `AppLaunchTarget` / `AppLaunchRequest` contract in `domain.model` so `widget` and `MainActivity` stay decoupled under `ArchitectureKonsistTest`. `ReflectionWidgetRenderer` attaches `AppLaunchTarget.REFLECTION` for pending reflection states (and `JOURNAL` otherwise); `MainActivity` parses cold/warm intents into monotonic one-shot requests; `SeshatApp` refreshes the clock and routes via live `JournalUiState.reflectionStatus`; `MonthlyReflectionViewModel` continuously observes `observeJournalMeta()` (and prior open tasks in recovery mode) to pop cleanly back to Journal if another device already finished rollover.

**Tech Stack:** Kotlin, Jetpack Compose, Material 3, Android AppWidgets (`RemoteViews` / `PendingIntent`), Navigation Compose (type-safe `@Serializable` routes), Coroutines/Flow, JUnit 4, Robolectric, Konsist, Spotless, Detekt, Android Lint.

**Spec:** `docs/superpowers/specs/2026-12-22-widget-reflection-routing-and-journal-label-design.md`

## Global Constraints

- `domain` must remain 100% pure Kotlin (`kotlin.*`, `java.time.*`, `kotlinx.coroutines.*` only) with immutable `val` properties only (`ArchitectureKonsistTest`).
- `widget` depends only on `domain`; `presentation` depends only on `domain` and `ui.theme`; `MainActivity` must not import `widget.*` or `data.*`.
- Keep all copy guilt-free (zero task counts, streaks, overdue counters, or private user text in widgets or snackbars).
- Keep internal Kotlin class/route/test-tag/resource-key identifiers (`FeedScreen`, `MonthFeed`, `SeshatRoute.Feed`, `nav_feed`, `nav_tab_feed`) unchanged; update only user-facing strings, docs, tests, and screenshot labels to `"Journal"`.
- Format with `./gradlew spotlessApply` and verify with `./gradlew :app:check` and `./gradlew :app:testDebugUnitTest -PincludeScreenshots`.
- Never commit secrets or real user data; use synthetic placeholders (`Example User`, `alice_uid_123`) in tests.

## Review Focus

1. **Launched from Android Recents (`FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY`)**: Re-opening Seshat from Recents after a prior widget reflection launch must return `AppLaunchTarget.JOURNAL` and never replay reflection routing. *(Pinned in Task 2)*
2. **Warm launch across midnight / month boundary**: Tapping the reflection widget when Seshat is alive in memory from yesterday/last month must wait for `JournalIntent.RefreshClock` to emit a post-refresh `JournalUiState` before routing. *(Pinned in Task 3)*
3. **Signed-out / auth-transition tap**: Tapping a stale reflection widget while signed out (or signing out before resolution) must discard the pending `REFLECTION` request so signing in later lands on Journal. *(Pinned in Task 2)*
4. **Configuration change / recomposition after widget navigation**: Rotating or toggling theme after widget launch must not re-navigate because `lastHandledLaunchRequestId` is persisted with `rememberSaveable`. *(Pinned in Task 3)*
5. **Stale local-cache / concurrent two-device completion race**: Opening Monthly Reflection when another device already finished rollover (before local Firestore cache synced) must react to `observeJournalMeta()`, clear saved drafts, mark rollover ineligible, pop back to Journal once, and show the calm already-complete snackbar. *(Pinned in Task 4)*

---

### Task 1: Domain Launch-Target Contract & Widget Per-State Launch Intents

**Files:**
- Create: `app/src/main/java/net/neoturbine/seshat/domain/model/AppLaunchTarget.kt`
- Modify: `app/src/main/java/net/neoturbine/seshat/widget/ReflectionWidgetState.kt`
- Modify: `app/src/main/java/net/neoturbine/seshat/widget/ReflectionWidgetRenderer.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/test/java/net/neoturbine/seshat/widget/ReflectionWidgetLifecycleRobolectricTest.kt`
- Test: `app/src/test/java/net/neoturbine/seshat/widget/ReflectionWidgetPresentationRobolectricTest.kt`

**Interfaces:**
- Produces (`domain.model`):
  - `enum class AppLaunchTarget(val wireValue: String) { JOURNAL("journal"), REFLECTION("reflection"); companion object { const val EXTRA_KEY = "net.neoturbine.seshat.extra.LAUNCH_TARGET"; fun fromWireValue(value: String?): AppLaunchTarget } }`
  - `data class AppLaunchRequest(val id: Long, val target: AppLaunchTarget)`
- Produces (`widget`):
  - `fun ReflectionWidgetState.toLaunchTarget(): AppLaunchTarget`
  - `ReflectionWidgetRenderer.createLaunchPendingIntent(context: Context, launchActivityClass: Class<out Activity>, target: AppLaunchTarget = AppLaunchTarget.JOURNAL): PendingIntent`

- [ ] **Step 1: Write failing widget launch-intent tests in `ReflectionWidgetLifecycleRobolectricTest.kt`**

Add a test verifying:
- `ReflectionWidgetState.MONTHLY_PENDING.toLaunchTarget() == AppLaunchTarget.REFLECTION`
- `ReflectionWidgetState.DAILY_PENDING.toLaunchTarget() == AppLaunchTarget.REFLECTION`
- `CLEAR`, `SIGNED_OUT`, and `UNAVAILABLE` all map to `AppLaunchTarget.JOURNAL`
- `ReflectionWidgetRenderer.createLaunchPendingIntent(context, MainActivity::class.java, AppLaunchTarget.REFLECTION)` produces an immutable Activity `PendingIntent` targeting `MainActivity` with `AppLaunchTarget.EXTRA_KEY == AppLaunchTarget.REFLECTION.wireValue`, `Intent.FLAG_ACTIVITY_SINGLE_TOP` set, and a distinct request code from `AppLaunchTarget.JOURNAL`
- `AndroidReflectionWidgetSurface.render(ReflectionWidgetState.DAILY_PENDING)` and `render(ReflectionWidgetState.CLEAR)` attach the matching launch target extra, and accessibility content descriptions match updated `widget_status_daily_cd` / `widget_status_monthly_cd`.

- [ ] **Step 2: Run widget tests to verify they fail**

Run: `./gradlew :app:testDebugUnitTest --tests "net.neoturbine.seshat.widget.ReflectionWidgetLifecycleRobolectricTest"`
Expected: FAIL (unresolved `AppLaunchTarget` / `toLaunchTarget`).

- [ ] **Step 3: Create `AppLaunchTarget.kt` and update `ReflectionWidgetState.kt`, `ReflectionWidgetRenderer.kt`, and `strings.xml`**

- Create `AppLaunchTarget.kt` in `net.neoturbine.seshat.domain.model` with pure Kotlin `AppLaunchTarget` and `AppLaunchRequest`.
- Add `fun ReflectionWidgetState.toLaunchTarget(): AppLaunchTarget` in `ReflectionWidgetState.kt` mapping `MONTHLY_PENDING` and `DAILY_PENDING` to `REFLECTION`, and `CLEAR`/`SIGNED_OUT`/`UNAVAILABLE` to `JOURNAL`.
- Update `ReflectionWidgetRenderer.createLaunchPendingIntent(context, launchActivityClass, target = AppLaunchTarget.JOURNAL)`:
  - Include `Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP`.
  - Set `putExtra(AppLaunchTarget.EXTRA_KEY, target.wireValue)`.
  - Use `LAUNCH_JOURNAL_REQUEST_CODE = 1001` for `JOURNAL` and `LAUNCH_REFLECTION_REQUEST_CODE = 1002` for `REFLECTION` (keeping `ACTION_MAIN` / `CATEGORY_LAUNCHER` for `JOURNAL` and custom action `"net.neoturbine.seshat.action.OPEN_REFLECTION"` for `REFLECTION` so `Intent.filterEquals` never collides).
- Update `AndroidReflectionWidgetSurface.renderForIds` to pass `target = state.toLaunchTarget()`.
- Update `strings.xml`:
  - `widget_status_monthly_cd`: `Seshat. Monthly reflection ready to review. Open Monthly Reflection.`
  - `widget_status_daily_cd`: `Seshat. Daily reflection ready. Open Daily Reflection.`

- [ ] **Step 4: Run widget and Konsist tests to verify they pass**

Run: `./gradlew :app:testDebugUnitTest --tests "net.neoturbine.seshat.widget.*" --tests "net.neoturbine.seshat.architecture.ArchitectureKonsistTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/net/neoturbine/seshat/domain/model/AppLaunchTarget.kt \
  app/src/main/java/net/neoturbine/seshat/widget/ReflectionWidgetState.kt \
  app/src/main/java/net/neoturbine/seshat/widget/ReflectionWidgetRenderer.kt \
  app/src/main/res/values/strings.xml \
  app/src/test/java/net/neoturbine/seshat/widget/ReflectionWidgetLifecycleRobolectricTest.kt
git commit -m "feat(widget): attach reflection launch target to pending widget intents"
```

---

### Task 2: Activity Launch-Intent Parsing & One-Shot Delivery

**Files:**
- Create: `app/src/main/java/net/neoturbine/seshat/app/AppLaunchIntentContract.kt`
- Modify: `app/src/main/java/net/neoturbine/seshat/MainActivity.kt`
- Test: `app/src/test/java/net/neoturbine/seshat/app/AppLaunchIntentContractTest.kt`
- Test: `app/src/test/java/net/neoturbine/seshat/MainActivityRobolectricTest.kt`

**Interfaces:**
- Consumes: `AppLaunchTarget`, `AppLaunchRequest` (Task 1)
- Produces (`app`):
  - `internal object AppLaunchIntentContract { fun extractLaunchTarget(intent: Intent?): AppLaunchTarget }`
- Produces (`MainActivity`):
  - `SeshatAuthenticatedRoot(activity: Activity, container: SeshatContainer, launchRequest: AppLaunchRequest? = null, onLaunchRequestHandled: (Long) -> Unit = {})`

- [ ] **Step 1: Write failing unit tests in `AppLaunchIntentContractTest.kt` and `MainActivityRobolectricTest.kt`**

In `AppLaunchIntentContractTest.kt` (Robolectric or Android Intent test):
- Null intent or missing extra → `AppLaunchTarget.JOURNAL`
- Unknown extra value → `AppLaunchTarget.JOURNAL`
- `AppLaunchTarget.EXTRA_KEY = "reflection"` → `AppLaunchTarget.REFLECTION`
- `AppLaunchTarget.EXTRA_KEY = "reflection"` WITH `Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY` → `AppLaunchTarget.JOURNAL` *(Review Focus #1)*

In `MainActivityRobolectricTest.kt`:
- Add test: when `SeshatAuthenticatedRoot` receives `AppLaunchRequest(id = 1L, target = AppLaunchTarget.REFLECTION)` while signed out (`account == null`), `onLaunchRequestHandled(1L)` is invoked (request discarded) so subsequent interactive sign-in lands on `feed_screen` rather than reflection *(Review Focus #3)*.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :app:testDebugUnitTest --tests "net.neoturbine.seshat.app.AppLaunchIntentContractTest" --tests "net.neoturbine.seshat.MainActivityRobolectricTest"`
Expected: FAIL.

- [ ] **Step 3: Implement `AppLaunchIntentContract.kt` and update `MainActivity.kt`**

- In `AppLaunchIntentContract.extractLaunchTarget(intent: Intent?): AppLaunchTarget`: return `JOURNAL` when `intent == null` or `(intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0`; otherwise return `AppLaunchTarget.fromWireValue(intent.getStringExtra(AppLaunchTarget.EXTRA_KEY))`.
- In `MainActivity`:
  - Hold `private var nextLaunchRequestId: Long = 0L` and `private var pendingLaunchRequest by mutableStateOf<AppLaunchRequest?>(null)`.
  - In `onCreate(savedInstanceState)`: only when `savedInstanceState == null`, call `acceptLaunchIntent(intent)`.
  - Override `onNewIntent(intent: Intent)`: call `super.onNewIntent(intent)`, `setIntent(intent)`, and `acceptLaunchIntent(intent)`.
  - `acceptLaunchIntent(intent: Intent?)`: if `AppLaunchIntentContract.extractLaunchTarget(intent) == AppLaunchTarget.REFLECTION`, set `pendingLaunchRequest = AppLaunchRequest(id = ++nextLaunchRequestId, target = AppLaunchTarget.REFLECTION)`. (For `JOURNAL`, clear `pendingLaunchRequest = null` so a normal launcher/clear-widget tap cancels any stale reflection launch.)
  - Pass `launchRequest = pendingLaunchRequest` and `onLaunchRequestHandled = { handledId -> if (pendingLaunchRequest?.id == handledId) pendingLaunchRequest = null }` to `SeshatAuthenticatedRoot`.
- In `SeshatAuthenticatedRoot`:
  - Add `LaunchedEffect(account, hasAttemptedAutoSignIn, isCleaningSignedOutSession, launchRequest)`: when `launchRequest != null && account == null && hasAttemptedAutoSignIn && !isCleaningSignedOutSession`, invoke `onLaunchRequestHandled(launchRequest.id)`.
  - Also pass `launchRequest` / `onLaunchRequestHandled` through `SeshatSignedInRoot` (ready to wire into `SeshatApp` in Task 3; temporarily accept them in `SeshatSignedInRoot` or wire stub parameters on `SeshatApp`).

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :app:testDebugUnitTest --tests "net.neoturbine.seshat.app.AppLaunchIntentContractTest" --tests "net.neoturbine.seshat.MainActivityRobolectricTest" --tests "net.neoturbine.seshat.architecture.ArchitectureKonsistTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/net/neoturbine/seshat/app/AppLaunchIntentContract.kt \
  app/src/main/java/net/neoturbine/seshat/MainActivity.kt \
  app/src/test/java/net/neoturbine/seshat/app/AppLaunchIntentContractTest.kt \
  app/src/test/java/net/neoturbine/seshat/MainActivityRobolectricTest.kt
git commit -m "feat(app): parse and deliver one-shot widget launch requests in MainActivity"
```

---

### Task 3: Live-State Reflection Launch Resolution in `JournalViewModel` & `SeshatApp`

**Files:**
- Modify: `app/src/main/java/net/neoturbine/seshat/presentation/journal/JournalContract.kt`
- Modify: `app/src/main/java/net/neoturbine/seshat/presentation/journal/JournalViewModel.kt`
- Modify: `app/src/main/java/net/neoturbine/seshat/presentation/SeshatNavigationActions.kt`
- Modify: `app/src/main/java/net/neoturbine/seshat/presentation/SeshatApp.kt`
- Modify: `app/src/main/java/net/neoturbine/seshat/MainActivity.kt` (pass `launchRequest` / `onLaunchRequestHandled` into `SeshatApp`)
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/test/java/net/neoturbine/seshat/presentation/SeshatWidgetLaunchRoutingRobolectricTest.kt`
- Test: `app/src/test/java/net/neoturbine/seshat/presentation/journal/JournalViewModelTest.kt`

**Interfaces:**
- Consumes: `AppLaunchTarget`, `AppLaunchRequest` (Task 1); `SeshatSignedInRoot` wiring (Task 2)
- Produces (`presentation.journal`):
  - `JournalUiState.clockRefreshGeneration: Long = 0L`
  - `JournalIntent.NotifyAlreadyCaughtUp`
  - `JournalIntent.NotifyRolloverAlreadyCompleted`
  - `JournalEffect.ShowAlreadyCaughtUpSnackbar`
  - `JournalEffect.ShowRolloverAlreadyCompletedSnackbar`
- Produces (`presentation`):
  - `SeshatApp(..., launchRequest: AppLaunchRequest? = null, onLaunchRequestHandled: (Long) -> Unit = {})`
  - `SeshatNavigationActions.navigateToRolloverFromLaunch: () -> Unit`

- [ ] **Step 1: Write failing tests in `SeshatWidgetLaunchRoutingRobolectricTest.kt` and `JournalViewModelTest.kt`**

In `JournalViewModelTest.kt`:
- Verify `JournalIntent.RefreshClock` increments `uiState.value.clockRefreshGeneration`.
- Verify `NotifyAlreadyCaughtUp` emits `JournalEffect.ShowAlreadyCaughtUpSnackbar` and `NotifyRolloverAlreadyCompleted` emits `JournalEffect.ShowRolloverAlreadyCompletedSnackbar`.

In `SeshatWidgetLaunchRoutingRobolectricTest.kt`:
- `DAILY_PENDING` launch request → navigates to `reflection_screen` (Daily Reflection tab) and invokes `onLaunchRequestHandled`.
- `MONTHLY_PENDING` launch request → navigates to `monthly_reflection_screen` with Journal underneath so tapping `rollover_back_button` returns to `feed_screen`.
- Warm launch from `Settings` when `MONTHLY_PENDING` → pops `Settings`, opens `monthly_reflection_screen`, and Back returns directly to `feed_screen` (never Settings).
- Stale reflection launch when live status is `CLEAR` (including warm launch from `Settings`) → lands on `feed_screen` and displays snackbar `"Already caught up"`.
- Warm launch across month boundary *(Review Focus #2)*: app starts on Oct 31 (`CLEAR` or `DAILY_PENDING`), clock advances to Nov 1, new `REFLECTION` launch request arrives → refreshes clock before routing and opens `monthly_reflection_screen`.
- Same `launchRequest.id` after recomposition / returning to Journal *(Review Focus #4)* → never re-navigates (`lastHandledLaunchRequestId` prevents replay).
- Load error (`hasLoadError = true`) → consumes launch request safely and remains on `feed_load_error_state`.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :app:testDebugUnitTest --tests "net.neoturbine.seshat.presentation.SeshatWidgetLaunchRoutingRobolectricTest" --tests "net.neoturbine.seshat.presentation.journal.JournalViewModelTest"`
Expected: FAIL.

- [ ] **Step 3: Implement clock-refresh generation, snackbar effects, and launch routing**

- Add `strings.xml` entries:
  - `snackbar_reflection_already_caught_up`: `Already caught up`
  - `snackbar_rollover_already_completed`: `Monthly reflection already complete`
- In `JournalContract.kt`: add `clockRefreshGeneration: Long = 0L` to `JournalUiState`; add `NotifyAlreadyCaughtUp` & `NotifyRolloverAlreadyCompleted` to `JournalIntent`; add `ShowAlreadyCaughtUpSnackbar` & `ShowRolloverAlreadyCompletedSnackbar` to `JournalEffect`.
- In `JournalViewModel.kt`: pass `clockRefreshGeneration = refreshTick` in the `combine` output and `clockRefreshGeneration = clockRefreshTick.value` in `initialUiState`; emit the two new effects in `onIntent`.
- In `SeshatNavigationActions.kt`:
  - Add `navigateToRolloverFromLaunch`: `navController.navigate(SeshatRoute.MonthlyReflection) { popUpTo<SeshatRoute.Feed> { inclusive = false }; launchSingleTop = true }`.
  - Handle `ShowAlreadyCaughtUpSnackbar` and `ShowRolloverAlreadyCompletedSnackbar` in `JournalEffectsHost` with `SnackbarDuration.Short`.
- In `SeshatApp.kt`:
  - Add `launchRequest: AppLaunchRequest? = null` and `onLaunchRequestHandled: (Long) -> Unit = {}`.
  - Add `HandleLaunchRequestEffect(...)`:
    - Remember `lastHandledRequestId` in `rememberSaveable { mutableLongStateOf(0L) }` and `pendingRefreshTargetGeneration` keyed to `launchRequest?.id`.
    - When `launchRequest != null && launchRequest.target == AppLaunchTarget.REFLECTION && launchRequest.id != lastHandledRequestId`:
      - On first observation of this `launchRequest.id`, capture `requiredGeneration = journalUiState.clockRefreshGeneration + 1L` and call `onJournalIntent(JournalIntent.RefreshClock)`.
      - Wait until `!journalUiState.isLoading && (journalUiState.hasLoadError || journalUiState.clockRefreshGeneration >= requiredGeneration)`.
      - Set `lastHandledRequestId = launchRequest.id` and call `onLaunchRequestHandled(launchRequest.id)`.
      - If `!journalUiState.hasLoadError`, route:
        - `ReflectionStatus.MONTHLY_PENDING` → `navigationActions.navigateToRolloverFromLaunch()`
        - `ReflectionStatus.DAILY_PENDING` → `navigationActions.navigateToDailyReflectionTab()`
        - `ReflectionStatus.CLEAR` → `navigationActions.navigateToFeedTab()` then `onJournalIntent(JournalIntent.NotifyAlreadyCaughtUp)`
- In `MainActivity.kt`: pass `launchRequest` and `onLaunchRequestHandled` from `SeshatSignedInRoot` into `SeshatApp`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :app:testDebugUnitTest --tests "net.neoturbine.seshat.presentation.SeshatWidgetLaunchRoutingRobolectricTest" --tests "net.neoturbine.seshat.presentation.journal.JournalViewModelTest" --tests "net.neoturbine.seshat.MainActivityRobolectricTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/net/neoturbine/seshat/presentation/journal/JournalContract.kt \
  app/src/main/java/net/neoturbine/seshat/presentation/journal/JournalViewModel.kt \
  app/src/main/java/net/neoturbine/seshat/presentation/SeshatNavigationActions.kt \
  app/src/main/java/net/neoturbine/seshat/presentation/SeshatApp.kt \
  app/src/main/java/net/neoturbine/seshat/MainActivity.kt \
  app/src/main/res/values/strings.xml \
  app/src/test/java/net/neoturbine/seshat/presentation/SeshatWidgetLaunchRoutingRobolectricTest.kt \
  app/src/test/java/net/neoturbine/seshat/presentation/journal/JournalViewModelTest.kt
git commit -m "feat(navigation): route reflection widget launches by live reflection status"
```

---

### Task 4: Reactive External-Completion Guard in Monthly Reflection

**Files:**
- Modify: `app/src/main/java/net/neoturbine/seshat/presentation/rollover/MonthlyReflectionContract.kt`
- Modify: `app/src/main/java/net/neoturbine/seshat/presentation/rollover/MonthlyReflectionViewModel.kt`
- Modify: `app/src/main/java/net/neoturbine/seshat/presentation/SeshatNavigationActions.kt`
- Test: `app/src/test/java/net/neoturbine/seshat/presentation/rollover/MonthlyReflectionViewModelTest.kt`
- Test: `app/src/test/java/net/neoturbine/seshat/presentation/SeshatWidgetLaunchRoutingRobolectricTest.kt`

**Interfaces:**
- Consumes: `JournalIntent.NotifyRolloverAlreadyCompleted`, `JournalEffect.ShowRolloverAlreadyCompletedSnackbar` (Task 3)
- Produces (`presentation.rollover`):
  - `MonthlyReflectionEffect.AlreadyCompletedExternally`

- [ ] **Step 1: Write failing tests for live external completion**

In `MonthlyReflectionViewModelTest.kt` *(Review Focus #5)*:
- Test 1: Open `MonthlyReflectionViewModel` in `MONTHLY_ADVANCE` (`nov` → `dec`), select a draft choice, then simulate another device completing rollover via `repo.setActiveMonth(dec)` (without tapping Commit) → verify `draftRepo.currentDraft.isEmpty`, `!uiState.isRolloverEligible`, `uiState.items.isEmpty()`, and `effects` emits `MonthlyReflectionEffect.AlreadyCompletedExternally` exactly once.
- Test 2: Open `MonthlyReflectionViewModel` in `LATE_SYNCED_RECOVERY` with one prior open task, then simulate another device marking that task done via `repo.updateTask(...)` → verify draft cleared, `!uiState.isRolloverEligible`, and `AlreadyCompletedExternally` emitted once.
- Test 3: Opening `MonthlyReflectionViewModel` when ALREADY up to date from initial load does NOT emit `AlreadyCompletedExternally` (preserves defensive `"Up to date"` fallback state).

In `SeshatWidgetLaunchRoutingRobolectricTest.kt`:
- End-to-end stale-cache race test: launch via `REFLECTION` request while local repo still shows `nov` (so Monthly Reflection opens), then advance `repo.setActiveMonth(dec)` → verify `monthly_reflection_screen` pops automatically back to `feed_screen` and displays `"Monthly reflection already complete"`.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :app:testDebugUnitTest --tests "net.neoturbine.seshat.presentation.rollover.MonthlyReflectionViewModelTest" --tests "net.neoturbine.seshat.presentation.SeshatWidgetLaunchRoutingRobolectricTest"`
Expected: FAIL.

- [ ] **Step 3: Implement reactive observation in `MonthlyReflectionViewModel` and effect handling in `SeshatNavigationActions`**

- In `MonthlyReflectionContract.kt`: add `data object AlreadyCompletedExternally : MonthlyReflectionEffect`.
- In `MonthlyReflectionViewModel.kt`:
  - Add `@Volatile private var hasEmittedExternalCompletion: Boolean = false`.
  - Start `observeExternalCompletion()` in `init`:
    - Collect `taskRepository.observeJournalMeta().catch { /* handled by loadRolloverQueue */ }`: when `hasLoadedQueue`, `!uiState.isCommitting`, `uiState.error != RolloverError.LOAD_FAILED`, `uiState.mode == RolloverMode.MONTHLY_ADVANCE`, and `!uiState.targetYearMonth.isAfter(meta.activeYearMonth)`, call `completeExternally(activeYearMonth = meta.activeYearMonth)`.
    - For `RolloverMode.LATE_SYNCED_RECOVERY`, also watch `taskRepository.observeOpenTasksBeforeMonth(targetMonth)` (started once queue loads in recovery mode with non-empty items, cancelled on reload/completion): when emitted list becomes empty while `!uiState.isCommitting`, call `completeExternally(activeYearMonth = uiState.closingYearMonth)`.
  - `completeExternally(activeYearMonth: YearMonth)`: clear draft (`clearDraftSafely(markCompleted = true)`), update `_uiState` to `closingYearMonth = activeYearMonth, mode = RolloverMode.LATE_SYNCED_RECOVERY, items = emptyList(), isCommitting = false, error = null, syncNotice = null`, and if `!hasEmittedExternalCompletion` set it true and send `MonthlyReflectionEffect.AlreadyCompletedExternally`.
  - Reuse `completeExternally(result.activeYearMonth)` in `handleExecutionResult` for `RolloverExecutionResult.AlreadyUpToDate`.
- In `SeshatNavigationActions.kt` (`MonthlyReflectionDestination`): handle `MonthlyReflectionEffect.AlreadyCompletedExternally` by calling `navController.popBackStack<SeshatRoute.MonthlyReflection>(inclusive = true)` then `onJournalIntent(JournalIntent.NotifyRolloverAlreadyCompleted)`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :app:testDebugUnitTest --tests "net.neoturbine.seshat.presentation.rollover.MonthlyReflectionViewModelTest" --tests "net.neoturbine.seshat.presentation.SeshatWidgetLaunchRoutingRobolectricTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/net/neoturbine/seshat/presentation/rollover/MonthlyReflectionContract.kt \
  app/src/main/java/net/neoturbine/seshat/presentation/rollover/MonthlyReflectionViewModel.kt \
  app/src/main/java/net/neoturbine/seshat/presentation/SeshatNavigationActions.kt \
  app/src/test/java/net/neoturbine/seshat/presentation/rollover/MonthlyReflectionViewModelTest.kt \
  app/src/test/java/net/neoturbine/seshat/presentation/SeshatWidgetLaunchRoutingRobolectricTest.kt
git commit -m "fix(rollover): reactively exit monthly reflection when completed externally"
```

---

### Task 5: Rename User-Facing "Feed" Copy to "Journal", Update Docs & Screenshots, Full Verification

**Files:**
- Modify: `app/src/main/res/values/strings.xml`
- Modify: `README.md`
- Modify: `AGENTS.md`
- Modify: `app/src/test/java/net/neoturbine/seshat/presentation/SeshatAccessibilityRobolectricTest.kt`
- Modify: `app/src/test/java/net/neoturbine/seshat/presentation/screenshots/SeshatScreenshotFlowRobolectricTest.kt`

**Interfaces:**
- Consumes: none (independent user-facing copy update; keeps `nav_feed` and `nav_tab_feed` identifiers unchanged)

- [ ] **Step 1: Update `SeshatAccessibilityRobolectricTest.kt` assertion to expect `"Journal"`**

Change line 359 from `assertEquals(listOf("Feed"), ...)` to `assertEquals(listOf("Journal"), ...)`.

- [ ] **Step 2: Run accessibility test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "net.neoturbine.seshat.presentation.SeshatAccessibilityRobolectricTest"`
Expected: FAIL (`expected:<[Journal]> but was:<[Feed]>`).

- [ ] **Step 3: Update `strings.xml`, `README.md`, `AGENTS.md`, and `SeshatScreenshotFlowRobolectricTest.kt`**

- `strings.xml`:
  - `nav_feed`: `Journal`
  - `daily_reflection_footer_body`: `Mark today\'s reflection as read and return to your journal.`
- `README.md`: update user-facing `"Feed"` references in Core Features to `"Journal"`.
- `AGENTS.md`: update user-facing descriptions of the main tab (`Journal`), keeping internal class/package notes accurate.
- `SeshatScreenshotFlowRobolectricTest.kt`: update screenshot titles and descriptions from `"Feed — ..."` / `"Returning to Feed..."` to `"Journal — ..."` / `"Returning to Journal..."`.

- [ ] **Step 4: Format and run full verification suite + screenshots**

Run:
```bash
./gradlew spotlessApply && ./gradlew :app:check && ./gradlew :app:testDebugUnitTest -PincludeScreenshots
```
Expected: All checks pass (Spotless, Detekt + Compose Rules, strict Android Lint, Konsist, unit tests, Robolectric UI & screenshot tests).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/res/values/strings.xml \
  README.md \
  AGENTS.md \
  app/src/test/java/net/neoturbine/seshat/presentation/SeshatAccessibilityRobolectricTest.kt \
  app/src/test/java/net/neoturbine/seshat/presentation/screenshots/SeshatScreenshotFlowRobolectricTest.kt
git commit -m "feat(ui): rename Feed tab and user-facing copy to Journal"
```
