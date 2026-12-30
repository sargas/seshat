package net.neoturbine.seshat.app

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import net.neoturbine.seshat.MainActivity

/**
 * Owns creation and parsing of launcher and home-screen widget intents targeting [MainActivity].
 */
internal object AppLaunchIntentContract {
    private const val ACTION_OPEN_REFLECTION = "net.neoturbine.seshat.action.OPEN_REFLECTION"
    private const val EXTRA_LAUNCH_TARGET = "net.neoturbine.seshat.extra.LAUNCH_TARGET"
    private const val TARGET_JOURNAL = "journal"
    private const val TARGET_REFLECTION = "reflection"
    private const val LAUNCH_JOURNAL_REQUEST_CODE = 1001
    private const val LAUNCH_REFLECTION_REQUEST_CODE = 1002

    fun createLaunchIntent(
        context: Context,
        openReflection: Boolean,
    ): Intent =
        Intent(context, MainActivity::class.java).apply {
            if (openReflection) {
                action = ACTION_OPEN_REFLECTION
                putExtra(EXTRA_LAUNCH_TARGET, TARGET_REFLECTION)
            } else {
                action = Intent.ACTION_MAIN
                addCategory(Intent.CATEGORY_LAUNCHER)
                putExtra(EXTRA_LAUNCH_TARGET, TARGET_JOURNAL)
            }
            flags =
                Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }

    fun createLaunchPendingIntent(
        context: Context,
        openReflection: Boolean,
    ): PendingIntent =
        PendingIntent.getActivity(
            context,
            if (openReflection) LAUNCH_REFLECTION_REQUEST_CODE else LAUNCH_JOURNAL_REQUEST_CODE,
            createLaunchIntent(context = context, openReflection = openReflection),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    fun isReflectionLaunch(intent: Intent?): Boolean {
        if (intent == null) return false
        if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return false
        return intent.getStringExtra(EXTRA_LAUNCH_TARGET) == TARGET_REFLECTION
    }
}
