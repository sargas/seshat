package net.neoturbine.seshat

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import net.neoturbine.seshat.app.AccountDeletionOutcome
import net.neoturbine.seshat.app.FirestoreInstanceManager
import net.neoturbine.seshat.app.GoogleCredentialAuthController
import net.neoturbine.seshat.app.SeshatApplication
import net.neoturbine.seshat.app.SeshatContainer
import net.neoturbine.seshat.app.SeshatContainerOverrides
import net.neoturbine.seshat.app.SignInOutcome
import net.neoturbine.seshat.domain.model.AppLaunchRequest
import net.neoturbine.seshat.domain.model.AppLaunchTarget
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.testutil.FakeClockProvider
import net.neoturbine.seshat.testutil.FakeQuickCaptureDraftRepository
import net.neoturbine.seshat.testutil.FakeRolloverDraftRepository
import net.neoturbine.seshat.testutil.FakeTaskRepository
import net.neoturbine.seshat.ui.theme.SeshatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class MainActivityRobolectricTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `SeshatAuthenticatedRoot handles auto sign-in interactive error account switch and sign-out cleanup`() {
        val app = ApplicationProvider.getApplicationContext<SeshatApplication>()
        val prefsFlow = MutableStateFlow(DisplayPreferences())
        val authFlow = MutableStateFlow<UserAccount?>(null)
        val clearPersistenceCalls = mutableListOf<Int>()
        val cleanupGate = CompletableDeferred<Unit>()
        var blockNextCleanup = false
        var authObserveCount = 0

        val autoSignInGate = CompletableDeferred<Boolean>()
        var autoSignInCalls = 0
        var failInteractiveOnce = true

        val authController =
            fakeAuthController(
                onAttemptAutoSignIn = {
                    autoSignInCalls++
                    autoSignInGate.await()
                },
                onSignInInteractively = {
                    if (failInteractiveOnce) {
                        failInteractiveOnce = false
                        SignInOutcome.FAILED
                    } else {
                        authFlow.value =
                            UserAccount(
                                uid = "alice_uid_123",
                                displayName = "Example Alice",
                                email = "alice@example.com",
                            )
                        SignInOutcome.SUCCESS
                    }
                },
            )

        val container =
            createTestContainer(
                app = app,
                authController = authController,
                prefsFlow = prefsFlow,
                authFlow = authFlow,
                onObserveAuth = { authObserveCount++ },
                onClearPersistence = {
                    if (blockNextCleanup) {
                        blockNextCleanup = false
                        cleanupGate.await()
                    }
                    clearPersistenceCalls += 1
                },
            )

        try {
            composeTestRule.mainClock.autoAdvance = false
            composeTestRule.setContent {
                SeshatTheme {
                    SeshatAuthenticatedRoot(
                        activity = composeTestRule.activity,
                        container = container,
                    )
                }
            }
            composeTestRule.mainClock.advanceTimeBy(100L)

            // 1. Shows AuthCheckingScreen while initial silent auto sign-in is in flight
            composeTestRule.onNodeWithTag("auth_checking_screen").assertIsDisplayed()
            assertEquals(1, autoSignInCalls)

            // Complete auto sign-in with no account -> transitions to AuthScreen
            autoSignInGate.complete(false)
            composeTestRule.mainClock.autoAdvance = true
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("auth_screen").assertIsDisplayed()

            // 2. Interactive sign-in error surfaces banner and dismisses cleanly
            composeTestRule.onNodeWithTag("auth_google_sign_in_button").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("auth_error_banner").assertIsDisplayed()
            composeTestRule.onNodeWithText("Dismiss").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("auth_error_banner").assertDoesNotExist()

            // 3. Interactive sign-in success mounts SeshatApp scoped to Alice
            composeTestRule.onNodeWithTag("auth_google_sign_in_button").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
            assertEquals("alice_uid_123", container.activeSessionUserId)

            // 4. Switching accounts (Alice -> Bob) tears down Alice's session and mounts Bob
            authFlow.value =
                UserAccount(
                    uid = "bob_uid_456",
                    displayName = "Example Bob",
                    email = "bob@example.com",
                )
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
            assertEquals("bob_uid_456", container.activeSessionUserId)
            assertEquals(0, clearPersistenceCalls.size)

            // 5. Signing out shows AuthCheckingScreen during async cleanup, then AuthScreen without re-running auto sign-in
            composeTestRule.mainClock.autoAdvance = false
            blockNextCleanup = true
            container.authSessionCoordinator.markAccountDeleted()
            composeTestRule.runOnUiThread {
                authFlow.value = null
            }
            composeTestRule.mainClock.advanceTimeBy(100L)
            composeTestRule.onNodeWithTag("auth_checking_screen").assertIsDisplayed()

            cleanupGate.complete(Unit)
            composeTestRule.mainClock.autoAdvance = true
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("auth_screen").assertIsDisplayed()
            composeTestRule.onNodeWithTag("auth_status_banner").assertIsDisplayed()
            composeTestRule.onNodeWithTag("auth_status_dismiss_button").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("auth_status_banner").assertDoesNotExist()
            assertEquals(1, autoSignInCalls)
            assertEquals(1, authObserveCount)
            assertEquals(1, clearPersistenceCalls.size)
        } finally {
            autoSignInGate.complete(false)
            cleanupGate.complete(Unit)
        }
    }

    @Test
    fun `re-signing in during sign-out cleanup stays on auth checking and preserves launch request`() {
        val app = ApplicationProvider.getApplicationContext<SeshatApplication>()
        val alice = UserAccount(uid = "alice_uid_123", displayName = "Example User", email = "example@example.com")
        val authFlow = MutableStateFlow<UserAccount?>(alice)
        val cleanupGate = CompletableDeferred<Unit>()
        val handledIds = mutableListOf<Long>()
        var authObserveCount = 0
        var pendingLaunchRequest by mutableStateOf<AppLaunchRequest?>(null)
        val nov = YearMonth.of(2026, 11)
        val container =
            createTestContainer(
                app = app,
                authController = fakeAuthController(),
                prefsFlow = flowOf(DisplayPreferences(themePreference = ThemePreference.LIGHT, dynamicColor = false)),
                authFlow = authFlow,
                clockProvider = FakeClockProvider(today = LocalDate.of(2026, 11, 15)),
                initialTasks =
                    listOf(
                        Task(
                            id = "nov-1",
                            title = "Prior day task",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 11, 12),
                            activeMonth = nov,
                            createdAt = Instant.ofEpochMilli(100L),
                        ),
                    ),
                onObserveAuth = { authObserveCount++ },
                onClearPersistence = { cleanupGate.await() },
            )

        try {
            composeTestRule.setContent {
                SeshatTheme(darkTheme = false, dynamicColor = false) {
                    SeshatAuthenticatedRoot(
                        activity = composeTestRule.activity,
                        container = container,
                        launchRequest = pendingLaunchRequest,
                        onConsumeLaunchRequest = { handledId ->
                            handledIds += handledId
                            if (pendingLaunchRequest?.id == handledId) {
                                pendingLaunchRequest = null
                            }
                        },
                    )
                }
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
            assertEquals("alice_uid_123", container.activeSessionUserId)
            assertEquals(1, authObserveCount)

            // Sign out and pause inside async Firestore persistence cleanup; deliver a fresh reflection tap
            composeTestRule.mainClock.autoAdvance = false
            composeTestRule.runOnUiThread {
                authFlow.value = null
                pendingLaunchRequest = AppLaunchRequest(id = 8L, target = AppLaunchTarget.REFLECTION)
            }
            composeTestRule.mainClock.advanceTimeBy(100L)
            composeTestRule.onNodeWithTag("auth_checking_screen").assertIsDisplayed()
            assertEquals(emptyList<Long>(), handledIds)

            // Account emits non-null before cleanup finishes -> must remain on AuthCheckingScreen
            composeTestRule.runOnUiThread {
                authFlow.value = alice
            }
            composeTestRule.mainClock.advanceTimeBy(100L)
            composeTestRule.onNodeWithTag("auth_checking_screen").assertIsDisplayed()
            assertEquals(null, container.activeSessionUserId)
            assertEquals(emptyList<Long>(), handledIds)

            // Once cleanup finishes, signed-in session mounts and routes the preserved reflection request
            cleanupGate.complete(Unit)
            composeTestRule.mainClock.autoAdvance = true
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("reflection_screen").assertIsDisplayed()
            assertEquals("alice_uid_123", container.activeSessionUserId)
            assertEquals(listOf(8L), handledIds)
            assertEquals(1, authObserveCount)
        } finally {
            cleanupGate.complete(Unit)
        }
    }

    @Test
    fun `successful auto sign-in preserves pending reflection launch request without flashing auth screen`() {
        val app = ApplicationProvider.getApplicationContext<SeshatApplication>()
        val alice = UserAccount(uid = "alice_uid_123", displayName = "Example User", email = "example@example.com")
        val authFlow = MutableStateFlow<UserAccount?>(null)
        val autoSignInGate = CompletableDeferred<Unit>()
        val handledIds = mutableListOf<Long>()
        var authObserveCount = 0
        var pendingLaunchRequest by mutableStateOf<AppLaunchRequest?>(
            AppLaunchRequest(id = 42L, target = AppLaunchTarget.REFLECTION),
        )
        val nov = YearMonth.of(2026, 11)
        val container =
            createTestContainer(
                app = app,
                authController =
                    fakeAuthController(
                        onAttemptAutoSignIn = {
                            autoSignInGate.await()
                            authFlow.value = alice
                            true
                        },
                    ),
                prefsFlow = flowOf(DisplayPreferences(themePreference = ThemePreference.LIGHT, dynamicColor = false)),
                authFlow = authFlow,
                clockProvider = FakeClockProvider(today = LocalDate.of(2026, 11, 15)),
                initialTasks =
                    listOf(
                        Task(
                            id = "nov-1",
                            title = "Prior day task",
                            status = TaskStatus.OPEN,
                            loggedDate = LocalDate.of(2026, 11, 12),
                            activeMonth = nov,
                            createdAt = Instant.ofEpochMilli(100L),
                        ),
                    ),
                onObserveAuth = { authObserveCount++ },
            )

        try {
            composeTestRule.mainClock.autoAdvance = false
            composeTestRule.setContent {
                SeshatTheme(darkTheme = false, dynamicColor = false) {
                    SeshatAuthenticatedRoot(
                        activity = composeTestRule.activity,
                        container = container,
                        launchRequest = pendingLaunchRequest,
                        onConsumeLaunchRequest = { handledId ->
                            handledIds += handledId
                            if (pendingLaunchRequest?.id == handledId) {
                                pendingLaunchRequest = null
                            }
                        },
                    )
                }
            }
            composeTestRule.mainClock.advanceTimeBy(100L)
            composeTestRule.onNodeWithTag("auth_checking_screen").assertIsDisplayed()
            assertEquals(emptyList<Long>(), handledIds)

            autoSignInGate.complete(Unit)
            composeTestRule.mainClock.autoAdvance = true
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("reflection_screen").assertIsDisplayed()
            assertEquals("alice_uid_123", container.activeSessionUserId)
            assertEquals(listOf(42L), handledIds)
            assertEquals(1, authObserveCount)
        } finally {
            autoSignInGate.complete(Unit)
        }
    }

    @Test
    fun `signed-out state discards pending reflection launch request so later sign-in lands on Journal`() {
        val app = ApplicationProvider.getApplicationContext<SeshatApplication>()
        val authFlow = MutableStateFlow<UserAccount?>(null)
        val handledIds = mutableListOf<Long>()
        val authController =
            fakeAuthController(
                onAttemptAutoSignIn = { false },
                onSignInInteractively = {
                    authFlow.value =
                        UserAccount(
                            uid = "alice_uid_123",
                            displayName = "Example User",
                            email = "example@example.com",
                        )
                    SignInOutcome.SUCCESS
                },
            )
        val container =
            createTestContainer(
                app = app,
                authController = authController,
                prefsFlow = flowOf(DisplayPreferences(themePreference = ThemePreference.LIGHT, dynamicColor = false)),
                authFlow = authFlow,
            )

        composeTestRule.setContent {
            SeshatTheme(darkTheme = false, dynamicColor = false) {
                SeshatAuthenticatedRoot(
                    activity = composeTestRule.activity,
                    container = container,
                    launchRequest = AppLaunchRequest(id = 1L, target = AppLaunchTarget.REFLECTION),
                    onConsumeLaunchRequest = { handledIds += it },
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("auth_screen").assertIsDisplayed()
        assertEquals(listOf(1L), handledIds)

        composeTestRule.onNodeWithTag("auth_google_sign_in_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("feed_screen").assertIsDisplayed()
    }

    @Test
    fun `MainActivity persists launch request counter across recreation so warm reflection taps get fresh ids`() {
        val app = ApplicationProvider.getApplicationContext<SeshatApplication>()
        val nov = YearMonth.of(2026, 11)
        val alice = UserAccount(uid = "alice_uid_123", displayName = "Example User", email = "example@example.com")
        val authFlow = MutableStateFlow<UserAccount?>(alice)
        val originalContainer = app.container
        app.container =
            SeshatContainer(
                context = app,
                overrides =
                    SeshatContainerOverrides(
                        clockProvider = FakeClockProvider(today = LocalDate.of(2026, 11, 15)),
                        authController = fakeAuthController(),
                        preferencesRepository =
                            object : JournalPreferencesRepository {
                                override fun observeDisplayPreferences(): Flow<DisplayPreferences> =
                                    flowOf(DisplayPreferences(themePreference = ThemePreference.LIGHT))

                                override suspend fun setThemePreference(preference: ThemePreference) = Unit

                                override suspend fun setDynamicColor(enabled: Boolean) = Unit
                            },
                        authSessionRepository =
                            object : AuthSessionRepository {
                                override fun observeSignedInAccount(): Flow<UserAccount?> = authFlow

                                override fun currentAccount(): UserAccount? = authFlow.value
                            },
                        connectivityRepository =
                            object : ConnectivityRepository {
                                override fun observeIsOffline(): Flow<Boolean> = flowOf(false)

                                override fun isCurrentlyOffline(): Boolean = false
                            },
                        taskRepositoryFactory = {
                            FakeTaskRepository(
                                initialMonth = nov,
                                initialTasks =
                                    listOf(
                                        Task(
                                            id = "nov-1",
                                            title = "Review notes",
                                            status = TaskStatus.OPEN,
                                            loggedDate = LocalDate.of(2026, 11, 10),
                                            activeMonth = nov,
                                            createdAt = Instant.ofEpochMilli(100L),
                                        ),
                                    ),
                            )
                        },
                        rolloverDraftRepositoryFactory = { FakeRolloverDraftRepository() },
                        quickCaptureDraftRepositoryFactory = { FakeQuickCaptureDraftRepository() },
                    ),
            )

        try {
            val reflectionIntent =
                Intent(app, MainActivity::class.java).apply {
                    putExtra(AppLaunchTarget.EXTRA_KEY, AppLaunchTarget.REFLECTION.wireValue)
                }
            val controller = Robolectric.buildActivity(MainActivity::class.java, reflectionIntent).setup()
            assertEquals(1L, controller.get().nextLaunchRequestId)
            assertEquals(AppLaunchRequest(1L, AppLaunchTarget.REFLECTION), controller.get().pendingLaunchRequest)

            // Recreating before consumption preserves the unconsumed cold-start request
            controller.recreate()
            assertEquals(AppLaunchRequest(1L, AppLaunchTarget.REFLECTION), controller.get().pendingLaunchRequest)
            assertEquals(1L, controller.get().nextLaunchRequestId)

            // Consuming request 1L clears pendingLaunchRequest; recreating keeps it null and counter at 1L
            controller.get().consumeLaunchRequest(1L)
            assertNull(controller.get().pendingLaunchRequest)
            controller.recreate()
            assertNull(controller.get().pendingLaunchRequest)
            assertEquals(1L, controller.get().nextLaunchRequestId)

            // Warm reflection widget tap after recreation must receive a strictly newer request id (> 1L)
            controller.newIntent(reflectionIntent)
            val warmRequest = controller.get().pendingLaunchRequest
            assertNotNull(warmRequest)
            assertEquals(2L, warmRequest?.id)
            assertEquals(AppLaunchTarget.REFLECTION, warmRequest?.target)

            // Subsequent normal Journal launch clears any pending reflection request
            val journalIntent =
                Intent(app, MainActivity::class.java).apply {
                    putExtra(AppLaunchTarget.EXTRA_KEY, AppLaunchTarget.JOURNAL.wireValue)
                }
            controller.newIntent(journalIntent)
            assertNull(controller.get().pendingLaunchRequest)
            controller.destroy()
        } finally {
            app.container = originalContainer
        }
    }

    private fun createTestContainer(
        app: SeshatApplication,
        authController: GoogleCredentialAuthController,
        prefsFlow: Flow<DisplayPreferences>,
        authFlow: MutableStateFlow<UserAccount?>,
        clockProvider: FakeClockProvider = FakeClockProvider(today = LocalDate.of(2026, 11, 15)),
        initialTasks: List<Task> = emptyList(),
        onObserveAuth: () -> Unit = {},
        onClearPersistence: suspend () -> Unit = {},
    ): SeshatContainer =
        SeshatContainer(
            context = app,
            overrides =
                SeshatContainerOverrides(
                    clockProvider = clockProvider,
                    authController = authController,
                    preferencesRepository =
                        object : JournalPreferencesRepository {
                            override fun observeDisplayPreferences(): Flow<DisplayPreferences> = prefsFlow

                            override suspend fun setThemePreference(preference: ThemePreference) = Unit

                            override suspend fun setDynamicColor(enabled: Boolean) = Unit
                        },
                    authSessionRepository =
                        object : AuthSessionRepository {
                            override fun observeSignedInAccount(): Flow<UserAccount?> =
                                authFlow.onStart { onObserveAuth() }

                            override fun currentAccount(): UserAccount? = authFlow.value
                        },
                    connectivityRepository =
                        object : ConnectivityRepository {
                            override fun observeIsOffline(): Flow<Boolean> = flowOf(false)

                            override fun isCurrentlyOffline(): Boolean = false
                        },
                    taskRepositoryFactory = {
                        FakeTaskRepository(
                            initialMonth = YearMonth.of(2026, 11),
                            initialTasks = initialTasks,
                        )
                    },
                    rolloverDraftRepositoryFactory = { FakeRolloverDraftRepository() },
                    quickCaptureDraftRepositoryFactory = { FakeQuickCaptureDraftRepository() },
                    firestoreManager =
                        object : FirestoreInstanceManager {
                            override fun getOrCreate(): FirebaseFirestore =
                                error("Unexpected Firestore creation in fake MainActivity test")

                            override suspend fun clearPersistence() = onClearPersistence()
                        },
                ),
        )

    private fun fakeAuthController(
        onAttemptAutoSignIn: suspend () -> Boolean = { false },
        onSignInInteractively: suspend () -> SignInOutcome = { SignInOutcome.CANCELLED },
    ): GoogleCredentialAuthController =
        object : GoogleCredentialAuthController() {
            override suspend fun attemptAutoSignIn(context: Context): Boolean = onAttemptAutoSignIn()

            override suspend fun signInInteractively(activity: Activity): SignInOutcome = onSignInInteractively()

            override suspend fun signOut(context: Context) = Unit

            override suspend fun deleteAccount(
                activity: Activity,
                taskRepository: TaskRepository,
                isOffline: () -> Boolean,
                onAccountDeleted: () -> Unit,
            ): AccountDeletionOutcome = AccountDeletionOutcome.SUCCESS
        }
}
