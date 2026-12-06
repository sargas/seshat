package net.neoturbine.seshat.data.repository

import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AndroidConnectivityRepositoryRobolectricTest {
    private fun createCapabilities(vararg capabilities: Int): NetworkCapabilities {
        val networkCapabilities = ShadowNetworkCapabilities.newInstance()
        val shadowCapabilities = Shadows.shadowOf(networkCapabilities)
        capabilities.forEach { capability -> shadowCapabilities.addCapability(capability) }
        return networkCapabilities
    }

    @Test
    fun `isCurrentlyOffline distinguishes validated internet captive portal missing network and null capabilities`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val connectivityManager =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = Shadows.shadowOf(connectivityManager)
        val activeNetwork: Network = checkNotNull(connectivityManager.activeNetwork)
        val repository = AndroidConnectivityRepository(context)

        // Validated internet -> online (not offline)
        shadowCm.setNetworkCapabilities(
            activeNetwork,
            createCapabilities(
                NetworkCapabilities.NET_CAPABILITY_INTERNET,
                NetworkCapabilities.NET_CAPABILITY_VALIDATED,
            ),
        )
        assertFalse(repository.isCurrentlyOffline())

        // Captive portal: INTERNET without VALIDATED -> offline
        shadowCm.setNetworkCapabilities(
            activeNetwork,
            createCapabilities(NetworkCapabilities.NET_CAPABILITY_INTERNET),
        )
        assertTrue(repository.isCurrentlyOffline())

        // VALIDATED without INTERNET -> offline
        shadowCm.setNetworkCapabilities(
            activeNetwork,
            createCapabilities(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
        )
        assertTrue(repository.isCurrentlyOffline())

        // Null capabilities for active network -> offline
        shadowCm.setNetworkCapabilities(activeNetwork, null)
        assertTrue(repository.isCurrentlyOffline())

        // No active network -> offline
        shadowCm.clearAllNetworks()
        assertTrue(repository.isCurrentlyOffline())
    }

    @Test
    fun `observeIsOffline emits transitions deduplicates repeats and unregisters callback on cancellation`() =
        runTest {
            val context: Context = ApplicationProvider.getApplicationContext()
            val connectivityManager =
                context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val shadowCm = Shadows.shadowOf(connectivityManager)
            val activeNetwork: Network = checkNotNull(connectivityManager.activeNetwork)

            val validatedCaps =
                createCapabilities(
                    NetworkCapabilities.NET_CAPABILITY_INTERNET,
                    NetworkCapabilities.NET_CAPABILITY_VALIDATED,
                )
            val captivePortalCaps =
                createCapabilities(NetworkCapabilities.NET_CAPABILITY_INTERNET)

            shadowCm.setNetworkCapabilities(activeNetwork, validatedCaps)

            val repository = AndroidConnectivityRepository(context)
            val emissions = mutableListOf<Boolean>()
            val job =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    repository.observeIsOffline().collect { emissions.add(it) }
                }

            assertEquals(listOf(false), emissions)
            assertEquals(1, shadowCm.networkCallbacks.size)
            val callback = shadowCm.networkCallbacks.single()
            assertNotNull(callback)

            // Duplicate online callback should be suppressed by distinctUntilChanged()
            callback.onCapabilitiesChanged(activeNetwork, validatedCaps)
            assertEquals(listOf(false), emissions)

            // Transition to captive portal (unvalidated) -> offline
            shadowCm.setNetworkCapabilities(activeNetwork, captivePortalCaps)
            callback.onCapabilitiesChanged(activeNetwork, captivePortalCaps)
            assertEquals(listOf(false, true), emissions)

            // Duplicate onUnavailable while already offline -> deduplicated
            callback.onUnavailable()
            assertEquals(listOf(false, true), emissions)

            // Regain validated connectivity via onAvailable -> online
            shadowCm.setNetworkCapabilities(activeNetwork, validatedCaps)
            callback.onAvailable(activeNetwork)
            assertEquals(listOf(false, true, false), emissions)

            // Direct onUnavailable emits offline immediately
            callback.onUnavailable()
            assertEquals(listOf(false, true, false, true), emissions)

            // Regain online, then lose network completely via onLost -> offline
            callback.onAvailable(activeNetwork)
            assertEquals(listOf(false, true, false, true, false), emissions)

            shadowCm.clearAllNetworks()
            callback.onLost(activeNetwork)
            assertEquals(listOf(false, true, false, true, false, true), emissions)

            // Cancelling collector unregisters the callback cleanly
            job.cancel()
            assertTrue(
                "NetworkCallback must be unregistered when Flow collection cancels",
                shadowCm.networkCallbacks.isEmpty(),
            )
        }

    @Test
    fun `repository degrades safely to online when ConnectivityManager system service is unavailable`() =
        runTest {
            val baseContext: Context = ApplicationProvider.getApplicationContext()
            val nullServiceContext =
                object : ContextWrapper(baseContext) {
                    override fun getApplicationContext(): Context = this

                    override fun getSystemService(name: String): Any? =
                        if (name == Context.CONNECTIVITY_SERVICE) null else super.getSystemService(name)
                }

            val repository = AndroidConnectivityRepository(nullServiceContext)

            assertFalse(repository.isCurrentlyOffline())
            assertFalse(repository.observeIsOffline().first())
        }
}
