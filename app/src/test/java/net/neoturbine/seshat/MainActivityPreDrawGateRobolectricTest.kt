package net.neoturbine.seshat

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.View
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import net.neoturbine.seshat.app.AccountDeletionOutcome
import net.neoturbine.seshat.app.DefaultSeshatAuthActions
import net.neoturbine.seshat.app.SeshatApplication
import net.neoturbine.seshat.app.SeshatAuthActions
import net.neoturbine.seshat.app.SeshatContainer
import net.neoturbine.seshat.app.SeshatContainerOverrides
import net.neoturbine.seshat.data.repository.SilentSignInSuppressionStore
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.domain.port.JournalPreferencesRepository
import net.neoturbine.seshat.domain.port.TaskRepository
import net.neoturbine.seshat.testutil.FakeQuickCaptureDraftRepository
import net.neoturbine.seshat.testutil.FakeRolloverDraftRepository
import net.neoturbine.seshat.testutil.FakeTaskRepository
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class MainActivityPreDrawGateRobolectricTest {
    @Before
    fun setUp() {
        // Use a realistic 16ms vsync delay so ViewRootImpl re-traversals while OnPreDrawListener
        // returns false advance frame-by-frame instead of spinning at 0ms during looper idle.
        @Suppress("DEPRECATION")
        ShadowChoreographer.setPostFrameCallbackDelay(16)
    }

    @After
    fun resetApplication() {
        ShadowChoreographer.reset()
        val app = ApplicationProvider.getApplicationContext<SeshatApplication>()
        app.authActions = DefaultSeshatAuthActions
        app.container = SeshatContainer(app)
    }

    @Test
    fun `pre-draw gate holds first frame until DisplayPreferences emit and then releases`() {
        val app = ApplicationProvider.getApplicationContext<SeshatApplication>()
        val prefsFlow = MutableSharedFlow<DisplayPreferences>(replay = 1)
        app.container = createTestContainer(app, prefsFlow = prefsFlow)
        app.authActions = noopAuthActions()

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val contentView = controller.get().findViewById<View>(android.R.id.content)
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32L))

            // ViewTreeObserver.dispatchOnPreDraw() returns true when a listener cancels drawing (gate held).
            assertTrue(contentView.viewTreeObserver.dispatchOnPreDraw())

            prefsFlow.tryEmit(DisplayPreferences(themePreference = ThemePreference.DARK, dynamicColor = false))
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(64L))

            assertFalse(contentView.viewTreeObserver.dispatchOnPreDraw())
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `pre-draw gate opens after timeout fallback when preferences stall and cleans up on destroy`() {
        val app = ApplicationProvider.getApplicationContext<SeshatApplication>()
        val stalledPrefsFlow = MutableSharedFlow<DisplayPreferences>(replay = 1)
        app.container = createTestContainer(app, prefsFlow = stalledPrefsFlow)
        app.authActions = noopAuthActions()

        val timeoutController = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val contentView = timeoutController.get().findViewById<View>(android.R.id.content)
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32L))
            assertTrue(contentView.viewTreeObserver.dispatchOnPreDraw())

            Shadows
                .shadowOf(Looper.getMainLooper())
                .idleFor(Duration.ofMillis(MainActivity.PRE_DRAW_TIMEOUT_MILLIS + 100L))

            assertFalse(contentView.viewTreeObserver.dispatchOnPreDraw())
        } finally {
            timeoutController.pause().stop().destroy()
        }

        val destroyController = Robolectric.buildActivity(MainActivity::class.java).setup()
        val contentView = destroyController.get().findViewById<View>(android.R.id.content)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32L))
        assertTrue(contentView.viewTreeObserver.dispatchOnPreDraw())

        destroyController.pause().stop().destroy()
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32L))
        assertFalse(contentView.viewTreeObserver.dispatchOnPreDraw())
    }

    private fun createTestContainer(
        app: SeshatApplication,
        prefsFlow: Flow<DisplayPreferences>,
    ): SeshatContainer {
        val authFlow = MutableStateFlow<UserAccount?>(null)
        return SeshatContainer(
            context = app,
            overrides =
                SeshatContainerOverrides(
                    preferencesRepository =
                        object : JournalPreferencesRepository {
                            override fun observeDisplayPreferences(): Flow<DisplayPreferences> = prefsFlow

                            override suspend fun setThemePreference(preference: ThemePreference) = Unit

                            override suspend fun setDynamicColor(enabled: Boolean) = Unit
                        },
                    silentSignInSuppressionStore =
                        object : SilentSignInSuppressionStore {
                            override suspend fun isSilentSignInSuppressed(): Boolean = true

                            override suspend fun setSilentSignInSuppressed(suppressed: Boolean) = Unit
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
                    taskRepositoryFactory = { FakeTaskRepository(YearMonth.of(2026, 11)) },
                    rolloverDraftRepositoryFactory = { FakeRolloverDraftRepository() },
                    quickCaptureDraftRepositoryFactory = { FakeQuickCaptureDraftRepository() },
                    clearFirestorePersistence = {},
                ),
        )
    }

    private fun noopAuthActions(): SeshatAuthActions =
        object : SeshatAuthActions {
            override suspend fun attemptAutoSignIn(
                context: Context,
                suppressionStore: SilentSignInSuppressionStore,
            ): Boolean = false

            override suspend fun signInInteractively(
                activity: Activity,
                suppressionStore: SilentSignInSuppressionStore,
                onSuccess: () -> Unit,
                onCancelled: () -> Unit,
                onError: (String) -> Unit,
            ) = Unit

            override suspend fun signOut(
                context: Context,
                suppressionStore: SilentSignInSuppressionStore,
            ) = Unit

            override suspend fun deleteAccount(
                activity: Activity,
                taskRepository: TaskRepository,
                isOffline: () -> Boolean,
                suppressionStore: SilentSignInSuppressionStore,
                onAccountDeleted: () -> Unit,
            ): AccountDeletionOutcome = AccountDeletionOutcome.SUCCESS
        }
}
