package net.neoturbine.seshat.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.MainActivity
import net.neoturbine.seshat.R
import net.neoturbine.seshat.app.AppLaunchIntentContract
import net.neoturbine.seshat.app.SeshatApplication
import net.neoturbine.seshat.app.SeshatContainer
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.testutil.FakeAuthSessionRepository
import net.neoturbine.seshat.testutil.FakeClockProvider
import net.neoturbine.seshat.testutil.FakeConnectivityRepository
import net.neoturbine.seshat.testutil.FakeTaskRepository
import net.neoturbine.seshat.testutil.createTestSeshatContainer
import net.neoturbine.seshat.testutil.testTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(application = SeshatApplication::class)
class ReflectionWidgetLifecycleRobolectricTest {
    private val alice =
        UserAccount(uid = "alice_uid_123", displayName = "Example User", email = "example@example.com")

    private lateinit var app: SeshatApplication
    private lateinit var context: Context
    private lateinit var authRepo: FakeAuthSessionRepository
    private lateinit var connectivityRepo: FakeConnectivityRepository
    private lateinit var taskRepository: FakeTaskRepository

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        authRepo = FakeAuthSessionRepository(alice)
        connectivityRepo = FakeConnectivityRepository(initialOffline = false)
        taskRepository = FakeTaskRepository(YearMonth.of(2026, 11))
        app.container = createContainer()
        val config =
            Configuration
                .Builder()
                .setExecutor(SynchronousExecutor())
                .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
    }

    private fun createContainer(widgetSurface: ReflectionWidgetSurface? = null): SeshatContainer =
        createTestSeshatContainer(
            context = context,
            clockProvider = FakeClockProvider(today = LocalDate.of(2026, 11, 15)),
            authSessionRepository = authRepo,
            connectivityRepository = connectivityRepo,
            taskRepositoryFactory = { taskRepository },
            widgetSurface = widgetSurface,
            widgetWorkScheduler = null,
        )

    @Test
    fun `default WorkerFactory refreshes widget, retries up to cap, and fails without provider`() =
        runTest {
            taskRepository.createTask(
                testTask(id = "t-1", title = "Private task", loggedDate = LocalDate.of(2026, 11, 1)),
            )
            val surface = RecordingSurface(installed = true)
            app.container = createContainer(widgetSurface = surface)

            val successWorker = TestListenableWorkerBuilder<ReflectionWidgetRefreshWorker>(context).build()
            assertEquals(ListenableWorker.Result.success(), successWorker.doWork())
            assertEquals(listOf(ReflectionWidgetState.DAILY_PENDING), surface.renders)

            // Offline refresh invalidates stale state to UNAVAILABLE and retries with backoff
            connectivityRepo.setOffline(true)
            val offlineWorker =
                TestListenableWorkerBuilder<ReflectionWidgetRefreshWorker>(context)
                    .setRunAttemptCount(0)
                    .build()
            assertEquals(ListenableWorker.Result.retry(), offlineWorker.doWork())
            assertEquals(ReflectionWidgetState.UNAVAILABLE, surface.renders.last())

            // Server fetch failure triggers retry up to MAX_RETRY_ATTEMPTS then failure
            connectivityRepo.setOffline(false)
            taskRepository.failNext(FakeTaskRepository.Op.SERVER_REFLECTION_SNAPSHOT)
            val retryWorker =
                TestListenableWorkerBuilder<ReflectionWidgetRefreshWorker>(context)
                    .setRunAttemptCount(0)
                    .build()
            assertEquals(ListenableWorker.Result.retry(), retryWorker.doWork())
            assertEquals(ReflectionWidgetState.UNAVAILABLE, surface.renders.last())

            taskRepository.failNext(FakeTaskRepository.Op.SERVER_REFLECTION_SNAPSHOT)
            val exhaustedWorker =
                TestListenableWorkerBuilder<ReflectionWidgetRefreshWorker>(context)
                    .setRunAttemptCount(ReflectionWidgetRefreshWorker.MAX_RETRY_ATTEMPTS)
                    .build()
            assertEquals(ListenableWorker.Result.failure(), exhaustedWorker.doWork())

            // Non-provider applicationContext fails safely without throwing
            val plainContext =
                mock(Context::class.java).also { ctx ->
                    `when`(ctx.applicationContext).thenReturn(ctx)
                }
            val missingProviderWorker =
                TestListenableWorkerBuilder<ReflectionWidgetRefreshWorker>(plainContext).build()
            assertEquals(ListenableWorker.Result.failure(), missingProviderWorker.doWork())
        }

    @Test
    fun `provider lifecycle schedules connected work only when signed in and cancels on sign-out and removal`() {
        val workManager = WorkManager.getInstance(context)
        val provider = ReflectionStatusWidgetProvider()
        val appWidgetManager = AppWidgetManager.getInstance(context)
        val shadowManager = shadowOf(appWidgetManager)

        // Signed out: creating widgets renders SIGNED_OUT and schedules ZERO WorkManager work
        authRepo.setAccount(null)
        val widgetIds =
            shadowManager.createWidgets(
                ReflectionStatusWidgetProvider::class.java,
                R.layout.widget_reflection_status,
                2,
            )
        assertEquals(
            context.getString(R.string.widget_status_signed_out_title),
            shadowManager
                .getViewFor(widgetIds.first())
                .findViewById<TextView>(R.id.widget_title)
                .text
                .toString(),
        )
        assertTrue(
            workManager
                .getWorkInfosForUniqueWork(WorkManagerReflectionWidgetScheduler.PERIODIC_WORK_NAME)
                .get()
                .isEmpty(),
        )
        assertTrue(
            workManager
                .getWorkInfosForUniqueWork(WorkManagerReflectionWidgetScheduler.IMMEDIATE_WORK_NAME)
                .get()
                .isEmpty(),
        )

        // Signed in: update & restore enqueue periodic and immediate work BOTH with NetworkType.CONNECTED
        authRepo.setAccount(alice)
        provider.onUpdate(context, appWidgetManager, widgetIds)
        provider.onRestored(context, intArrayOf(100, 101), widgetIds)

        val periodicInfos =
            workManager
                .getWorkInfosForUniqueWork(WorkManagerReflectionWidgetScheduler.PERIODIC_WORK_NAME)
                .get()
        val immediateInfos =
            workManager
                .getWorkInfosForUniqueWork(WorkManagerReflectionWidgetScheduler.IMMEDIATE_WORK_NAME)
                .get()
        assertTrue(periodicInfos.any { !it.state.isFinished })
        assertTrue(immediateInfos.isNotEmpty())
        assertTrue(periodicInfos.all { it.constraints.requiredNetworkType == NetworkType.CONNECTED })
        assertTrue(immediateInfos.all { it.constraints.requiredNetworkType == NetworkType.CONNECTED })

        // Signing out with widgets installed renders SIGNED_OUT and cancels both periodic and immediate work
        authRepo.setAccount(null)
        app.container.reflectionWidgetCoordinator.onAuthTransition(null)
        assertTrue(
            workManager
                .getWorkInfosForUniqueWork(WorkManagerReflectionWidgetScheduler.PERIODIC_WORK_NAME)
                .get()
                .all { it.state == WorkInfo.State.CANCELLED || it.state.isFinished },
        )
        assertTrue(
            workManager
                .getWorkInfosForUniqueWork(WorkManagerReflectionWidgetScheduler.IMMEDIATE_WORK_NAME)
                .get()
                .all { it.state == WorkInfo.State.CANCELLED || it.state.isFinished },
        )

        // Re-scheduling when signed back in, then removing the last widget cancels all work
        authRepo.setAccount(alice)
        provider.onUpdate(context, appWidgetManager, widgetIds)
        provider.onDisabled(context)
        assertTrue(
            workManager
                .getWorkInfosForUniqueWork(WorkManagerReflectionWidgetScheduler.PERIODIC_WORK_NAME)
                .get()
                .all { it.state == WorkInfo.State.CANCELLED || it.state.isFinished },
        )
        assertTrue(
            workManager
                .getWorkInfosForUniqueWork(WorkManagerReflectionWidgetScheduler.IMMEDIATE_WORK_NAME)
                .get()
                .all { it.state == WorkInfo.State.CANCELLED || it.state.isFinished },
        )
    }

    @Test
    fun `AppLaunchIntentContract creates, parses, and ignores Recents history launch intents`() {
        assertFalse(AppLaunchIntentContract.isReflectionLaunch(null))
        assertFalse(AppLaunchIntentContract.isReflectionLaunch(Intent()))
        assertFalse(
            AppLaunchIntentContract.isReflectionLaunch(
                Intent().putExtra("net.neoturbine.seshat.extra.LAUNCH_TARGET", "unknown_destination"),
            ),
        )

        val reflectionIntent = AppLaunchIntentContract.createLaunchIntent(context, openReflection = true)
        assertTrue(AppLaunchIntentContract.isReflectionLaunch(reflectionIntent))
        assertEquals(ComponentName(context, MainActivity::class.java), reflectionIntent.component)
        assertTrue((reflectionIntent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0)

        val recentsIntent =
            Intent(reflectionIntent).apply {
                addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
            }
        assertFalse(AppLaunchIntentContract.isReflectionLaunch(recentsIntent))

        val journalIntent = AppLaunchIntentContract.createLaunchIntent(context, openReflection = false)
        assertFalse(AppLaunchIntentContract.isReflectionLaunch(journalIntent))
        assertEquals(Intent.ACTION_MAIN, journalIntent.action)
        assertTrue((journalIntent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0)

        val journalPending = AppLaunchIntentContract.createLaunchPendingIntent(context, openReflection = false)
        val reflectionPending = AppLaunchIntentContract.createLaunchPendingIntent(context, openReflection = true)
        val shadowJournal = shadowOf(journalPending)
        val shadowReflection = shadowOf(reflectionPending)
        assertTrue(shadowJournal.isActivity)
        assertTrue(shadowReflection.isActivity)
        assertNotEquals(shadowJournal.requestCode, shadowReflection.requestCode)
        assertEquals(ComponentName(context, MainActivity::class.java), shadowReflection.savedIntent.component)
        assertTrue(AppLaunchIntentContract.isReflectionLaunch(shadowReflection.savedIntent))
        assertFalse(AppLaunchIntentContract.isReflectionLaunch(shadowJournal.savedIntent))
    }

    @Test
    fun `surface renders all installed widgets and launches MainActivity via AppLaunchIntentContract`() {
        val appWidgetManager = AppWidgetManager.getInstance(context)
        val shadowManager = shadowOf(appWidgetManager)
        val widgetIds =
            shadowManager.createWidgets(
                ReflectionStatusWidgetProvider::class.java,
                R.layout.widget_reflection_status,
                2,
            )
        assertEquals(2, widgetIds.size)

        val surface =
            AndroidReflectionWidgetSurface(
                context = context,
                createLaunchPendingIntent = { openReflection ->
                    AppLaunchIntentContract.createLaunchPendingIntent(context, openReflection)
                },
            )
        assertTrue(surface.hasInstalledWidgets())
        assertTrue(surface.renderIfInstalled(ReflectionWidgetState.MONTHLY_PENDING))

        for (id in widgetIds) {
            val view = shadowManager.getViewFor(id)
            assertNotNull(view)
            val title = view.findViewById<TextView>(R.id.widget_title)
            val subtitle = view.findViewById<TextView>(R.id.widget_subtitle)
            assertEquals(context.getString(R.string.widget_status_monthly_title), title.text.toString())
            assertEquals(context.getString(R.string.widget_status_monthly_subtitle), subtitle.text.toString())
        }

        val monthlyView = shadowManager.getViewFor(widgetIds.first())
        assertEquals(
            "Seshat. Monthly reflection ready to review. Open Monthly Reflection.",
            monthlyView.contentDescription.toString(),
        )
        monthlyView.performClick()
        val monthlyLaunched = shadowOf(app).nextStartedActivity
        assertNotNull(monthlyLaunched)
        assertTrue(AppLaunchIntentContract.isReflectionLaunch(monthlyLaunched))

        assertTrue(surface.renderIfInstalled(ReflectionWidgetState.DAILY_PENDING))
        val dailyView = shadowManager.getViewFor(widgetIds.first())
        assertEquals("Seshat. Daily reflection ready. Open Daily Reflection.", dailyView.contentDescription.toString())
        dailyView.performClick()
        val dailyLaunched = shadowOf(app).nextStartedActivity
        assertNotNull(dailyLaunched)
        assertTrue(AppLaunchIntentContract.isReflectionLaunch(dailyLaunched))

        assertTrue(surface.renderIfInstalled(ReflectionWidgetState.CLEAR))
        val clearView = shadowManager.getViewFor(widgetIds.first())
        clearView.performClick()
        val clearLaunched = shadowOf(app).nextStartedActivity
        assertNotNull(clearLaunched)
        assertFalse(AppLaunchIntentContract.isReflectionLaunch(clearLaunched))

        // Verify RemoteViews applies cleanly to a real ViewGroup without crashing
        val pendingIntent = AppLaunchIntentContract.createLaunchPendingIntent(context, openReflection = false)
        val remoteViews =
            ReflectionWidgetRenderer.buildRemoteViews(
                context = context,
                state = ReflectionWidgetState.DAILY_PENDING,
                launchPendingIntent = pendingIntent,
            )
        val inflated = remoteViews.apply(context, FrameLayout(context))
        assertEquals(
            context.getString(R.string.widget_status_daily_title),
            inflated.findViewById<TextView>(R.id.widget_title).text.toString(),
        )
    }

    private class RecordingSurface(
        private val installed: Boolean,
    ) : ReflectionWidgetSurface {
        val renders = mutableListOf<ReflectionWidgetState>()

        override fun hasInstalledWidgets(): Boolean = installed

        override fun renderIfInstalled(state: ReflectionWidgetState): Boolean {
            if (!installed) return false
            renders += state
            return true
        }

        override fun renderForIds(
            appWidgetIds: IntArray,
            state: ReflectionWidgetState,
        ) {
            renders += state
        }
    }
}
