package net.neoturbine.seshat.app

import android.content.Intent
import net.neoturbine.seshat.domain.model.AppLaunchTarget
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppLaunchIntentContractTest {
    @Test
    fun `extractLaunchTarget defaults to JOURNAL for null missing or unknown extras`() {
        assertEquals(AppLaunchTarget.JOURNAL, AppLaunchIntentContract.extractLaunchTarget(null))
        assertEquals(AppLaunchTarget.JOURNAL, AppLaunchIntentContract.extractLaunchTarget(Intent()))

        val unknownExtraIntent = Intent().putExtra(AppLaunchTarget.EXTRA_KEY, "unknown_destination")
        assertEquals(AppLaunchTarget.JOURNAL, AppLaunchIntentContract.extractLaunchTarget(unknownExtraIntent))
    }

    @Test
    fun `extractLaunchTarget returns REFLECTION when reflection extra is present`() {
        val intent = Intent().putExtra(AppLaunchTarget.EXTRA_KEY, AppLaunchTarget.REFLECTION.wireValue)
        assertEquals(AppLaunchTarget.REFLECTION, AppLaunchIntentContract.extractLaunchTarget(intent))
    }

    @Test
    fun `extractLaunchTarget ignores reflection extra when launched from Recents history`() {
        val intent =
            Intent().apply {
                putExtra(AppLaunchTarget.EXTRA_KEY, AppLaunchTarget.REFLECTION.wireValue)
                flags = Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY
            }
        assertEquals(AppLaunchTarget.JOURNAL, AppLaunchIntentContract.extractLaunchTarget(intent))
    }
}
