package net.neoturbine.seshat.app

import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner

/**
 * Active authenticated session pairing a per-user dependency [scope] with a dedicated
 * [ViewModelStoreOwner] so ViewModels and Firestore snapshot listeners survive configuration
 * changes for the same user while tearing down immediately on sign-out or account switch.
 */
data class ActiveUserSession<Scope>(
    val userId: String,
    val scope: Scope,
    val viewModelStoreOwner: ViewModelStoreOwner,
)

internal class UserSessionManager<Scope>(
    private val onScopeCleared: (Scope) -> Unit = {},
) {
    private val lock = Any()
    private var active: ActiveUserSession<Scope>? = null

    fun getOrCreate(
        userId: String,
        scopeFactory: (String) -> Scope,
    ): ActiveUserSession<Scope> =
        synchronized(lock) {
            val existing = active
            if (existing != null && existing.userId == userId) {
                return existing
            }
            existing?.let {
                it.viewModelStoreOwner.viewModelStore.clear()
                onScopeCleared(it.scope)
            }
            val store = ViewModelStore()
            val owner =
                object : ViewModelStoreOwner {
                    override val viewModelStore: ViewModelStore = store
                }
            val created =
                ActiveUserSession(
                    userId = userId,
                    scope = scopeFactory(userId),
                    viewModelStoreOwner = owner,
                )
            active = created
            created
        }

    fun clear() {
        synchronized(lock) {
            active?.let {
                it.viewModelStoreOwner.viewModelStore.clear()
                onScopeCleared(it.scope)
            }
            active = null
        }
    }

    fun activeUserId(): String? =
        synchronized(lock) {
            active?.userId
        }
}
