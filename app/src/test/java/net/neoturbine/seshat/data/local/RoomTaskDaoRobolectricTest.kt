package net.neoturbine.seshat.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import net.neoturbine.seshat.data.repository.RoomTaskRepository
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoomTaskDaoRobolectricTest {

    private lateinit var database: SeshatDatabase
    private lateinit var repository: RoomTaskRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, SeshatDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomTaskRepository(database.taskDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `upserts queries updates and excludes migrated rows in active month`() = runTest {
        val nov = YearMonth.of(2026, 11)
        val activeTask = Task(
            id = "t-1",
            title = "Order furnace filters",
            status = TaskStatus.OPEN,
            loggedDate = LocalDate.of(2026, 11, 27),
            activeMonth = nov,
            targetDate = LocalDate.of(2026, 12, 5),
            carryoverCount = 0,
            createdAt = Instant.ofEpochMilli(1_700_000_000_000)
        )
        val migratedTask = activeTask.copy(
            id = "t-2",
            title = "Migrated historical entry",
            status = TaskStatus.MIGRATED
        )

        repository.upsertTask(activeTask)
        repository.upsertTask(migratedTask)

        val observed = repository.observeActiveMonthTasks(nov).first()
        assertEquals(listOf(activeTask), observed)

        val updated = activeTask.copy(
            status = TaskStatus.DONE,
            resolvedAt = Instant.ofEpochMilli(1_700_000_050_000)
        )
        repository.upsertTask(updated)
        assertEquals(updated, repository.getTaskById("t-1"))

        repository.deleteTask("t-1")
        assertNull(repository.getTaskById("t-1"))
    }

    @Test
    fun `applies rollover transaction atomically and queries closed months across year boundary`() = runTest {
        val dec2026 = YearMonth.of(2026, 12)
        val jan2027 = YearMonth.of(2027, 1)

        val original = Task(
            id = "dec-1",
            title = "Renew domain name",
            status = TaskStatus.OPEN,
            loggedDate = LocalDate.of(2026, 12, 14),
            activeMonth = dec2026,
            targetDate = LocalDate.of(2027, 1, 10),
            carryoverCount = 0,
            createdAt = Instant.ofEpochMilli(1_700_000_000_000)
        )
        repository.upsertTask(original)

        val migratedParent = original.copy(
            status = TaskStatus.MIGRATED,
            resolvedAt = Instant.ofEpochMilli(1_704_067_200_000)
        )
        val carriedChild = Task(
            id = "jan-1",
            title = "Renew domain name on registrar",
            status = TaskStatus.OPEN,
            loggedDate = original.loggedDate,
            activeMonth = jan2027,
            targetDate = original.targetDate,
            carryoverCount = 1,
            originTaskId = original.id,
            createdAt = Instant.ofEpochMilli(1_704_067_200_000)
        )

        repository.applyRollover(
            updatedClosingTasks = listOf(migratedParent),
            insertedTargetTasks = listOf(carriedChild)
        )

        // Active query for Jan 2027 sees carriedChild only
        assertEquals(listOf(carriedChild), repository.observeActiveMonthTasks(jan2027).first())
        // Active query for Dec 2026 excludes MIGRATED row
        assertEquals(emptyList<Task>(), repository.getActiveMonthTasks(dec2026))
        // Closed-months query strictly before Jan 2027 includes Dec 2026 MIGRATED row
        assertEquals(listOf(migratedParent), repository.observeClosedMonthsTasks(jan2027).first())
        // Full archive query for Dec 2026 preserves original MIGRATED wording
        assertEquals(listOf(migratedParent), repository.observeAllTasksForMonth(dec2026).first())
    }

    @Test
    fun `observes total task count and distinct archived month count accurately`() = runTest {
        val oct = YearMonth.of(2026, 10)
        val nov = YearMonth.of(2026, 11)
        val dec = YearMonth.of(2026, 12)

        assertEquals(0, repository.observeTotalTaskCount().first())
        assertEquals(0, repository.observeArchivedMonthCount(dec).first())

        repository.upsertTask(
            Task(
                id = "oct-1",
                title = "Oct done",
                status = TaskStatus.DONE,
                loggedDate = LocalDate.of(2026, 10, 4),
                activeMonth = oct,
                createdAt = Instant.ofEpochMilli(100L)
            )
        )
        repository.upsertTask(
            Task(
                id = "oct-2",
                title = "Oct crossed out",
                status = TaskStatus.CROSSED_OUT,
                loggedDate = LocalDate.of(2026, 10, 8),
                activeMonth = oct,
                createdAt = Instant.ofEpochMilli(200L)
            )
        )
        repository.upsertTask(
            Task(
                id = "nov-1",
                title = "Nov migrated",
                status = TaskStatus.MIGRATED,
                loggedDate = LocalDate.of(2026, 11, 2),
                activeMonth = nov,
                createdAt = Instant.ofEpochMilli(300L)
            )
        )
        repository.upsertTask(
            Task(
                id = "dec-1",
                title = "Dec active",
                status = TaskStatus.OPEN,
                loggedDate = LocalDate.of(2026, 12, 1),
                activeMonth = dec,
                createdAt = Instant.ofEpochMilli(400L)
            )
        )

        assertEquals(4, repository.observeTotalTaskCount().first())
        assertEquals(2, repository.observeArchivedMonthCount(dec).first())
        assertEquals(1, repository.observeArchivedMonthCount(nov).first())
    }
}
