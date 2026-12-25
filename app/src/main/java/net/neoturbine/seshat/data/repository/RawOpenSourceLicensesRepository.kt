package net.neoturbine.seshat.data.repository

import android.content.Context
import androidx.annotation.RawRes
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import net.neoturbine.seshat.R
import net.neoturbine.seshat.domain.model.OpenSourceLibrary
import net.neoturbine.seshat.domain.model.OpenSourceLicense
import net.neoturbine.seshat.domain.port.OpenSourceLicensesRepository
import java.util.Locale

/**
 * Loads build-generated AboutLibraries metadata (`R.raw.aboutlibraries`) on [ioDispatcher]
 * using `kotlinx.serialization.json` and caches the parsed, deterministically sorted entries.
 */
class RawOpenSourceLicensesRepository internal constructor(
    private val readJsonText: () -> String,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : OpenSourceLicensesRepository {
    constructor(
        context: Context,
        @RawRes rawResId: Int = R.raw.aboutlibraries,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ) : this(
        readJsonText = {
            context.applicationContext.resources
                .openRawResource(rawResId)
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
        },
        ioDispatcher = ioDispatcher,
    )

    private val mutex = Mutex()
    private var cachedLibraries: List<OpenSourceLibrary>? = null

    override suspend fun loadLibraries(): List<OpenSourceLibrary> {
        cachedLibraries?.let { return it }
        return mutex.withLock {
            cachedLibraries?.let { return@withLock it }
            val parsed =
                withContext(ioDispatcher) {
                    parseAboutLibrariesJson(readJsonText())
                }
            cachedLibraries = parsed
            parsed
        }
    }

    internal companion object {
        private val json = Json { ignoreUnknownKeys = true }

        internal fun parseAboutLibrariesJson(rawJson: String): List<OpenSourceLibrary> {
            val payload = json.decodeFromString<AboutLibrariesPayload>(rawJson)
            val licensesById =
                payload.licenses.mapValues { (licenseId, dto) ->
                    OpenSourceLicense(
                        id = licenseId,
                        name = dto.name?.trim().takeUnless { it.isNullOrEmpty() } ?: licenseId,
                        url = dto.url?.trim().takeUnless { it.isNullOrEmpty() },
                        content = dto.content?.trim().takeUnless { it.isNullOrEmpty() },
                    )
                }

            return payload.libraries
                .map { dto -> dto.toDomain(licensesById) }
                .sortedWith(
                    compareBy<OpenSourceLibrary>(
                        { it.name.lowercase(Locale.ROOT) },
                        { it.id.lowercase(Locale.ROOT) },
                    ),
                )
        }

        private fun AboutLibraryDto.toDomain(licensesById: Map<String, OpenSourceLicense>): OpenSourceLibrary {
            val developerNames =
                developers
                    .mapNotNull { it.name?.trim()?.takeIf(String::isNotEmpty) }
                    .distinct()
            val authors =
                developerNames.ifEmpty {
                    listOfNotNull(organization?.name?.trim()?.takeIf(String::isNotEmpty))
                }
            val resolvedLicenses =
                licenses
                    .distinct()
                    .map { licenseId ->
                        licensesById[licenseId]
                            ?: OpenSourceLicense(
                                id = licenseId,
                                name = licenseId,
                                url = null,
                                content = null,
                            )
                    }
            return OpenSourceLibrary(
                id = uniqueId,
                name = name?.trim().takeUnless { it.isNullOrEmpty() } ?: uniqueId,
                version = artifactVersion?.trim().takeUnless { it.isNullOrEmpty() },
                authors = authors,
                description = description?.trim().takeUnless { it.isNullOrEmpty() },
                website = website?.trim().takeUnless { it.isNullOrEmpty() },
                licenses = resolvedLicenses,
            )
        }
    }
}

@Serializable
private data class AboutLibrariesPayload(
    val libraries: List<AboutLibraryDto> = emptyList(),
    val licenses: Map<String, AboutLicenseDto> = emptyMap(),
)

@Serializable
private data class AboutLibraryDto(
    val uniqueId: String,
    val name: String? = null,
    val artifactVersion: String? = null,
    val description: String? = null,
    val website: String? = null,
    val developers: List<AboutDeveloperDto> = emptyList(),
    val organization: AboutOrganizationDto? = null,
    val licenses: List<String> = emptyList(),
)

@Serializable
private data class AboutDeveloperDto(
    val name: String? = null,
)

@Serializable
private data class AboutOrganizationDto(
    val name: String? = null,
)

@Serializable
private data class AboutLicenseDto(
    val name: String? = null,
    val url: String? = null,
    val content: String? = null,
)
