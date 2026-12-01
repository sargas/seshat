package net.neoturbine.seshat.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.data.repository.DataStorePreferencesRepository
import net.neoturbine.seshat.data.repository.RoomTaskRepository
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.port.ClockProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoomTaskDaoRobolectricTest {
    private lateinit var context: Context
    private lateinit var database: SeshatDatabase
    private lateinit var repository: RoomTaskRepository
    private val fixedClock =
        object : ClockProvider {
            override fun today(): LocalDate = LocalDate.of(2026, 11, 27)

            override fun currentYearMonth(): YearMonth = YearMonth.of(2026, 11)

            override fun now(): Instant = Instant.ofEpochMilli(1_700_000_000_000)
        }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database =
            Room
                .inMemoryDatabaseBuilder(context, SeshatDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        repository =
            RoomTaskRepository(
                taskDao = database.taskDao(),
                clockProvider = fixedClock,
            )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `upserts queries updates and supports rolling window active months`() =
        runTest {
            val nov = YearMonth.of(2026, 11)
            val dec = YearMonth.of(2026, 12)
            val oct = YearMonth.of(2026, 10)
            val novTask =
                Task(
                    id = "t-1",
                    title = "Order furnace filters",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 11, 27),
                    activeMonth = nov,
                    targetDate = LocalDate.of(2026, 12, 5),
                    carryoverCount = 0,
                    createdAt = Instant.ofEpochMilli(1_700_000_000_000),
                )
            val decPreRolloverTask =
                novTask.copy(
                    id = "t-dec",
                    title = "Captured on Dec 1 before Nov rollover",
                    loggedDate = LocalDate.of(2026, 12, 1),
                    activeMonth = dec,
                )
            val octClosedTask =
                novTask.copy(
                    id = "t-oct",
                    title = "Closed Oct task",
                    loggedDate = LocalDate.of(2026, 10, 14),
                    activeMonth = oct,
                    status = TaskStatus.DONE,
                )
            val migratedTask =
                novTask.copy(
                    id = "t-2",
                    title = "Migrated historical entry",
                    status = TaskStatus.MIGRATED,
                )

            repository.upsertTask(novTask)
            repository.upsertTask(decPreRolloverTask)
            repository.upsertTask(octClosedTask)
            repository.upsertTask(migratedTask)

            // Rolling window >= Nov includes Nov + Dec tasks, excludes Oct and MIGRATED rows
            val observed = repository.observeActiveMonthTasks(nov).first()
            assertEquals(setOf(novTask, decPreRolloverTask), observed.toSet())

            // Rollover queue strictly before Dec includes Nov open task, excludes Dec open task
            val rolloverQueue = repository.getOpenTasksBeforeMonth(dec)
            assertEquals(listOf(novTask), rolloverQueue)

            val updated =
                novTask.copy(
                    status = TaskStatus.DONE,
                    resolvedAt = Instant.ofEpochMilli(1_700_000_050_000),
                )
            repository.upsertTask(updated)
            assertEquals(updated, repository.getTaskById("t-1"))

            repository.deleteTask("t-1")
            assertNull(repository.getTaskById("t-1"))
        }

    @Test
    fun `applies rollover transaction atomically with journal_meta active month across year boundary`() =
        runTest {
            val dec2026 = YearMonth.of(2026, 12)
            val jan2027 = YearMonth.of(2027, 1)

            val original =
                Task(
                    id = "dec-1",
                    title = "Renew domain name",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 12, 14),
                    activeMonth = dec2026,
                    targetDate = LocalDate.of(2027, 1, 10),
                    carryoverCount = 0,
                    createdAt = Instant.ofEpochMilli(1_700_000_000_000),
                )
            repository.upsertTask(original)

            val migratedParent =
                original.copy(
                    status = TaskStatus.MIGRATED,
                    resolvedAt = Instant.ofEpochMilli(1_704_067_200_000),
                )
            val carriedChild =
                Task(
                    id = "jan-1",
                    title = "Renew domain name on registrar",
                    status = TaskStatus.OPEN,
                    loggedDate = original.loggedDate,
                    activeMonth = jan2027,
                    targetDate = original.targetDate,
                    carryoverCount = 1,
                    originTaskId = original.id,
                    createdAt = Instant.ofEpochMilli(1_704_067_200_000),
                )

            repository.applyRollover(
                targetMonth = jan2027,
                updatedClosingTasks = listOf(migratedParent),
                insertedTargetTasks = listOf(carriedChild),
                dailyReflectionDate = LocalDate.of(2027, 1, 2),
            )

            // Active month and daily reflection date in journal_meta advanced atomically
            assertEquals(jan2027, repository.observeActiveYearMonth().first())
            assertEquals(LocalDate.of(2027, 1, 2), repository.observeLastDailyReflectionDate().first())
            // Active query for Jan 2027 sees carriedChild only
            assertEquals(listOf(carriedChild), repository.observeActiveMonthTasks(jan2027).first())
            // Closed-months query strictly before Jan 2027 includes Dec 2026 MIGRATED row
            assertEquals(listOf(migratedParent), repository.observeClosedMonthsTasks(jan2027).first())
            // Full archive query for Dec 2026 preserves original MIGRATED wording
            assertEquals(listOf(migratedParent), repository.observeAllTasksForMonth(dec2026).first())
        }

    @Test
    fun `persists and clears lastDailyReflectionDate in journal_meta without altering activeYearMonth`() =
        runTest {
            assertNull(repository.observeLastDailyReflectionDate().first())

            val reflectedDay = LocalDate.of(2026, 11, 27)
            repository.setLastDailyReflectionDate(reflectedDay)
            assertEquals(reflectedDay, repository.observeLastDailyReflectionDate().first())
            assertEquals(YearMonth.of(2026, 11), repository.observeActiveYearMonth().first())

            repository.setLastDailyReflectionDate(null)
            assertNull(repository.observeLastDailyReflectionDate().first())
            assertEquals(YearMonth.of(2026, 11), repository.observeActiveYearMonth().first())
        }

    @Test
    fun `seeds activeYearMonth from legacy provider or earliest open task when journal_meta is empty`() =
        runTest {
            val oct = YearMonth.of(2026, 10)
            val legacyRepo =
                RoomTaskRepository(
                    taskDao = database.taskDao(),
                    clockProvider = fixedClock,
                    legacyActiveMonthProvider = { oct },
                )
            assertEquals(oct, legacyRepo.observeActiveYearMonth().first())

            // Fresh DB without legacy value falls back to earliest open task month
            val db2 =
                Room
                    .inMemoryDatabaseBuilder(context, SeshatDatabase::class.java)
                    .allowMainThreadQueries()
                    .build()
            try {
                val sep = YearMonth.of(2026, 9)
                db2.taskDao().upsertTask(
                    Task(
                        id = "sep-1",
                        title = "Old open task",
                        status = TaskStatus.OPEN,
                        loggedDate = LocalDate.of(2026, 9, 10),
                        activeMonth = sep,
                        createdAt = Instant.ofEpochMilli(100L),
                    ).toEntity(),
                )
                val fallbackRepo =
                    RoomTaskRepository(
                        taskDao = db2.taskDao(),
                        clockProvider = fixedClock,
                        legacyActiveMonthProvider = { null },
                    )
                assertEquals(sep, fallbackRepo.observeActiveYearMonth().first())
            } finally {
                db2.close()
            }
        }

    @Test
    fun `MIGRATION_1_2 preserves existing v1 tasks and creates journal_meta table`() =
        runTest {
            val dbName = "seshat_migration_test_${System.nanoTime()}.db"
            val dbFile = context.getDatabasePath(dbName)
            dbFile.parentFile?.mkdirs()

            // Create a genuine Room v1 SQLite database with the original tasks table
            SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { sqlite ->
                sqlite.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tasks` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `logged_date` TEXT NOT NULL,
                        `active_month` TEXT NOT NULL,
                        `target_date` TEXT,
                        `carryover_count` INTEGER NOT NULL,
                        `origin_task_id` TEXT,
                        `created_at` INTEGER NOT NULL,
                        `resolved_at` INTEGER,
                        `sort_order` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_active_month` ON `tasks` (`active_month`)")
                sqlite.execSQL(
                    """
                    INSERT INTO `tasks` VALUES (
                        'legacy-1', 'Preserved task', 'OPEN', '2026-10-15', '2026-10',
                        NULL, 0, NULL, 1700000000000, NULL, 0
                    )
                    """.trimIndent(),
                )
                sqlite.version = 1
            }

            val migratedDb =
                Room
                    .databaseBuilder(context, SeshatDatabase::class.java, dbName)
                    .addMigrations(SeshatDatabase.MIGRATION_1_2, SeshatDatabase.MIGRATION_2_3)
                    .allowMainThreadQueries()
                    .build()
            try {
                val migratedRepo =
                    RoomTaskRepository(
                        taskDao = migratedDb.taskDao(),
                        clockProvider = fixedClock,
                    )
                val preserved = migratedRepo.getTaskById("legacy-1")
                assertEquals("Preserved task", preserved?.title)
                // Earliest open task fallback picks 2026-10 and persists it into journal_meta
                assertEquals(YearMonth.of(2026, 10), migratedRepo.observeActiveYearMonth().first())
                assertNull(migratedRepo.observeLastDailyReflectionDate().first())
            } finally {
                migratedDb.close()
                dbFile.delete()
            }
        }

    @Test
    fun `TaskMapper fails loud with column context and never leaks private task title`() {
        val secretTitle = "Private medical appointment notes 12345"
        val badEntity =
            TaskEntity(
                id = "bad-1",
                title = secretTitle,
                status = "CORRUPT_STATUS",
                loggedDate = "2026-11-10",
                activeMonth = "2026-11",
                targetDate = null,
                carryoverCount = 0,
                originTaskId = null,
                createdAt = 100L,
                resolvedAt = null,
                sortOrder = 0,
            )

        try {
            badEntity.toDomain()
            fail("Expected IllegalStateException on corrupt status")
        } catch (ex: IllegalStateException) {
            assertTrue(ex.message.orEmpty().contains("status"))
            assertFalse("Must never leak task title into exception message", ex.message.orEmpty().contains(secretTitle))
        }

        val badDateEntity = badEntity.copy(status = "OPEN", loggedDate = "not-a-date")
        try {
            badDateEntity.toDomain()
            fail("Expected IllegalStateException on corrupt logged_date")
        } catch (ex: IllegalStateException) {
            assertTrue(ex.message.orEmpty().contains("logged_date"))
            assertFalse(ex.message.orEmpty().contains(secretTitle))
        }
    }

    @Test
    fun `DataStorePreferencesRepository recovers cleanly from corrupted preferences file`() =
        runTest {
            val corruptFile = File(context.filesDir, "datastore/seshat_preferences.preferences_pb")
            corruptFile.parentFile?.mkdirs()
            corruptFile.writeBytes(byteArrayOf(0x01, 0x02, 0x03, 0x7F, -0x01, 0x55))

            val prefsRepo = DataStorePreferencesRepository(context)
            val prefs = prefsRepo.observeDisplayPreferences().first()
            assertEquals(DisplayPreferences(ThemePreference.SYSTEM, dynamicColor = false), prefs)
        }

    @Test
    fun `observes total task count and distinct archived month count accurately`() =
        runTest {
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
                    createdAt = Instant.ofEpochMilli(100L),
                ),
            )
            repository.upsertTask(
                Task(
                    id = "oct-2",
                    title = "Oct crossed out",
                    status = TaskStatus.CROSSED_OUT,
                    loggedDate = LocalDate.of(2026, 10, 8),
                    activeMonth = oct,
                    createdAt = Instant.ofEpochMilli(200L),
                ),
            )
            repository.upsertTask(
                Task(
                    id = "nov-1",
                    title = "Nov migrated",
                    status = TaskStatus.MIGRATED,
                    loggedDate = LocalDate.of(2026, 11, 2),
                    activeMonth = nov,
                    createdAt = Instant.ofEpochMilli(300L),
                ),
            )
            repository.upsertTask(
                Task(
                    id = "dec-1",
                    title = "Dec active",
                    status = TaskStatus.OPEN,
                    loggedDate = LocalDate.of(2026, 12, 1),
                    activeMonth = dec,
                    createdAt = Instant.ofEpochMilli(400L),
                ),
            )

            assertEquals(4, repository.observeTotalTaskCount().first())
            assertEquals(2, repository.observeArchivedMonthCount(dec).first())
            assertEquals(1, repository.observeArchivedMonthCount(nov).first())
        }
}
