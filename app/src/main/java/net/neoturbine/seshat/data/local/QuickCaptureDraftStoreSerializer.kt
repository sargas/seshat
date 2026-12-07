package net.neoturbine.seshat.data.local

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

@Serializable
data class QuickCaptureDraftStoreDto(
    val draftsByUser: Map<String, String> = emptyMap(),
)

/**
 * Typed JSON [Serializer] for Jetpack [androidx.datastore.core.DataStore] storing per-user
 * unfinished Quick Capture draft text.
 */
object QuickCaptureDraftStoreSerializer : Serializer<QuickCaptureDraftStoreDto> {
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = false
        }

    override val defaultValue: QuickCaptureDraftStoreDto = QuickCaptureDraftStoreDto()

    override suspend fun readFrom(input: InputStream): QuickCaptureDraftStoreDto {
        val raw = input.readBytes().decodeToString()
        if (raw.isBlank()) return defaultValue
        return try {
            json.decodeFromString(QuickCaptureDraftStoreDto.serializer(), raw)
        } catch (e: SerializationException) {
            throw CorruptionException("Unable to read quick capture draft store.", e)
        } catch (e: IllegalArgumentException) {
            throw CorruptionException("Invalid quick capture draft store payload.", e)
        }
    }

    override suspend fun writeTo(
        t: QuickCaptureDraftStoreDto,
        output: OutputStream,
    ) {
        output.write(json.encodeToString(QuickCaptureDraftStoreDto.serializer(), t).encodeToByteArray())
    }
}
