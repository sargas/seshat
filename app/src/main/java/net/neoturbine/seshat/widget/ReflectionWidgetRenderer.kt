package net.neoturbine.seshat.widget

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.AppLaunchTarget

/**
 * Abstraction over installed home-screen widget instances so [ReflectionWidgetCoordinator]
 * can be tested deterministically with fakes as well as Robolectric.
 */
interface ReflectionWidgetSurface {
    fun hasInstalledWidgets(): Boolean

    fun render(state: ReflectionWidgetState)

    /**
     * Renders [state] to all installed widgets in a single lookup, returning `true` if at least
     * one widget instance was present.
     */
    fun renderIfInstalled(state: ReflectionWidgetState): Boolean {
        if (!hasInstalledWidgets()) return false
        render(state)
        return true
    }

    fun renderForIds(
        appWidgetIds: IntArray,
        state: ReflectionWidgetState,
    )
}

internal data class WidgetVisualSpec(
    @param:StringRes val titleRes: Int,
    @param:StringRes val subtitleRes: Int,
    @param:StringRes val contentDescriptionRes: Int,
    @param:DrawableRes val iconRes: Int,
    @param:ColorRes val badgeBackgroundColorRes: Int,
    @param:ColorRes val badgeIconColorRes: Int,
)

object ReflectionWidgetRenderer {
    internal fun visualSpecFor(state: ReflectionWidgetState): WidgetVisualSpec =
        when (state) {
            ReflectionWidgetState.MONTHLY_PENDING -> {
                WidgetVisualSpec(
                    titleRes = R.string.widget_status_monthly_title,
                    subtitleRes = R.string.widget_status_monthly_subtitle,
                    contentDescriptionRes = R.string.widget_status_monthly_cd,
                    iconRes = R.drawable.ic_event_repeat,
                    badgeBackgroundColorRes = R.color.widget_badge_monthly_bg,
                    badgeIconColorRes = R.color.widget_badge_monthly_fg,
                )
            }

            ReflectionWidgetState.DAILY_PENDING -> {
                WidgetVisualSpec(
                    titleRes = R.string.widget_status_daily_title,
                    subtitleRes = R.string.widget_status_daily_subtitle,
                    contentDescriptionRes = R.string.widget_status_daily_cd,
                    iconRes = R.drawable.ic_menu_book_outlined,
                    badgeBackgroundColorRes = R.color.widget_badge_daily_bg,
                    badgeIconColorRes = R.color.widget_badge_daily_fg,
                )
            }

            ReflectionWidgetState.CLEAR -> {
                WidgetVisualSpec(
                    titleRes = R.string.widget_status_clear_title,
                    subtitleRes = R.string.widget_status_clear_subtitle,
                    contentDescriptionRes = R.string.widget_status_clear_cd,
                    iconRes = R.drawable.ic_seshat_mark,
                    badgeBackgroundColorRes = R.color.widget_badge_neutral_bg,
                    badgeIconColorRes = R.color.widget_badge_neutral_fg,
                )
            }

            ReflectionWidgetState.SIGNED_OUT -> {
                WidgetVisualSpec(
                    titleRes = R.string.widget_status_signed_out_title,
                    subtitleRes = R.string.widget_status_signed_out_subtitle,
                    contentDescriptionRes = R.string.widget_status_signed_out_cd,
                    iconRes = R.drawable.ic_seshat_mark,
                    badgeBackgroundColorRes = R.color.widget_badge_neutral_bg,
                    badgeIconColorRes = R.color.widget_badge_neutral_fg,
                )
            }

            ReflectionWidgetState.UNAVAILABLE -> {
                WidgetVisualSpec(
                    titleRes = R.string.widget_status_unavailable_title,
                    subtitleRes = R.string.widget_status_unavailable_subtitle,
                    contentDescriptionRes = R.string.widget_status_unavailable_cd,
                    iconRes = R.drawable.ic_cloud_off,
                    badgeBackgroundColorRes = R.color.widget_badge_neutral_bg,
                    badgeIconColorRes = R.color.widget_badge_neutral_fg,
                )
            }
        }

    fun buildRemoteViews(
        context: Context,
        state: ReflectionWidgetState,
        launchPendingIntent: PendingIntent,
    ): RemoteViews {
        val spec = visualSpecFor(state)
        return RemoteViews(context.packageName, R.layout.widget_reflection_status).apply {
            setTextViewText(R.id.widget_title, context.getString(spec.titleRes))
            setTextViewText(R.id.widget_subtitle, context.getString(spec.subtitleRes))
            setContentDescription(R.id.widget_root, context.getString(spec.contentDescriptionRes))
            setImageViewResource(R.id.widget_icon, spec.iconRes)
            setColorStateList(R.id.widget_badge, "setBackgroundTintList", spec.badgeBackgroundColorRes)
            setColorStateList(R.id.widget_icon, "setImageTintList", spec.badgeIconColorRes)
            setOnClickPendingIntent(R.id.widget_root, launchPendingIntent)
        }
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

    override fun render(state: ReflectionWidgetState) {
        renderIfInstalled(state)
    }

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
                target = state.toLaunchTarget(),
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
