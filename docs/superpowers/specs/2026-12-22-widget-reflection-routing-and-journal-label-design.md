# Widget Reflection Routing & "Journal" Label Design

**Date:** 2026-12-22  
**Size:** Small change

## Intent & Why

1. **Widget reflection routing:** When the home-screen Reflection Status widget shows a pending reflection (`DAILY_PENDING` — *"Time to reflect"* — or `MONTHLY_PENDING` — *"Ready to review"*), tapping it should take the user directly into Daily Reflection or Monthly Reflection rather than the main task view, while gracefully handling stale widget or local-cache states (e.g., monthly reflection already completed on another device before the widget refreshed).
2. **"Journal" tab label:** Rename user-facing **"Feed"** copy to **"Journal"** so the main tab evokes a calm paper notebook rather than a social or RSS stream.

## Goals, Non-Goals & Anti-Goals

- **Goals:**
  - Route reflection widget taps (`DAILY_PENDING`, `MONTHLY_PENDING`) using live journal reflection status into Monthly Reflection, Daily Reflection, or Journal (with a brief snackbar when already caught up).
  - Support both cold launches (`onCreate`) and warm launches (`onNewIntent`), midnight/month-boundary clock refreshes on warm launch, one-shot consumption across configuration changes, and clean cancellation when signed out.
  - Detect externally completed monthly rollovers in real time while `MonthlyReflectionScreen` is open (covering the stale local-cache race after waking an asleep device), clearing stale drafts and returning cleanly to Journal with a calm snackbar.
  - Update user-facing `"Feed"` strings, docs, tests, and screenshots to `"Journal"`.
- **Non-Goals:**
  - Renaming internal Kotlin classes, routes, test tags, or string resource keys (`FeedScreen`, `MonthFeed`, `SeshatRoute.Feed`, `nav_feed`, `nav_tab_feed`).
  - Redesigning the widget layout or adding network-blocking fetches before navigating on widget tap.
- **Anti-Goals:**
  - Dropping a user onto the dead-end *"Up to date"* Monthly Reflection screen after tapping a stale widget.
  - Re-triggering widget navigation on rotation, theme changes, or a later sign-in.
  - Violating Konsist layer boundaries (`domain` pure Kotlin, `widget` decoupled from `presentation`, `MainActivity` decoupled from `widget` and `data`).

## Constraints

- Strictly preserve `ArchitectureKonsistTest` boundaries:
  - `domain.model` contains pure Kotlin immutable types only (`AppLaunchTarget` enum with `JOURNAL`, `REFLECTION`).
  - `widget` depends only on `domain`; `MainActivity` does not import `widget.*` or `data.*`.
  - Intent creation/parsing is bridged through the `app` layer (or a pure string key without cross-layer imports).
- Keep all copy guilt-free (no counts, streaks, or overdue language) and maintain existing accessibility/Material 3 standards.
- Verify with `./gradlew :app:check` and update Robolectric/screenshot tests (`SeshatScreenshotFlowRobolectricTest`).

## Approaches Considered

- **Approach A — Live-state routing on launch + reactive catch-up (Chosen):**
  - Both `DAILY_PENDING` and `MONTHLY_PENDING` widget states launch `MainActivity` with a `REFLECTION` launch target. `SeshatApp` waits for `JournalUiState` to load (and refresh its clock on warm launch), then routes by live `reflectionStatus` (`MONTHLY_PENDING` → Monthly Reflection, `DAILY_PENDING` → Daily Reflection, `CLEAR` → Journal with a calm *"Already caught up"* snackbar).
  - `MonthlyReflectionViewModel` also observes `observeJournalMeta()` continuously so if a stale local cache syncs an already-completed rollover moments after opening Monthly Reflection, it clears drafts and pops back to Journal with *"Monthly reflection already complete"*.
  - *Trade-off:* Instant and offline-friendly; in the narrow asleep-device stale-cache race, Monthly Reflection may briefly appear before Firestore syncs and returns to Journal.
