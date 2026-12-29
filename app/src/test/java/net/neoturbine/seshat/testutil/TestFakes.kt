package net.neoturbine.seshat.testutil

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import net.neoturbine.seshat.domain.model.CrashDiagnosticsDecision
import net.neoturbine.seshat.domain.model.DiagnosticsConsentState
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.OpenSourceLibrary
import net.neoturbine.seshat.domain.model.OpenSourceLicense
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.DiagnosticsConsentRepository
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import net.neoturbine.seshat.domain.port.OpenSourceLicensesRepository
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

class FakeDiagnosticsConsentRepository(
    initialState: DiagnosticsConsentState = DiagnosticsConsentState(),
    private val customFlow: Flow<DiagnosticsConsentState>? = null,
) : DiagnosticsConsentRepository {
    val consentState = MutableStateFlow(initialState)
    val optInChanges = mutableListOf<Boolean>()
    val syncedConsentValues = mutableListOf<Boolean>()
    var failWrites: Boolean = false

    override fun observeConsentState(): Flow<DiagnosticsConsentState> = customFlow ?: consentState

    override suspend fun setCrashDiagnosticsOptIn(enabled: Boolean) {
        if (failWrites) throw IOException("Simulated diagnostics consent write error")
        consentState.value = consentState.value.copy(decision = decisionFor(enabled))
        optInChanges += enabled
    }

    override suspend fun completeOnboarding(crashDiagnosticsOptIn: Boolean) {
        if (failWrites) throw IOException("Simulated onboarding consent write error")
        consentState.value =
            consentState.value.copy(
                decision = decisionFor(crashDiagnosticsOptIn),
                hasCompletedOnboarding = true,
            )
        optInChanges += crashDiagnosticsOptIn
    }

    override suspend fun markOnboardingCompleted() {
        if (failWrites) throw IOException("Simulated onboarding write error")
        consentState.value = consentState.value.copy(hasCompletedOnboarding = true)
    }

    override suspend fun syncPersistedConsent() {
        syncedConsentValues += observeConsentState().first().isEnabled
    }

    private fun decisionFor(enabled: Boolean): CrashDiagnosticsDecision =
        if (enabled) {
            CrashDiagnosticsDecision.OPTED_IN
        } else {
            CrashDiagnosticsDecision.OPTED_OUT
        }
}

class FakeOpenSourceLicensesRepository(
    var libraries: List<OpenSourceLibrary> = sampleOpenSourceLibraries(),
    var failNextLoad: Boolean = false,
) : OpenSourceLicensesRepository {
    var loadCount: Int = 0
        private set

    override suspend fun loadLibraries(): List<OpenSourceLibrary> {
        loadCount += 1
        if (failNextLoad) {
            failNextLoad = false
            throw IOException("Simulated license load failure")
        }
        return libraries
    }
}

fun sampleOpenSourceLibraries(): List<OpenSourceLibrary> {
    val apacheLicense =
        OpenSourceLicense(
            id = "Apache-2.0",
            name = "The Apache License, Version 2.0",
            url = "https://www.apache.org/licenses/LICENSE-2.0.txt",
            content =
                "Licensed under the Apache License, Version 2.0 (the \"License\"); " +
                    "you may not use this file except in compliance with the License.",
        )
    val oflLicense =
        OpenSourceLicense(
            id = "OFL-1.1",
            name = "SIL Open Font License 1.1",
            url = "https://spdx.org/licenses/OFL-1.1.html",
            content =
                "SIL OPEN FONT LICENSE Version 1.1 - 26 February 2007\n\n" +
                    "Permission is hereby granted, free of charge, to any person obtaining a copy of the Font Software.",
        )
    return listOf(
        OpenSourceLibrary(
            id = "androidx.compose.material3:material3",
            name = "Compose Material 3",
            version = "1.4.0",
            authors = listOf("The Android Open Source Project"),
            description = "Compose Material You design components.",
            website = "https://developer.android.com/jetpack/androidx/releases/compose-material3",
            licenses = listOf(apacheLicense),
        ),
        OpenSourceLibrary(
            id = "com.google.firebase:firebase-firestore",
            name = "Firebase Firestore",
            version = "25.0.0",
            authors = listOf("Google LLC"),
            description = "Cloud Firestore client SDK for Android.",
            website = "https://firebase.google.com",
            licenses = listOf(apacheLicense),
        ),
        OpenSourceLibrary(
            id = "font:jetbrains-mono",
            name = "JetBrains Mono",
            version = "2.211",
            authors = listOf("The JetBrains Mono Project Authors"),
            description = "Typeface for developers bundled for timestamps and monospace accents.",
            website = "https://github.com/JetBrains/JetBrainsMono",
            licenses = listOf(oflLicense),
        ),
        OpenSourceLibrary(
            id = "font:newsreader",
            name = "Newsreader",
            version = "1.003",
            authors = listOf("The Newsreader Project Authors"),
            description = "Editorial serif typeface bundled for headings.",
            website = "http://github.com/productiontype/Newsreader",
            licenses = listOf(oflLicense),
        ),
        OpenSourceLibrary(
            id = "font:plus-jakarta-sans",
            name = "Plus Jakarta Sans",
            version = "2.071",
            authors = listOf("The Plus Jakarta Sans Project Authors"),
            description = "Geometric sans-serif typeface bundled for journal body text.",
            website = "https://github.com/tokotype/PlusJakartaSans",
            licenses = listOf(oflLicense),
        ),
    )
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
