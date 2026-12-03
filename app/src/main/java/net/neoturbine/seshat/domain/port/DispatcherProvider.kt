package net.neoturbine.seshat.domain.port

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/**
 * Outbound port abstracting coroutine dispatchers so heavy feed and archive projections
 * run off the main thread in production while remaining deterministic in tests.
 */
interface DispatcherProvider {
    val default: CoroutineDispatcher
}

class DefaultDispatcherProvider : DispatcherProvider {
    @Suppress("InjectDispatcher")
    override val default: CoroutineDispatcher = Dispatchers.Default
}
