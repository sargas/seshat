# Seshat — Agent Instructions

Refer to [`README.md`](./README.md) as the current single source of truth for Seshat's architecture, persistence and security model, coding guidelines, testing conventions, CI workflow, and unified backlog.

## Quick Reminders for Agents

- **Architecture & Guardrails**: Follow all rules in `README.md` (strict Decoupled MVI + Ports & Adapters boundaries enforced by `ArchitectureKonsistTest`, named Firestore database ID `R.string.firestore_database_id`, 1:1 alignment with `firestore.rules`, `Task.MAX_TITLE_LENGTH` = 500, and Material 3 / `SeshatExtendedColors` tokens). Update `ArchitectureKonsistTest` guardrails whenever introducing or changing architectural patterns, packages, MVI contracts, or persistence/design/security rules.
- **Quality Checks, Tests & Placeholders**: Always use generic synthetic placeholders (e.g., `Example User`, `example@example.com`, placeholder Firebase config/IDs) in tests, screenshot journeys, and CI—never real user data or secrets. Format Kotlin/Gradle files with `./gradlew spotlessApply` and verify changes locally with `./gradlew :app:check` (Spotless, Detekt + Compose Rules, strict Android Lint, and `:app:testDebugUnitTest` including Konsist), plus `firestore.test.js` against the local emulator when touching `firestore.rules`.
- **Backlog**: Keep all todo items in the single unified **Backlog** list in `README.md`. Splitting agent-specific instructions out of `README.md` into this file is tracked as a backlog item there.
