package net.neoturbine.seshat.domain.model

import net.neoturbine.seshat.testutil.testTask
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class RolloverModelsTest {
    private val oct = YearMonth.of(2026, 10)
    private val nov = YearMonth.of(2026, 11)
    private val dec = YearMonth.of(2026, 12)

    @Test
    fun `hasMatchingRolloverDraft matches only eligible prior-month open tasks`() {
        val novOpen = testTask(id = "nov-open", activeMonth = nov, loggedDate = LocalDate.of(2026, 11, 10))
        val novDone =
            testTask(
                id = "nov-done",
                status = TaskStatus.DONE,
                activeMonth = nov,
                loggedDate = LocalDate.of(2026, 11, 11),
            )
        val decOpen = testTask(id = "dec-open", activeMonth = dec, loggedDate = LocalDate.of(2026, 12, 1))
        val octLate = testTask(id = "oct-late", activeMonth = oct, loggedDate = LocalDate.of(2026, 10, 29))
        val octDone =
            testTask(
                id = "oct-done",
                status = TaskStatus.DONE,
                activeMonth = oct,
                loggedDate = LocalDate.of(2026, 10, 28),
            )

        val monthlyAdvance =
            ReflectionEligibility(
                status = ReflectionStatus.MONTHLY_PENDING,
                pendingRolloverTarget = dec,
                hasLateSyncedPriorOpenTasks = false,
            )
        val lateSynced =
            ReflectionEligibility(
                status = ReflectionStatus.MONTHLY_PENDING,
                pendingRolloverTarget = null,
                hasLateSyncedPriorOpenTasks = true,
            )
        val clear =
            ReflectionEligibility(
                status = ReflectionStatus.CLEAR,
                pendingRolloverTarget = null,
                hasLateSyncedPriorOpenTasks = false,
            )

        assertFalse(hasMatchingRolloverDraft(RolloverDraft.EMPTY, monthlyAdvance, listOf(novOpen), emptyList()))
        assertTrue(
            hasMatchingRolloverDraft(
                RolloverDraft(mapOf("nov-open" to RolloverDecision.CarryOver)),
                monthlyAdvance,
                listOf(novOpen, decOpen),
                emptyList(),
            ),
        )
        assertTrue(
            hasMatchingRolloverDraft(
                RolloverDraft(mapOf("oct-late" to RolloverDecision.CarryOver)),
                monthlyAdvance,
                listOf(decOpen),
                listOf(octLate),
            ),
        )
        assertFalse(
            hasMatchingRolloverDraft(
                RolloverDraft(
                    mapOf("nov-done" to RolloverDecision.CarryOver, "dec-open" to RolloverDecision.CarryOver),
                ),
                monthlyAdvance,
                listOf(novDone, decOpen),
                emptyList(),
            ),
        )
        assertTrue(
            hasMatchingRolloverDraft(
                RolloverDraft(mapOf("oct-late" to RolloverDecision.MarkDone)),
                lateSynced,
                listOf(novOpen),
                listOf(octLate),
            ),
        )
        assertFalse(
            hasMatchingRolloverDraft(
                RolloverDraft(mapOf("oct-done" to RolloverDecision.MarkDone)),
                lateSynced,
                listOf(novOpen),
                listOf(octDone),
            ),
        )
        assertFalse(
            hasMatchingRolloverDraft(
                RolloverDraft(mapOf("nov-open" to RolloverDecision.CarryOver)),
                lateSynced,
                listOf(novOpen),
                listOf(octLate),
            ),
        )
        assertFalse(
            hasMatchingRolloverDraft(
                RolloverDraft(mapOf("nov-open" to RolloverDecision.CarryOver)),
                clear,
                listOf(novOpen),
                listOf(octLate),
            ),
        )
    }
}
