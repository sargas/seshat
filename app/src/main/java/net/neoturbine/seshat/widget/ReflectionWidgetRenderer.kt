package net.neoturbine.seshat.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import net.neoturbine.seshat.R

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
}

class AndroidReflectionWidgetSurface(
    context: Context,
    private val createLaunchPendingIntent: (openReflection: Boolean) -> PendingIntent,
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
        val remoteViews =
            ReflectionWidgetRenderer.buildRemoteViews(
                context = appContext,
                state = state,
                launchPendingIntent = createLaunchPendingIntent(state.opensReflection),
            )
        manager.updateAppWidget(appWidgetIds, remoteViews)
    }
}
