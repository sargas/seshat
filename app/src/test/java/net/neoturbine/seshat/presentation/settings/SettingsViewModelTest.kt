package net.neoturbine.seshat.presentation.settings

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.data.export.JsonJournalExportSerializer
import net.neoturbine.seshat.domain.model.JournalExportData
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.domain.port.DiagnosticReporter
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.domain.usecase.BuildJournalExportUseCase
import net.neoturbine.seshat.testutil.FakeAuthSessionRepository
import net.neoturbine.seshat.testutil.FakeClockProvider
import net.neoturbine.seshat.testutil.FakeConnectivityRepository
import net.neoturbine.seshat.testutil.FakeDiagnosticsConsentRepository
import net.neoturbine.seshat.testutil.FakeJournalPreferencesRepository
import net.neoturbine.seshat.testutil.FakeTaskRepository
import net.neoturbine.seshat.testutil.MainDispatcherRule
import net.neoturbine.seshat.testutil.testTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val sampleAccount =
        UserAccount(
            uid = "uid-123",
            displayName = "Example User",
            email = "example@example.com",
        )

    private val clock =
        FakeClockProvider(
            today = LocalDate.of(2026, 12, 25),
            now = Instant.parse("2026-12-25T16:15:00Z"),
        )

    private fun createViewModel(
        prefs: FakeJournalPreferencesRepository = FakeJournalPreferencesRepository(),
        consentRepo: FakeDiagnosticsConsentRepository = FakeDiagnosticsConsentRepository(),
        authRepo: FakeAuthSessionRepository = FakeAuthSessionRepository(sampleAccount),
        connectivityRepo: FakeConnectivityRepository = FakeConnectivityRepository(),
        taskRepo: TaskRepository = FakeTaskRepository(YearMonth.of(2026, 12)),
        diagnosticReporter: DiagnosticReporter = DiagnosticReporter.NoOp,
    ): SettingsViewModel =
        SettingsViewModel(
            preferencesRepository = prefs,
            authSessionRepository = authRepo,
            connectivityRepository = connectivityRepo,
            buildJournalExportUseCase =
                BuildJournalExportUseCase(
                    taskRepository = taskRepo,
                    authSessionRepository = authRepo,
                    connectivityRepository = connectivityRepo,
                    clockProvider = clock,
                    serializer = JsonJournalExportSerializer(),
                    encodeDispatcher = mainDispatcherRule.testDispatcher,
                ),
            diagnosticsConsentRepository = consentRepo,
            diagnosticReporter = diagnosticReporter,
            ioDispatcher = mainDispatcherRule.testDispatcher,
        )

    @Test
    fun `observes display preferences account sync state and updates theme and dynamic color`() =
        runTest {
            val prefs = FakeJournalPreferencesRepository()
            val authRepo = FakeAuthSessionRepository(sampleAccount)
            val connectivityRepo = FakeConnectivityRepository()

            val viewModel =
                createViewModel(
                    prefs = prefs,
                    authRepo = authRepo,
                    connectivityRepo = connectivityRepo,
                )

            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()

            val initial = viewModel.uiState.value
            assertEquals(ThemePreference.SYSTEM, initial.displayPreferences.themePreference)
            assertFalse(initial.displayPreferences.dynamicColor)
            assertEquals(sampleAccount, initial.userAccount)
            assertFalse(initial.isOffline)

            viewModel.onIntent(SettingsIntent.SelectThemePreference(ThemePreference.DARK))
            viewModel.onIntent(SettingsIntent.SetDynamicColor(true))
            connectivityRepo.setOffline(true)
            advanceUntilIdle()

            val updated = viewModel.uiState.value
            assertEquals(ThemePreference.DARK, updated.displayPreferences.themePreference)
            assertTrue(updated.displayPreferences.dynamicColor)
            assertTrue(updated.isOffline)

            viewModel.onIntent(SettingsIntent.SelectThemePreference(ThemePreference.LIGHT))
            viewModel.onIntent(SettingsIntent.SetDynamicColor(false))
            connectivityRepo.setOffline(false)
            advanceUntilIdle()

            assertEquals(ThemePreference.LIGHT, viewModel.uiState.value.displayPreferences.themePreference)
            assertFalse(viewModel.uiState.value.displayPreferences.dynamicColor)
            assertFalse(viewModel.uiState.value.isOffline)
        }

    @Test
    fun `tracks account sign-out cleanly`() =
        runTest {
            val authRepo = FakeAuthSessionRepository(sampleAccount)
            val viewModel = createViewModel(authRepo = authRepo)

            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()
            assertEquals(sampleAccount, viewModel.uiState.value.userAccount)

            authRepo.setAccount(null)
            advanceUntilIdle()
            assertNull(viewModel.uiState.value.userAccount)
        }

    @Test
    fun `observes and updates crash diagnostics consent`() =
        runTest {
            val consentRepo = FakeDiagnosticsConsentRepository()
            val viewModel = createViewModel(consentRepo = consentRepo)

            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()
            assertFalse(viewModel.uiState.value.crashDiagnosticsEnabled)

            viewModel.onIntent(SettingsIntent.SetCrashDiagnosticsEnabled(true))
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.crashDiagnosticsEnabled)
            assertEquals(listOf(true), consentRepo.optInChanges)

            viewModel.onIntent(SettingsIntent.SetCrashDiagnosticsEnabled(false))
            advanceUntilIdle()
            assertFalse(viewModel.uiState.value.crashDiagnosticsEnabled)
            assertEquals(listOf(true, false), consentRepo.optInChanges)
        }

    @Test
    fun `propagates preference write IO exceptions loudly`() {
        val prefs = FakeJournalPreferencesRepository().apply { failWrites = true }
        val consentRepo = FakeDiagnosticsConsentRepository().apply { failWrites = true }
        val viewModel =
            createViewModel(
                prefs = prefs,
                consentRepo = consentRepo,
                authRepo = FakeAuthSessionRepository(),
            )

        assertThrows(IOException::class.java) {
            runTest(mainDispatcherRule.testDispatcher) {
                viewModel.onIntent(SettingsIntent.SelectThemePreference(ThemePreference.DARK))
                advanceUntilIdle()
            }
        }

        assertThrows(IOException::class.java) {
            runTest(mainDispatcherRule.testDispatcher) {
                viewModel.onIntent(SettingsIntent.SetDynamicColor(true))
                advanceUntilIdle()
            }
        }

        assertThrows(IOException::class.java) {
            runTest(mainDispatcherRule.testDispatcher) {
                viewModel.onIntent(SettingsIntent.SetCrashDiagnosticsEnabled(true))
                advanceUntilIdle()
            }
        }
    }

    @Test
    fun `export happy path prompts save picker writes UTF-8 JSON and emits ExportSucceeded`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val taskRepo =
                FakeTaskRepository(
                    initialMonth = YearMonth.of(2026, 12),
                    initialTasks = listOf(testTask(id = "task-1", title = "Backup item")),
                )
            val viewModel = createViewModel(taskRepo = taskRepo)
            val effects = mutableListOf<SettingsEffect>()

            backgroundScope.launch { viewModel.uiState.collect {} }
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.effects.collect { effects += it }
            }
            advanceUntilIdle()

            viewModel.onIntent(SettingsIntent.RequestExportJournal)
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.isExporting)
            assertNull(viewModel.uiState.value.exportError)
            assertEquals(
                listOf(SettingsEffect.PromptExportSave("seshat-journal-2026-12-25.json")),
                effects,
            )

            var writtenContent: String? = null
            viewModel.onIntent(
                SettingsIntent.CompleteExportSave(
                    ExportSaveResult.Write { content ->
                        writtenContent = content
                    },
                ),
            )
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isExporting)
            assertNull(viewModel.uiState.value.exportError)
            assertTrue(writtenContent?.contains("\"Backup item\"") == true)
            assertEquals(
                listOf(
                    SettingsEffect.PromptExportSave("seshat-journal-2026-12-25.json"),
                    SettingsEffect.ExportSucceeded,
                ),
                effects,
            )
        }

    @Test
    fun `cancelling export save picker clears loading state without error or success snackbar`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val viewModel = createViewModel()
            val effects = mutableListOf<SettingsEffect>()

            backgroundScope.launch { viewModel.uiState.collect {} }
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.effects.collect { effects += it }
            }
            advanceUntilIdle()

            viewModel.onIntent(SettingsIntent.RequestExportJournal)
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.isExporting)

            viewModel.onIntent(SettingsIntent.CompleteExportSave(ExportSaveResult.Cancelled))
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isExporting)
            assertNull(viewModel.uiState.value.exportError)
            assertEquals(1, effects.size)
        }

    @Test
    fun `export surfaces OFFLINE GENERIC and WRITE_FAILED errors and ignores duplicate taps in flight`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val connectivity = FakeConnectivityRepository(initialOffline = true)
            val taskRepo = FakeTaskRepository(YearMonth.of(2026, 12))
            val reportedErrors = mutableListOf<Throwable>()
            val viewModel =
                createViewModel(
                    connectivityRepo = connectivity,
                    taskRepo = taskRepo,
                    diagnosticReporter = { _, _, error, _ -> reportedErrors += error },
                )

            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()

            // Offline error
            viewModel.onIntent(SettingsIntent.RequestExportJournal)
            advanceUntilIdle()
            assertFalse(viewModel.uiState.value.isExporting)
            assertEquals(JournalExportError.OFFLINE, viewModel.uiState.value.exportError)
            viewModel.onIntent(SettingsIntent.DismissExportError)
            advanceUntilIdle()
            assertNull(viewModel.uiState.value.exportError)

            // Fetch failure -> GENERIC
            connectivity.setOffline(false)
            taskRepo.failNext(FakeTaskRepository.Op.JOURNAL_EXPORT)
            viewModel.onIntent(SettingsIntent.RequestExportJournal)
            advanceUntilIdle()
            assertEquals(JournalExportError.GENERIC, viewModel.uiState.value.exportError)
            viewModel.onIntent(SettingsIntent.DismissExportError)
            advanceUntilIdle()

            // Write IOException -> WRITE_FAILED + non-fatal diagnostic
            viewModel.onIntent(SettingsIntent.RequestExportJournal)
            advanceUntilIdle()
            viewModel.onIntent(
                SettingsIntent.CompleteExportSave(
                    ExportSaveResult.Write {
                        throw IOException("Disk full")
                    },
                ),
            )
            advanceUntilIdle()
            assertFalse(viewModel.uiState.value.isExporting)
            assertEquals(JournalExportError.WRITE_FAILED, viewModel.uiState.value.exportError)
            assertEquals(1, reportedErrors.size)

            // Write SecurityException -> WRITE_FAILED + non-fatal diagnostic
            viewModel.onIntent(SettingsIntent.DismissExportError)
            viewModel.onIntent(SettingsIntent.RequestExportJournal)
            advanceUntilIdle()
            viewModel.onIntent(
                SettingsIntent.CompleteExportSave(
                    ExportSaveResult.Write {
                        throw SecurityException("Permission revoked")
                    },
                ),
            )
            advanceUntilIdle()
            assertFalse(viewModel.uiState.value.isExporting)
            assertEquals(JournalExportError.WRITE_FAILED, viewModel.uiState.value.exportError)
            assertEquals(2, reportedErrors.size)

            // Launcher unavailable -> WRITE_FAILED
            viewModel.onIntent(SettingsIntent.DismissExportError)
            viewModel.onIntent(SettingsIntent.RequestExportJournal)
            advanceUntilIdle()
            viewModel.onIntent(SettingsIntent.CompleteExportSave(ExportSaveResult.Failed))
            advanceUntilIdle()
            assertFalse(viewModel.uiState.value.isExporting)
            assertEquals(JournalExportError.WRITE_FAILED, viewModel.uiState.value.exportError)
        }

    @Test
    fun `ignores duplicate export requests while a fetch is already in flight`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val gate = CompletableDeferred<JournalExportData>()
            var fetchCalls = 0
            val baseRepo = FakeTaskRepository(YearMonth.of(2026, 12))
            val slowRepo =
                object : TaskRepository by baseRepo {
                    override suspend fun fetchJournalExportData(): JournalExportData {
                        fetchCalls++
                        return gate.await()
                    }
                }
            val viewModel = createViewModel(taskRepo = slowRepo)
            backgroundScope.launch { viewModel.uiState.collect {} }
            advanceUntilIdle()

            viewModel.onIntent(SettingsIntent.RequestExportJournal)
            viewModel.onIntent(SettingsIntent.RequestExportJournal)
            advanceUntilIdle()

            assertEquals(1, fetchCalls)
            assertTrue(viewModel.uiState.value.isExporting)

            gate.complete(JournalExportData(journalMeta = null, tasks = emptyList()))
            advanceUntilIdle()
            viewModel.onIntent(SettingsIntent.CompleteExportSave(ExportSaveResult.Cancelled))
            advanceUntilIdle()
            assertFalse(viewModel.uiState.value.isExporting)
        }
}
