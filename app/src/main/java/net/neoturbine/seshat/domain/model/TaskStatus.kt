package net.neoturbine.seshat.domain.model

/**
 * Lifecycle state of a task within its owning [Task.activeMonth].
 *
 * - [OPEN]: Active bullet (•) at full contrast.
 * - [DONE]: Completed task marked with lowercase (x) and faded strikethrough.
 * - [CROSSED_OUT]: Intentionally dropped task retaining a faded bullet (•) and strikethrough.
 * - [MIGRATED]: Historical snapshot marker set during Monthly Reflection rollover (hidden from active month feeds).
 */
enum class TaskStatus {
    OPEN,
    DONE,
    CROSSED_OUT,
    MIGRATED,
}