- **Approach B — Server-fresh snapshot fetch before routing (Rejected):**
  - Hold on a loading state and call `fetchServerReflectionSnapshot()` (`Source.SERVER`) on every online reflection widget tap before navigating.
  - *Trade-off:* Adds network latency on every widget tap, still requires an offline fallback, and does not protect an already-open Monthly Reflection screen from concurrent completion on another device.

## Decided Design

1. **Widget Launch Intents & Accessibility (`widget`, `app`, `strings.xml`):**
   - `MONTHLY_PENDING` and `DAILY_PENDING` attach a `PendingIntent` carrying `AppLaunchTarget.REFLECTION` with `FLAG_ACTIVITY_NEW_TASK or FLAG_ACTIVITY_CLEAR_TOP or FLAG_ACTIVITY_SINGLE_TOP` and a distinct request code from the default `JOURNAL` launch `PendingIntent`.
   - `CLEAR`, `SIGNED_OUT`, and `UNAVAILABLE` keep launching with `AppLaunchTarget.JOURNAL`.
   - Update `widget_status_daily_cd` and `widget_status_monthly_cd` to reflect opening Daily Reflection / Monthly Reflection.
2. **Activity Launch Delivery (`MainActivity`):**
   - Extract an incoming `LaunchRequest(id, target)` from `intent` in `onCreate` (only on fresh launch when `savedInstanceState == null` and not `FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY`) and in `onNewIntent(intent)` (updating `setIntent(intent)` and assigning a new monotonic `id`).
   - Clear any pending `REFLECTION` request when unauthenticated (`account == null`) so signing in later never triggers stale widget navigation.
3. **Live-State Resolution (`SeshatApp` & `SeshatNavigationActions`):**
   - Track the last consumed `requestId` in `rememberSaveable` so configuration changes never replay navigation.
   - When a new `REFLECTION` request arrives, dispatch `JournalIntent.RefreshClock` and wait until `JournalUiState` has finished loading and reflects the post-refresh clock tick.
   - Consume the request and route:
     - `hasLoadError` → stay on Journal (load error UI).
     - `ReflectionStatus.MONTHLY_PENDING` → clear any open drill-down above root and navigate to `SeshatRoute.MonthlyReflection` (preserving Journal underneath for Back).
     - `ReflectionStatus.DAILY_PENDING` → navigate to `SeshatRoute.DailyReflection` tab (clearing any open drill-down).
     - `ReflectionStatus.CLEAR` → navigate/return to Journal (`SeshatRoute.Feed`) and show a short snackbar (*"Already caught up"*).
4. **Reactive External-Completion Guard (`MonthlyReflectionViewModel` & `SeshatNavigationActions`):**
   - Observe `taskRepository.observeJournalMeta()` continuously in `MonthlyReflectionViewModel`.
   - When in `RolloverMode.MONTHLY_ADVANCE` (loaded and not committing) and `meta.activeYearMonth >= uiState.targetYearMonth`, clear saved drafts, mark rollover ineligible (`items = emptyList()`), and emit `MonthlyReflectionEffect.AlreadyCompletedExternally`.
   - Handle `AlreadyCompletedExternally` in `MonthlyReflectionDestination` by popping `SeshatRoute.MonthlyReflection` back to Journal and showing a short snackbar (*"Monthly reflection already complete"*). Retain `MonthlyReflectionScreen`'s existing *"Up to date"* empty state as a defensive fallback.
5. **Rename "Feed" → "Journal":**
   - Update `nav_feed` → `"Journal"` and `daily_reflection_footer_body` → `"Mark today's reflection as read and return to your journal."` in `strings.xml`.
   - Update user-facing references in `README.md`, `AGENTS.md`, tests, and screenshot titles.

## Left to the Builder

- Exact intent-contract helper placement/naming within the `app` layer and clock-refresh synchronization mechanism between `SeshatApp` and `JournalViewModel`.
- Exact snackbar string resource names and unit/Robolectric test decomposition.
