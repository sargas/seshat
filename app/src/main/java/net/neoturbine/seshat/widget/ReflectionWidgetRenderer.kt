package net.neoturbine.seshat.widget

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.AppLaunchTarget

/**
 * Abstraction over installed home-screen widget instances so [ReflectionWidgetCoordinator]
 * can be tested deterministically with fakes as well as Robolectric.
 */
interface ReflectionWidgetSurface {
    fun hasInstalledWidgets(): Boolean

    /**
     * Renders [state] to all installed widgets in a single lookup, returning `true` if at least
     * one widget instance was present.
     */
    fun renderIfInstalled(state: ReflectionWidgetState): Boolean

    fun renderForIds(
        appWidgetIds: IntArray,
        state: ReflectionWidgetState,
    )
}

object ReflectionWidgetRenderer {
    fun buildRemoteViews(
        context: Context,
        state: ReflectionWidgetState,
        launchPendingIntent: PendingIntent,
    ): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_reflection_status).apply {
            setTextViewText(R.id.widget_title, context.getString(state.titleRes))
            setTextViewText(R.id.widget_subtitle, context.getString(state.subtitleRes))
            setContentDescription(R.id.widget_root, context.getString(state.contentDescriptionRes))
            setImageViewResource(R.id.widget_icon, state.iconRes)
            setColorStateList(R.id.widget_icon, "setBackgroundTintList", state.badgeBackgroundColorRes)
            setColorStateList(R.id.widget_icon, "setImageTintList", state.badgeIconColorRes)
            setOnClickPendingIntent(R.id.widget_root, launchPendingIntent)
        }

    fun createLaunchPendingIntent(
        context: Context,
        launchActivityClass: Class<out Activity>,
        target: AppLaunchTarget = AppLaunchTarget.JOURNAL,
    ): PendingIntent {
        val intent =
            Intent(context, launchActivityClass).apply {
                when (target) {
                    AppLaunchTarget.JOURNAL -> {
                        action = Intent.ACTION_MAIN
                        addCategory(Intent.CATEGORY_LAUNCHER)
                    }

                    AppLaunchTarget.REFLECTION -> {
                        action = ACTION_OPEN_REFLECTION
                    }
                }
                putExtra(AppLaunchTarget.EXTRA_KEY, target.wireValue)
                flags =
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
        val requestCode =
            when (target) {
                AppLaunchTarget.JOURNAL -> LAUNCH_JOURNAL_REQUEST_CODE
                AppLaunchTarget.REFLECTION -> LAUNCH_REFLECTION_REQUEST_CODE
            }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private const val ACTION_OPEN_REFLECTION = "net.neoturbine.seshat.action.OPEN_REFLECTION"
    private const val LAUNCH_JOURNAL_REQUEST_CODE = 1001
    private const val LAUNCH_REFLECTION_REQUEST_CODE = 1002
}

class AndroidReflectionWidgetSurface(
    context: Context,
    private val launchActivityClass: Class<out Activity>,
) : ReflectionWidgetSurface {
    private val appContext = context.applicationContext
    private val providerComponent = ComponentName(appContext, ReflectionStatusWidgetProvider::class.java)

    private fun appWidgetManager(): AppWidgetManager? = AppWidgetManager.getInstance(appContext)

    override fun hasInstalledWidgets(): Boolean =
        appWidgetManager()?.getAppWidgetIds(providerComponent)?.isNotEmpty() == true

    override fun renderIfInstalled(state: ReflectionWidgetState): Boolean {
        val manager = appWidgetManager() ?: return false
        val ids = manager.getAppWidgetIds(providerComponent)
        if (ids.isEmpty()) return false
        renderForIds(ids, state)
        return true
    }

    override fun renderForIds(
        appWidgetIds: IntArray,
        state: ReflectionWidgetState,
    ) {
        if (appWidgetIds.isEmpty()) return
        val manager = appWidgetManager() ?: return
        val launchIntent =
            ReflectionWidgetRenderer.createLaunchPendingIntent(
                context = appContext,
                launchActivityClass = launchActivityClass,
                target = if (state.opensReflection) AppLaunchTarget.REFLECTION else AppLaunchTarget.JOURNAL,
            )
        val remoteViews =
            ReflectionWidgetRenderer.buildRemoteViews(
                context = appContext,
                state = state,
                launchPendingIntent = launchIntent,
            )
        manager.updateAppWidget(appWidgetIds, remoteViews)
    }
}
