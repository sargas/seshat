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
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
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
    fun `observeIsOffline uses callback parameters deduplicates repeats and unregisters callback on cancellation`() =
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

            // Transition to captive portal via callback capabilities even when activeNetwork still reports validated
            callback.onCapabilitiesChanged(activeNetwork, captivePortalCaps)
            assertEquals(listOf(false, true), emissions)

            // Duplicate onUnavailable while already offline -> deduplicated
            callback.onUnavailable()
            assertEquals(listOf(false, true), emissions)

            // onAvailable alone does not prematurely flip online before validated capabilities arrive
            callback.onAvailable(activeNetwork)
            assertEquals(listOf(false, true), emissions)

            // Regain validated connectivity via onCapabilitiesChanged -> online
            callback.onCapabilitiesChanged(activeNetwork, validatedCaps)
            assertEquals(listOf(false, true, false), emissions)

            // Direct onUnavailable emits offline immediately
            callback.onUnavailable()
            assertEquals(listOf(false, true, false, true), emissions)

            // Regain online, then lose tracked network via onLost -> offline (without mutating activeNetwork)
            callback.onAvailable(activeNetwork)
            callback.onCapabilitiesChanged(activeNetwork, validatedCaps)
            assertEquals(listOf(false, true, false, true, false), emissions)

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
    fun `observeIsOffline shares one callback across collectors and ignores stale network loss`() =
        runTest {
            val context: Context = ApplicationProvider.getApplicationContext()
            val connectivityManager =
                context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val shadowCm = Shadows.shadowOf(connectivityManager)
            val initialNetwork: Network = checkNotNull(connectivityManager.activeNetwork)
            val replacementNetwork: Network = ShadowNetwork.newInstance(initialNetwork.hashCode() + 42)

            val validatedCaps =
                createCapabilities(
                    NetworkCapabilities.NET_CAPABILITY_INTERNET,
                    NetworkCapabilities.NET_CAPABILITY_VALIDATED,
                )
            shadowCm.setNetworkCapabilities(initialNetwork, validatedCaps)

            val repository = AndroidConnectivityRepository(context)
            val firstEmissions = mutableListOf<Boolean>()
            val secondEmissions = mutableListOf<Boolean>()

            val job1 =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    repository.observeIsOffline().collect { firstEmissions.add(it) }
                }
            val job2 =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    repository.observeIsOffline().collect { secondEmissions.add(it) }
                }

            assertEquals(1, shadowCm.networkCallbacks.size)
            assertEquals(listOf(false), firstEmissions)
            assertEquals(listOf(false), secondEmissions)

            val callback = shadowCm.networkCallbacks.single()

            // Switch to a new default network; stale onLost(initialNetwork) must not mark offline
            callback.onAvailable(replacementNetwork)
            callback.onCapabilitiesChanged(replacementNetwork, validatedCaps)
            callback.onLost(initialNetwork)
            assertEquals(listOf(false), firstEmissions)
            assertEquals(listOf(false), secondEmissions)

            // Cancelling the first collector keeps the shared callback active for the second collector
            job1.cancel()
            assertEquals(1, shadowCm.networkCallbacks.size)

            // Losing the active replacement network notifies the remaining collector
            callback.onLost(replacementNetwork)
            assertEquals(listOf(false, true), secondEmissions)

            // Cancelling the last collector unregisters the shared callback
            job2.cancel()
            assertTrue(shadowCm.networkCallbacks.isEmpty())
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

    @Test
    fun `observeIsOffline marks offline when onLost receives a distinct value-equal Network instance`() =
        runTest {
            val context: Context = ApplicationProvider.getApplicationContext()
            val connectivityManager =
                context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val shadowCm = Shadows.shadowOf(connectivityManager)
            val firstInstance: Network = ShadowNetwork.newInstance(123)
            val equalSecondInstance: Network = ShadowNetwork.newInstance(123)
            assertNotSame(firstInstance, equalSecondInstance)
            assertEquals(firstInstance, equalSecondInstance)

            val validatedCaps =
                createCapabilities(
                    NetworkCapabilities.NET_CAPABILITY_INTERNET,
                    NetworkCapabilities.NET_CAPABILITY_VALIDATED,
                )
            val repository = AndroidConnectivityRepository(context)
            val emissions = mutableListOf<Boolean>()
            val job =
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    repository.observeIsOffline().collect { emissions.add(it) }
                }

            val callback = shadowCm.networkCallbacks.single()
            callback.onAvailable(firstInstance)
            callback.onCapabilitiesChanged(firstInstance, validatedCaps)
            assertEquals(false, emissions.last())

            callback.onLost(equalSecondInstance)
            assertEquals(true, emissions.last())

            job.cancel()
        }
}
