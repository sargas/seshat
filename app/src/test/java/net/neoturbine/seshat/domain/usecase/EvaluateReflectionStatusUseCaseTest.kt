package net.neoturbine.seshat.domain.usecase

import net.neoturbine.seshat.domain.model.JournalMeta
import net.neoturbine.seshat.domain.model.ReflectionStatus
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.testutil.testTask
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class EvaluateReflectionStatusUseCaseTest {
    private val useCase = EvaluateReflectionStatusUseCase()
    private val october = YearMonth.of(2026, 10)
    private val november = YearMonth.of(2026, 11)
    private val december = YearMonth.of(2026, 12)

    private data class ReflectionCase(
        val name: String,
        val today: LocalDate,
        val meta: JournalMeta,
        val activeTasks: List<Task> = emptyList(),
        val priorOpenTasks: List<Task> = emptyList(),
        val expectedStatus: ReflectionStatus,
        val expectedRolloverTarget: YearMonth? = null,
        val expectedLateSynced: Boolean = false,
    )

    private fun assertReflectionCases(cases: List<ReflectionCase>) {
        cases.forEach { case ->
            val detailed =
                useCase.evaluateDetailed(
                    today = case.today,
                    meta = case.meta,
                    activeTasks = case.activeTasks,
                    priorOpenTasks = case.priorOpenTasks,
                )
            assertEquals(case.name, case.expectedStatus, detailed.status)
            assertEquals(case.name, case.expectedRolloverTarget, detailed.pendingRolloverTarget)
            assertEquals(case.name, case.expectedLateSynced, detailed.hasLateSyncedPriorOpenTasks)
            assertEquals(
                case.name,
                case.expectedStatus,
                useCase(
                    today = case.today,
                    meta = case.meta,
                    activeTasks = case.activeTasks,
                    priorOpenTasks = case.priorOpenTasks,
                ),
            )
        }
    }

    @Test
    fun `evaluates reflection status across empty, today-only, daily, monthly, late-synced, and boundary scenarios`() {
        val nov27 = LocalDate.of(2026, 11, 27)
        val nov29 = LocalDate.of(2026, 11, 29)
        val dec1 = LocalDate.of(2026, 12, 1)
        val yesterdayTask = testTask(loggedDate = LocalDate.of(2026, 11, 26), activeMonth = november)
        val novTask = testTask(loggedDate = LocalDate.of(2026, 11, 28), activeMonth = november)
        val nov29Task = testTask(loggedDate = nov29, activeMonth = november)
        val reflectedNov29Meta = JournalMeta(activeYearMonth = november, lastDailyReflectionDate = nov29)

        assertReflectionCases(
            listOf(
                ReflectionCase(
                    name = "empty journal in current month",
                    today = nov27,
                    meta = JournalMeta(activeYearMonth = november),
                    expectedStatus = ReflectionStatus.CLEAR,
                ),
                ReflectionCase(
                    name = "empty journal in next month",
                    today = dec1,
                    meta = JournalMeta(activeYearMonth = november),
                    expectedStatus = ReflectionStatus.CLEAR,
                ),
                ReflectionCase(
                    name = "today-only task in current month",
                    today = nov27,
                    meta = JournalMeta(activeYearMonth = november),
                    activeTasks = listOf(testTask(loggedDate = nov27, activeMonth = november)),
                    expectedStatus = ReflectionStatus.CLEAR,
                ),
                ReflectionCase(
                    name = "today-only task in next month",
                    today = dec1,
                    meta = JournalMeta(activeYearMonth = november),
                    activeTasks = listOf(testTask(loggedDate = dec1, activeMonth = december)),
                    expectedStatus = ReflectionStatus.CLEAR,
                ),
                ReflectionCase(
                    name = "prior-day task with null lastDailyReflectionDate",
                    today = nov27,
                    meta = JournalMeta(activeYearMonth = november, lastDailyReflectionDate = null),
                    activeTasks = listOf(yesterdayTask),
                    expectedStatus = ReflectionStatus.DAILY_PENDING,
                ),
                ReflectionCase(
                    name = "prior-day task with earlier lastDailyReflectionDate",
                    today = nov27,
                    meta =
                        JournalMeta(
                            activeYearMonth = november,
                            lastDailyReflectionDate = LocalDate.of(2026, 11, 26),
                        ),
                    activeTasks = listOf(yesterdayTask),
                    expectedStatus = ReflectionStatus.DAILY_PENDING,
                ),
                ReflectionCase(
                    name = "prior-day task already reflected today",
                    today = nov27,
                    meta = JournalMeta(activeYearMonth = november, lastDailyReflectionDate = nov27),
                    activeTasks = listOf(yesterdayTask),
                    expectedStatus = ReflectionStatus.CLEAR,
                ),
                ReflectionCase(
                    name = "prior-day task with future lastDailyReflectionDate (clock moved back)",
                    today = nov27,
                    meta = JournalMeta(activeYearMonth = november, lastDailyReflectionDate = nov27.plusDays(1)),
                    activeTasks = listOf(yesterdayTask),
                    expectedStatus = ReflectionStatus.CLEAR,
                ),
                ReflectionCase(
                    name = "month rollover pending without daily reflection",
                    today = dec1,
                    meta = JournalMeta(activeYearMonth = november, lastDailyReflectionDate = null),
                    activeTasks = listOf(novTask),
                    expectedStatus = ReflectionStatus.MONTHLY_PENDING,
                    expectedRolloverTarget = december,
                ),
                ReflectionCase(
                    name = "month rollover takes precedence even if today marked reflected",
                    today = dec1,
                    meta = JournalMeta(activeYearMonth = november, lastDailyReflectionDate = dec1),
                    activeTasks = listOf(novTask),
                    expectedStatus = ReflectionStatus.MONTHLY_PENDING,
                    expectedRolloverTarget = december,
                ),
                ReflectionCase(
                    name = "late-synced prior-month open task triggers monthly recovery and suppresses daily",
                    today = nov27,
                    meta = JournalMeta(activeYearMonth = november, lastDailyReflectionDate = null),
                    activeTasks =
                        listOf(
                            testTask(id = "nov-1", loggedDate = LocalDate.of(2026, 11, 20), activeMonth = november),
                        ),
                    priorOpenTasks =
                        listOf(
                            testTask(id = "oct-late", loggedDate = LocalDate.of(2026, 10, 29), activeMonth = october),
                        ),
                    expectedStatus = ReflectionStatus.MONTHLY_PENDING,
                    expectedRolloverTarget = null,
                    expectedLateSynced = true,
                ),
                ReflectionCase(
                    name = "boundary same day as reflection remains clear",
                    today = nov29,
                    meta = reflectedNov29Meta,
                    activeTasks = listOf(nov29Task),
                    expectedStatus = ReflectionStatus.CLEAR,
                ),
                ReflectionCase(
                    name = "boundary crossing midnight becomes daily pending",
                    today = LocalDate.of(2026, 11, 30),
                    meta = reflectedNov29Meta,
                    activeTasks = listOf(nov29Task),
                    expectedStatus = ReflectionStatus.DAILY_PENDING,
                ),
                ReflectionCase(
                    name = "boundary crossing month becomes monthly pending",
                    today = dec1,
                    meta = reflectedNov29Meta,
                    activeTasks = listOf(nov29Task),
                    expectedStatus = ReflectionStatus.MONTHLY_PENDING,
                    expectedRolloverTarget = december,
                ),
            ),
        )
    }

    @Test
    fun `ignores migrated, out-of-window, and non-open prior tasks defensively`() {
        val today = LocalDate.of(2026, 11, 27)
        assertReflectionCases(
            listOf(
                ReflectionCase(
                    name = "migrated and prior-month tasks in activeTasks are ignored",
                    today = today,
                    meta = JournalMeta(activeYearMonth = november),
                    activeTasks =
                        listOf(
                            testTask(
                                id = "migrated",
                                loggedDate = LocalDate.of(2026, 11, 10),
                                activeMonth = november,
                                status = TaskStatus.MIGRATED,
                            ),
                            testTask(
                                id = "prior-in-active-list",
                                loggedDate = LocalDate.of(2026, 10, 15),
                                activeMonth = october,
                                status = TaskStatus.OPEN,
                            ),
                        ),
                    expectedStatus = ReflectionStatus.CLEAR,
                ),
                ReflectionCase(
                    name = "non-open and active-month tasks in priorOpenTasks are ignored",
                    today = today,
                    meta = JournalMeta(activeYearMonth = november, lastDailyReflectionDate = today),
                    priorOpenTasks =
                        listOf(
                            testTask(
                                id = "oct-done",
                                loggedDate = LocalDate.of(2026, 10, 20),
                                activeMonth = october,
                                status = TaskStatus.DONE,
                            ),
                            testTask(
                                id = "oct-crossed",
                                loggedDate = LocalDate.of(2026, 10, 21),
                                activeMonth = october,
                                status = TaskStatus.CROSSED_OUT,
                            ),
                            testTask(
                                id = "oct-migrated",
                                loggedDate = LocalDate.of(2026, 10, 22),
                                activeMonth = october,
                                status = TaskStatus.MIGRATED,
                            ),
                            testTask(
                                id = "nov-open",
                                loggedDate = LocalDate.of(2026, 11, 20),
                                activeMonth = november,
                                status = TaskStatus.OPEN,
                            ),
                        ),
                    expectedStatus = ReflectionStatus.CLEAR,
                ),
            ),
        )
    }
}
