package net.neoturbine.seshat.app

import android.content.Intent
import net.neoturbine.seshat.domain.model.AppLaunchTarget

/**
 * Parses incoming launcher and home-screen widget intents into domain [AppLaunchTarget] values.
 */
internal object AppLaunchIntentContract {
    fun extractLaunchTarget(intent: Intent?): AppLaunchTarget {
        if (intent == null) return AppLaunchTarget.JOURNAL
        if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) {
            return AppLaunchTarget.JOURNAL
        }
        return AppLaunchTarget.fromWireValue(intent.getStringExtra(AppLaunchTarget.EXTRA_KEY))
    }
}
