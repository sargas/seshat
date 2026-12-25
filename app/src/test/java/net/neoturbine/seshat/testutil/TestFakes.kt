package net.neoturbine.seshat.testutil

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

class FakeConnectivityRepository(
    initialOffline: Boolean = false,
) : ConnectivityRepository {
    val isOffline = MutableStateFlow(initialOffline)

    override fun observeIsOffline(): Flow<Boolean> = isOffline

    override fun isCurrentlyOffline(): Boolean = isOffline.value

    fun setOffline(offline: Boolean) {
        isOffline.value = offline
    }
}

class FakeAuthSessionRepository(
    val accountFlow: MutableStateFlow<UserAccount?>,
    private val onObserve: (() -> Unit)? = null,
) : AuthSessionRepository {
    constructor(
        initialAccount: UserAccount? = null,
        onObserve: (() -> Unit)? = null,
    ) : this(MutableStateFlow(initialAccount), onObserve)

    override fun observeSignedInAccount(): Flow<UserAccount?> =
        onObserve?.let { hook -> accountFlow.onStart { hook() } } ?: accountFlow

    override fun currentAccount(): UserAccount? = accountFlow.value

    fun setAccount(account: UserAccount?) {
        accountFlow.value = account
    }
}

class FakeJournalPreferencesRepository(
    initialPreferences: DisplayPreferences = DisplayPreferences(),
    private val customFlow: Flow<DisplayPreferences>? = null,
) : JournalPreferencesRepository {
    val displayPreferences = MutableStateFlow(initialPreferences)
    var failWrites: Boolean = false

    override fun observeDisplayPreferences(): Flow<DisplayPreferences> = customFlow ?: displayPreferences

    override suspend fun setThemePreference(preference: ThemePreference) {
        if (failWrites) throw IOException("Simulated preference write error")
        displayPreferences.value = displayPreferences.value.copy(themePreference = preference)
    }

    override suspend fun setDynamicColor(enabled: Boolean) {
        if (failWrites) throw IOException("Simulated preference write error")
        displayPreferences.value = displayPreferences.value.copy(dynamicColor = enabled)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    val testDispatcher: TestDispatcher = StandardTestDispatcher(),
) : TestWatcher() {
    override fun starting(description: Description) {
        Dispatchers.setMain(testDispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}

fun testTask(
    id: String = "task-1",
    title: String = "Task $id",
    status: TaskStatus = TaskStatus.OPEN,
    loggedDate: LocalDate = LocalDate.of(2026, 11, 20),
    activeMonth: YearMonth = YearMonth.from(loggedDate),
    targetDate: LocalDate? = null,
    carryoverCount: Int = 0,
    originTaskId: String? = if (carryoverCount > 0) "origin-$id" else null,
    resolvedAt: Instant? = null,
    createdAt: Instant = Instant.ofEpochMilli(100L),
    sortOrder: Int = 0,
): Task =
    Task(
        id = id,
        title = title,
        status = status,
        loggedDate = loggedDate,
        activeMonth = activeMonth,
        targetDate = targetDate,
        carryoverCount = carryoverCount,
        originTaskId = originTaskId,
        resolvedAt = resolvedAt,
        createdAt = createdAt,
        sortOrder = sortOrder,
    )
