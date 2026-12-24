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
import androidx.work.workDataOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.MainActivity
import net.neoturbine.seshat.R
import net.neoturbine.seshat.app.SeshatApplication
import net.neoturbine.seshat.app.SeshatContainer
import net.neoturbine.seshat.app.SeshatContainerOverrides
import net.neoturbine.seshat.app.SeshatWorkerFactory
import net.neoturbine.seshat.domain.model.AppLaunchTarget
import net.neoturbine.seshat.domain.model.Task
import net.neoturbine.seshat.domain.model.TaskStatus
import net.neoturbine.seshat.domain.model.UserAccount
import net.neoturbine.seshat.domain.port.AuthSessionRepository
import net.neoturbine.seshat.domain.port.ConnectivityRepository
import net.neoturbine.seshat.testutil.FakeClockProvider
import net.neoturbine.seshat.testutil.FakeTaskRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = SeshatApplication::class)
class ReflectionWidgetLifecycleRobolectricTest {
    private lateinit var app: SeshatApplication
    private lateinit var context: Context
    private lateinit var signedInAccountFlow: MutableStateFlow<UserAccount?>

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        signedInAccountFlow =
            MutableStateFlow(
                UserAccount(uid = "alice_uid_123", displayName = "Example User", email = "example@example.com"),
            )
        val offlineFlow = MutableStateFlow(false)
        app.container =
            SeshatContainer(
                context = context,
                overrides =
                    SeshatContainerOverrides(
                        authSessionRepository =
                            object : AuthSessionRepository {
                                override fun observeSignedInAccount(): Flow<UserAccount?> = signedInAccountFlow

                                override fun currentAccount(): UserAccount? = signedInAccountFlow.value
                            },
                        connectivityRepository =
                            object : ConnectivityRepository {
                                override fun observeIsOffline(): Flow<Boolean> = offlineFlow

                                override fun isCurrentlyOffline(): Boolean = offlineFlow.value
                            },
                        taskRepositoryFactory = { FakeTaskRepository(YearMonth.of(2026, 11)) },
                    ),
            )
        val config =
            Configuration
                .Builder()
                .setExecutor(SynchronousExecutor())
                .setWorkerFactory(SeshatWorkerFactory(app.container))
                .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
    }

    @Test
    fun `worker created by SeshatWorkerFactory refreshes widget and respects retry cap`() =
        runTest {
            val offline = MutableStateFlow(false)
            val account =
                MutableStateFlow<UserAccount?>(
                    UserAccount(uid = "alice_uid_123", displayName = "Example User", email = "example@example.com"),
                )
            val taskRepository =
                FakeTaskRepository(
                    initialMonth = YearMonth.of(2026, 11),
                    initialTasks =
                        listOf(
                            Task(
                                id = "t-1",
                                title = "Private task",
                                status = TaskStatus.OPEN,
                                loggedDate = LocalDate.of(2026, 11, 1),
                                activeMonth = YearMonth.of(2026, 11),
                                createdAt = Instant.ofEpochMilli(100L),
                            ),
                        ),
                )
            val surface = RecordingSurface(installed = true)
            val container =
                SeshatContainer(
                    context = context,
                    overrides =
                        SeshatContainerOverrides(
                            clockProvider = FakeClockProvider(today = LocalDate.of(2026, 11, 15)),
                            authSessionRepository =
                                object : AuthSessionRepository {
                                    override fun observeSignedInAccount(): Flow<UserAccount?> = account

                                    override fun currentAccount(): UserAccount? = account.value
                                },
                            connectivityRepository =
                                object : ConnectivityRepository {
                                    override fun observeIsOffline(): Flow<Boolean> = offline

                                    override fun isCurrentlyOffline(): Boolean = offline.value
                                },
                            taskRepositoryFactory = { taskRepository },
                            widgetSurface = surface,
                        ),
                )
            val factory = SeshatWorkerFactory(container)

            val successWorker =
                TestListenableWorkerBuilder<ReflectionWidgetRefreshWorker>(context)
                    .setWorkerFactory(factory)
                    .build()
            assertEquals(ListenableWorker.Result.success(), successWorker.doWork())
            assertEquals(listOf(ReflectionWidgetState.DAILY_PENDING), surface.renders)

            // Immediate refresh offline invalidates stale state to UNAVAILABLE and retries with backoff
            offline.value = true
            val immediateOfflineWorker =
                TestListenableWorkerBuilder<ReflectionWidgetRefreshWorker>(context)
                    .setWorkerFactory(factory)
                    .setRunAttemptCount(0)
                    .build()
            assertEquals(ListenableWorker.Result.retry(), immediateOfflineWorker.doWork())
            assertEquals(ReflectionWidgetState.UNAVAILABLE, surface.renders.last())

            // Periodic refresh offline invalidates stale state, enqueues connected reconnect work, and succeeds
            val periodicOfflineWorker =
                TestListenableWorkerBuilder<ReflectionWidgetRefreshWorker>(context)
                    .setWorkerFactory(factory)
                    .setInputData(workDataOf(ReflectionWidgetRefreshWorker.KEY_IS_PERIODIC to true))
                    .setRunAttemptCount(0)
                    .build()
            assertEquals(ListenableWorker.Result.success(), periodicOfflineWorker.doWork())
            assertEquals(ReflectionWidgetState.UNAVAILABLE, surface.renders.last())
            val reconnectWork =
                WorkManager
                    .getInstance(context)
                    .getWorkInfosForUniqueWork(WorkManagerReflectionWidgetScheduler.IMMEDIATE_WORK_NAME)
                    .get()
            assertTrue(reconnectWork.any { it.constraints.requiredNetworkType == NetworkType.CONNECTED })

            // Server fetch failure triggers retry up to MAX_RETRY_ATTEMPTS then failure
            offline.value = false
            taskRepository.failNextServerReflectionSnapshot = true
            val retryWorker =
                TestListenableWorkerBuilder<ReflectionWidgetRefreshWorker>(context)
                    .setWorkerFactory(factory)
                    .setRunAttemptCount(0)
                    .build()
            assertEquals(ListenableWorker.Result.retry(), retryWorker.doWork())
            assertEquals(ReflectionWidgetState.UNAVAILABLE, surface.renders.last())

            taskRepository.failNextServerReflectionSnapshot = true
            val exhaustedWorker =
                TestListenableWorkerBuilder<ReflectionWidgetRefreshWorker>(context)
                    .setWorkerFactory(factory)
                    .setRunAttemptCount(ReflectionWidgetRefreshWorker.MAX_RETRY_ATTEMPTS)
                    .build()
            assertEquals(ListenableWorker.Result.failure(), exhaustedWorker.doWork())
        }

    @Test
    fun `provider lifecycle schedules WorkManager only while widgets exist and refreshes after restore`() {
        val workManager = WorkManager.getInstance(context)
        val provider = ReflectionStatusWidgetProvider()
        val appWidgetManager = AppWidgetManager.getInstance(context)
        val widgetIds =
            shadowOf(appWidgetManager)
                .createWidgets(ReflectionStatusWidgetProvider::class.java, R.layout.widget_reflection_status, 2)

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
        assertTrue(periodicInfos.all { it.constraints.requiredNetworkType == NetworkType.NOT_REQUIRED })
        assertTrue(immediateInfos.all { it.constraints.requiredNetworkType == NetworkType.CONNECTED })

        // Multiple widgets updated and restored after restart
        provider.onUpdate(context, appWidgetManager, widgetIds)
        provider.onRestored(context, intArrayOf(100, 101), widgetIds)

        // Removing the last widget cancels both periodic and immediate work
        provider.onDisabled(context)
        val cancelledPeriodic =
            workManager
                .getWorkInfosForUniqueWork(WorkManagerReflectionWidgetScheduler.PERIODIC_WORK_NAME)
                .get()
        val cancelledImmediate =
            workManager
                .getWorkInfosForUniqueWork(WorkManagerReflectionWidgetScheduler.IMMEDIATE_WORK_NAME)
                .get()
        assertTrue(cancelledPeriodic.all { it.state == WorkInfo.State.CANCELLED || it.state.isFinished })
        assertTrue(cancelledImmediate.all { it.state == WorkInfo.State.CANCELLED || it.state.isFinished })
    }

    @Test
    fun `surface renders all installed widgets with explicit immutable launch intent`() {
        val appWidgetManager = AppWidgetManager.getInstance(context)
        val shadowManager = shadowOf(appWidgetManager)
        val widgetIds =
            shadowManager.createWidgets(
                ReflectionStatusWidgetProvider::class.java,
                R.layout.widget_reflection_status,
                2,
            )
        assertEquals(2, widgetIds.size)

        val surface = AndroidReflectionWidgetSurface(context, MainActivity::class.java)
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

        // Verify explicit immutable PendingIntent targets MainActivity
        val pendingIntent = ReflectionWidgetRenderer.createLaunchPendingIntent(context, MainActivity::class.java)
        val shadowPendingIntent = shadowOf(pendingIntent)
        assertTrue(shadowPendingIntent.isActivity)
        assertEquals(
            ComponentName(context, MainActivity::class.java),
            shadowPendingIntent.savedIntent.component,
        )

        // Verify RemoteViews applies cleanly to a real ViewGroup without crashing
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

    @Test
    fun `pending reflection widget states build reflection launch intents and updated accessibility descriptions`() {
        assertEquals(AppLaunchTarget.REFLECTION, ReflectionWidgetState.MONTHLY_PENDING.toLaunchTarget())
        assertEquals(AppLaunchTarget.REFLECTION, ReflectionWidgetState.DAILY_PENDING.toLaunchTarget())
        assertEquals(AppLaunchTarget.JOURNAL, ReflectionWidgetState.CLEAR.toLaunchTarget())
        assertEquals(AppLaunchTarget.JOURNAL, ReflectionWidgetState.SIGNED_OUT.toLaunchTarget())
        assertEquals(AppLaunchTarget.JOURNAL, ReflectionWidgetState.UNAVAILABLE.toLaunchTarget())

        val journalPendingIntent =
            ReflectionWidgetRenderer.createLaunchPendingIntent(
                context = context,
                launchActivityClass = MainActivity::class.java,
                target = AppLaunchTarget.JOURNAL,
            )
        val reflectionPendingIntent =
            ReflectionWidgetRenderer.createLaunchPendingIntent(
                context = context,
                launchActivityClass = MainActivity::class.java,
                target = AppLaunchTarget.REFLECTION,
            )

        val shadowJournal = shadowOf(journalPendingIntent)
        val shadowReflection = shadowOf(reflectionPendingIntent)
        assertTrue(shadowReflection.isActivity)
        assertNotEquals(shadowJournal.requestCode, shadowReflection.requestCode)
        assertEquals(
            ComponentName(context, MainActivity::class.java),
            shadowReflection.savedIntent.component,
        )
        assertEquals(
            AppLaunchTarget.REFLECTION.wireValue,
            shadowReflection.savedIntent.getStringExtra(AppLaunchTarget.EXTRA_KEY),
        )
        assertEquals(
            AppLaunchTarget.JOURNAL.wireValue,
            shadowJournal.savedIntent.getStringExtra(AppLaunchTarget.EXTRA_KEY),
        )
        assertTrue(
            (shadowReflection.savedIntent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0,
        )
        assertTrue(
            (shadowJournal.savedIntent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0,
        )

        val appWidgetManager = AppWidgetManager.getInstance(context)
        val shadowManager = shadowOf(appWidgetManager)
        val widgetIds =
            shadowManager.createWidgets(
                ReflectionStatusWidgetProvider::class.java,
                R.layout.widget_reflection_status,
                1,
            )
        val surface = AndroidReflectionWidgetSurface(context, MainActivity::class.java)

        assertTrue(surface.renderIfInstalled(ReflectionWidgetState.DAILY_PENDING))
        val dailyView = shadowManager.getViewFor(widgetIds.single())
        assertEquals(
            "Seshat. Daily reflection ready. Open Daily Reflection.",
            dailyView.contentDescription.toString(),
        )
        dailyView.performClick()
        val dailyLaunched = shadowOf(app).nextStartedActivity
        assertNotNull(dailyLaunched)
        assertEquals(
            AppLaunchTarget.REFLECTION.wireValue,
            dailyLaunched.getStringExtra(AppLaunchTarget.EXTRA_KEY),
        )

        assertTrue(surface.renderIfInstalled(ReflectionWidgetState.MONTHLY_PENDING))
        val monthlyView = shadowManager.getViewFor(widgetIds.single())
        assertEquals(
            "Seshat. Monthly reflection ready to review. Open Monthly Reflection.",
            monthlyView.contentDescription.toString(),
        )
        monthlyView.performClick()
        val monthlyLaunched = shadowOf(app).nextStartedActivity
        assertNotNull(monthlyLaunched)
        assertEquals(
            AppLaunchTarget.REFLECTION.wireValue,
            monthlyLaunched.getStringExtra(AppLaunchTarget.EXTRA_KEY),
        )

        assertTrue(surface.renderIfInstalled(ReflectionWidgetState.CLEAR))
        val clearView = shadowManager.getViewFor(widgetIds.single())
        clearView.performClick()
        val clearLaunched = shadowOf(app).nextStartedActivity
        assertNotNull(clearLaunched)
        assertEquals(
            AppLaunchTarget.JOURNAL.wireValue,
            clearLaunched.getStringExtra(AppLaunchTarget.EXTRA_KEY),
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
