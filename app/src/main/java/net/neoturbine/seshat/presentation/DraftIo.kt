package net.neoturbine.seshat.presentation

import kotlinx.coroutines.CancellationException
import java.io.IOException

/**
 * Executes an ephemeral local draft I/O operation, quietly returning [fallback] on [IOException]
 * while rethrowing [CancellationException] and unexpected runtime errors.
 */
internal inline fun <T> runDraftIo(
    fallback: T,
    block: () -> T,
): T =
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: IOException) {
        fallback
    }

internal inline fun runDraftIo(block: () -> Unit) {
    runDraftIo(fallback = Unit, block = block)
}
