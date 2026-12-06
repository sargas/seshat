package net.neoturbine.seshat.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class UserSessionManagerTest {
    private class SpyViewModel : ViewModel() {
        var cleared: Boolean = false
            private set

        override fun onCleared() {
            cleared = true
        }
    }

    private fun createSpyViewModel(session: ActiveUserSession<String>): SpyViewModel {
        val factory =
            viewModelFactory {
                initializer { SpyViewModel() }
            }
        return ViewModelProvider(session.viewModelStoreOwner, factory)[SpyViewModel::class.java]
    }

    @Test
    fun `same userId reuses scope and ViewModelStore across config changes`() {
        val manager = UserSessionManager<String>()
        var factoryCalls = 0

        val first = manager.getOrCreate("alice_uid_123") { uid -> "scope-$uid-${++factoryCalls}" }
        val vm = createSpyViewModel(first)
        val second = manager.getOrCreate("alice_uid_123") { uid -> "scope-$uid-${++factoryCalls}" }

        assertSame(first, second)
        assertSame(first.viewModelStoreOwner, second.viewModelStoreOwner)
        assertEquals(1, factoryCalls)
        assertFalse(vm.cleared)
    }

    @Test
    fun `switching accounts immediately clears previous user ViewModelStore`() {
        val manager = UserSessionManager<String>()

        val aliceSession = manager.getOrCreate("alice_uid_123") { "scope-$it" }
        val aliceVm = createSpyViewModel(aliceSession)

        val bobSession = manager.getOrCreate("bob_uid_456") { "scope-$it" }
        val bobVm = createSpyViewModel(bobSession)

        assertTrue("Previous user's ViewModel must be cleared on account switch", aliceVm.cleared)
        assertFalse(bobVm.cleared)
        assertNotSame(aliceSession.viewModelStoreOwner, bobSession.viewModelStoreOwner)
    }

    @Test
    fun `clear tears down active ViewModelStore and forces fresh session on re-login`() {
        val manager = UserSessionManager<String>()

        val first = manager.getOrCreate("alice_uid_123") { "scope-1-$it" }
        val firstVm = createSpyViewModel(first)

        manager.clear()
        assertTrue("Active user's ViewModel must be cleared on sign-out", firstVm.cleared)

        val second = manager.getOrCreate("alice_uid_123") { "scope-2-$it" }
        assertNotSame(first, second)
        assertNotSame(first.viewModelStoreOwner, second.viewModelStoreOwner)
        assertEquals("scope-2-alice_uid_123", second.scope)
    }
}
