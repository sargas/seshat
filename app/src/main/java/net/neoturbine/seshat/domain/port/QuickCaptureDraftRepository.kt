package net.neoturbine.seshat.domain.port

/**
 * Outbound port for persisting unfinished Quick Capture draft text locally per signed-in user.
 */
interface QuickCaptureDraftRepository {
    suspend fun getDraft(): String

    suspend fun saveDraft(text: String)

    suspend fun clearDraft()
}
