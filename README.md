# Seshat

**Seshat** is a calm, offline-capable Android rolling monthly journal with real-time cross-device sync, built with Kotlin, Jetpack Compose, Material 3, Firebase Firestore, Google Sign-In (Android Credential Manager), and Jetpack DataStore. It preserves the tactile rhythm and healthy gravity of a paper notebook—always capturing into Today, flipping between newest-first daytime capture and oldest-to-newest reflection, keeping resolved tasks softly visible without visual noise, and treating missed days with zero guilt.

> **How Seshat relates to Bullet Journal®:** Seshat is an independent personal project inspired by ideas from **Bullet Journal®**—such as rapid daily capture, mindful reflection, and intentional monthly migration—adapted into a simpler digital tool for people who have found it challenging to keep up with a full analog practice. It is **not** the Bullet Journal® method and is not affiliated with or endorsed by Bullet Journal®. If writing with pen or pencil, or adding personal and artistic touches to your pages, helps you stay intentional, please visit the official [Bullet Journal® website](https://bulletjournal.com) and read *The Bullet Journal Method* book to experience the real thing.

---

## Core Features

- **Always-Today Quick Capture**: Capture thoughts and tasks straight into Today on a newest-first **Journal**, with optional target dates (`by MMM d`) that stay neutral until within 7 days of due.
- **Guilt-Free Daily Reflection**: A non-blocking reflection prompt appears once per day on Journal (and on the home-screen widget) when there are entries to review—opening a focused oldest-to-newest **Daily Reflection** screen with identical copy whether one day or many have passed (zero streaks or overdue counters) and an Undo snackbar if marked read by mistake.
- **Mindful Monthly Reflection & Rollover**: When a new calendar month begins, triage open tasks from prior months—either migrating them forward into the new month's **Monthly Spread** (via append-only rollover snapshots that preserve history) or letting them go cleanly.
- **Past Months Archive**: Browse closed months read-only to see completed (`x`), crossed-out (`•`), and migrated (`>`) entries without cluttering your active month.
- **Offline-First Cross-Device Sync**: Sign in with Google via Android Credential Manager to sync across devices through Firebase Firestore's persistent offline cache. Edits work seamlessly offline with a quiet `Offline · changes saved locally` indicator and sync automatically on reconnect.
- **Warm Paper & Ink Design**: Tactile Material 3 Light and Dark themes with optional Dynamic Color, bundled editorial typography (`Newsreader`, `Plus Jakarta Sans`, `JetBrains Mono`), and per-device appearance preferences.
- **Adaptive Tablet & Foldable Support**: Responsive Material 3 `WindowSizeClass` layouts with two-pane List-Detail Past Months Archive, two-column Monthly Reflection triage on expanded screens, and compact-height Journal scrolling with sticky Quick Capture.
- **Reflection Status Home-Screen Widget**: Native API 35+ Material You home-screen widget showing whether a monthly or daily reflection is ready—with zero task counts or private text, foreground observer updates, best-effort WorkManager background refreshes, and immediate invalidation on sign-out or account switches.
- **Self-Service Data Export & Account Deletion**: Export all cloud journal tasks, past-month archives, sync metadata, and account identity as portable JSON anytime—either inside **Settings** (and right inside the **Delete account** dialog) via Android's document saver, or on the web at `/export` and `/delete-account` using memory-only sign-in sessions.

---

## Getting Started

### Prerequisites

- **JDK 21**
- **Android SDK 37** (`minSdk = 35`, `compileSdk = 37`, `targetSdk = 36`)
- A **Firebase project** with Authentication (Google Sign-In enabled) and a Cloud Firestore database (required for running the app against a live backend; not required for local unit/Robolectric tests)

### Local Setup

1. **Firebase Configuration** *(for running on a device or emulator)*:
   - To refresh `.github/firebase-deploy/package-lock.json`, use Node.js `22` to match the Firestore deploy workflow and run `npm install --package-lock-only --ignore-scripts --no-audit --no-fund --prefix .github/firebase-deploy`.
   - Place your Firebase Android config at `app/google-services.json` and ensure `firestore_database_id` in `app/src/main/res/values/firebase_config.xml` matches your Cloud Firestore database ID (`(default)` by default, or a custom named database aligned across `firebase_config.xml`, `firebase.json`, and `hosting/public/firebase-web.js`).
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

- **`domain`**: Pure Kotlin models, outbound ports (repositories, clock), and business use cases with zero Android or framework dependencies.
- **`data`**: Concrete adapters implementing domain ports—Firebase Firestore (explicitly initialized with `R.string.firestore_database_id` and guarded by user-scoped zero-trust `firestore.rules`), Firebase Auth, Android connectivity monitoring, and Jetpack DataStore for per-device appearance preferences.
- **`presentation` & `ui/theme`**: Jetpack Compose Material 3 screens and stateless components observing immutable `StateFlow` UI states, dispatching sealed MVI `Intent`s, and handling one-off `Effect`s, styled with Warm Paper & Ink M3 tokens.
- **`widget`**: Native `AppWidgetProvider` / `RemoteViews` reflection-status home-screen widget and WorkManager refresh coordinator depending strictly on `domain`.
- **`app`**: Composition root wiring concrete adapters, Android Credential Manager Google Sign-In, WorkManager worker factory, and session-scoped `ViewModel` factories.

For architectural guardrails, persistence/security rules, and contributor guidelines, see [`AGENTS.md`](./AGENTS.md).

---

## Continuous Integration

Continuous integration and delivery run on **GitHub Actions**:

| Workflow | Triggers | Purpose |
| :--- | :--- | :--- |
| [`ci.yml`](./.github/workflows/ci.yml) | Push/PR to `main`, manual | Zero-secret Android CI: Spotless, Detekt, Lint, unit/Konsist/Robolectric tests with JUnit Checks reporting, Kover coverage, SARIF code scanning, debug APK, failure HTML reports, and Light/Dark screenshot gallery (Pages on `main`); release AAB verification (`lintVitalRelease`, R8, resource shrinking) on PRs and manual dispatch. |
| [`firestore-rules.yml`](./.github/workflows/firestore-rules.yml) | Push/PR to `main`, manual | Runs `firestore.test.js` against the local Firestore Emulator with lockfile-pinned `firebase-tools` and publishes JUnit checks; deploys via `_firebase-deploy.yml` on relevant `main` changes or manual dispatch. |
| [`firebase-hosting.yml`](./.github/workflows/firebase-hosting.yml) | Push/PR to `main`, manual | Runs `node --check` on `hosting/public/*.js` and `hosting/journal-export-format.test.mjs` on Node.js `22` (no PR previews); deploys via `_firebase-deploy.yml` on relevant `main` changes or manual dispatch. |
| [`_firebase-deploy.yml`](./.github/workflows/_firebase-deploy.yml) | Reusable (`workflow_call`) | Shared Firebase deploy job for `firestore-rules.yml` and `firebase-hosting.yml`: authenticates via Workload Identity Federation and runs `firebase deploy --only <targets> --non-interactive` with lockfile-pinned `firebase-tools`. |
| [`deploy-play-internal.yml`](./.github/workflows/deploy-play-internal.yml) | After `Android CI` on `main`, manual | Path-filters app/build/Fastlane changes, builds and signs the release AAB in `play-internal`, and uploads it to Google Play's `internal` track via Fastlane + Workload Identity Federation (`play-internal-deploy` concurrency group). |
| [`play-metadata.yml`](./.github/workflows/play-metadata.yml) | Push to `main`, manual | Path-filters `fastlane/metadata/` and Fastlane config changes, then syncs `en-US` Play Store text and icon via Fastlane (`validate_only` dry-run and `changes_not_sent_for_review` inputs on manual dispatch; serialized with `play-internal-deploy`). |
| [`dependency-submission.yml`](./.github/workflows/dependency-submission.yml) | Push to `main` (Gradle files), manual | Submits the Gradle dependency graph via `gradle/actions/dependency-submission` for Dependency Graph insights and security alerts. |
| [`junie.yml`](./.github/workflows/junie.yml) | `@junie-agent` mentions (issues, PR comments/reviews) | Runs JetBrains Junie for `OWNER`, `MEMBER`, or `COLLABORATOR` authors with top-level `permissions: {}` and job-scoped write permissions. |
| [`dependabot.yml`](./.github/dependabot.yml) | Mon/Thu/Sat 17:00 America/Chicago | Opens cooldown-protected updates for GitHub Actions (grouped minor/patch), Gradle toolchains (`gradle/libs.versions.toml`, grouped), Bundler, and npm (`.github/firebase-deploy`). |

See [`AGENTS.md`](./AGENTS.md) for local verification and screenshot coverage rules, and `.github/workflows/` for exact CI configuration.

---

## Backlog

Single unified todo list (unprioritized; engineering work includes dedicated unit/Robolectric tests as part of its scope):

- **Narrow `androidTest` Integration Suite for Real Devices & Google Services**: Add a focused instrumented `androidTest` suite executed against real Android devices/emulators (separate from the fast, fully mocked JVM/Robolectric CI suite) to verify end-to-end Credential Manager Google Sign-In, live Firebase Auth + Firestore cross-device sync, offline persistence/reconnection, live security-rule enforcement, and real-device/emulator API 34+ Compose ATF (`enableAccessibilityChecks()`) pixel-contrast and accessibility-service audits.
- **Custom `:baselineprofile` Generator Module**: Add a dedicated Macrobenchmark `:baselineprofile` module (`androidx.baselineprofile`) run on a real Android device or Gradle Managed Device to generate and verify an app-specific `baseline-prof.txt` alongside `androidx.profileinstaller`.
- **Two-Way Plain-Text Sync**: Support two-way sync with human-readable plain-text files compatible with **Obsidian** (`.md`) or **Emacs Org-mode** (`.org`).
- **Home-Screen Widget (Jetpack Glance)**: Display open task count, quick-add trigger, and recent open items (and consider migrating the Reflection Status widget to Jetpack Glance when/if this richer widget is built).
- **Gentle Daily Review Nudge**: Optional morning notification to prompt top-down reflection on non-commute days.
- **Fixed, Lightweight Context Tags**: Add optional lightweight tags (e.g., `Home`, `Errand`, `Quick`, `Deep`) for filtering the Monthly Spread on weekends.
- **Wear OS Companion UIs**: Build smartwatch companion views, including an optional quick voice-capture tile or companion sync.
- **Inline Natural-Language Date Parsing**: Support lightweight inline date parsing during quick capture (e.g., `"by Friday"`).
- **Firebase App Check Enforcement (Play Integrity & Web reCAPTCHA Enterprise)**: Enable and directly enforce Firebase App Check on Cloud Firestore across both Android (`firebase-appcheck-playintegrity` for release/Play builds—including Play Internal Testing—paired with `firebase-appcheck-debug` in `debugImplementation` for local/emulator builds) and Web (`ReCaptchaEnterpriseProvider` in `hosting/public/firebase-web.js` for `/export` and `/delete-account`, with matching `firebase.json` CSP allowances), alongside GCP billing budget alerts/quotas.
- **Automated Google Play Release Changelogs (`fastlane/metadata/android/*/changelogs/`)**: Decide how user-facing release notes are authored or generated per release and wire changelog uploads into the Google Play release pipeline (separate from internal-only per-commit binary builds).
- **Google Play Store Screenshots & Feature Graphic (`fastlane/metadata/android/en-US/images/`)**: Add a version-controlled `1024×500` feature graphic (`featureGraphic.png`) and Play-compliant (≤ `2:1` aspect ratio) phone and tablet store screenshots, and enable `skip_upload_screenshots: false` in `sync_metadata` when preparing for Closed/Open Testing or Production.
- **Non-English Localization & RTL Layout Support**: Prepare the app for non-English translations and RTL layouts, including `LayoutDirection`-aware horizontal navigation transitions in `SeshatRoute`.
- **Cross-Month Journal Search**: Support fast local search across active and archived months to find past tasks without opening closed months one by one.
- **Paginating Individual Month Task Lists**: Evaluate bounded/paginated task queries for individual active or archived months if real-world single-month task volume ever justifies it.
- **Quick Capture During Daily Reflection**: Allow capturing new tasks directly into Today while reviewing entries in **Daily Reflection** without navigating back to Journal or losing scroll position.
- **Human-Readable Relative Target Dates**: Display near-term target dates with human-readable relative phrasing (e.g., `"by Tomorrow"`, `"by next Tue"`) to reduce mental calendar math when scanning entries.
- **Jump to Next Undecided in Monthly Reflection**: Design a calm, count-free UI affordance during Monthly Reflection to jump directly to the next undecided card without introducing task progress counters.
- **Quick Target-Date Chips in Task Editor**: Add one-tap relative date presets (e.g., *Tomorrow*, *This weekend*, *Next week*) in the task editor flow alongside the calendar date picker.
- **Quick Capture Home-Screen Widget**: Add a dedicated home-screen widget for quickly capturing a new entry straight into Today.
- **Android Share Target**: Support Android's share sheet (`ACTION_SEND`) so text or links shared from other apps can be captured directly into Today.
- **Daily Focus Anchor**: Explore a calm, guilt-free way to anchor or highlight a small set of important tasks for today (exact presentation and interaction model TBD).
- **Prominent Notice for Material Policy & Terms Changes**: Before public (non-testing) release, add a prominent notice mechanism (e.g., an in-app banner or website notice) and update `hosting/public/privacy.html` and `hosting/public/terms.html` to commit to providing advance notice for material changes.

---

## License

Copyright 2026 Joseph Jon Booker

Licensed under the Apache License, Version 2.0 (the "License"); you may not use this project except in compliance with the License. See [`LICENSE`](./LICENSE) for the full license text.

For third-party font and icon attributions bundled in this repository, see [`THIRD_PARTY_NOTICES.md`](./THIRD_PARTY_NOTICES.md). Compiled app builds also display third-party library and font notices under **Settings → About → Open-source licenses**.
