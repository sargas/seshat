package net.neoturbine.seshat.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class RawOpenSourceLicensesRepositoryRobolectricTest {
    @Test
    fun `parseAboutLibrariesJson sorts deterministically resolves licenses and falls back cleanly`() {
        val sampleJson =
            """
            {
              "libraries": [
                {
                  "uniqueId": "com.example:zeta",
                  "name": "Zeta Library",
                  "artifactVersion": "2.0.0",
                  "description": "  Zeta description  ",
                  "website": "https://example.com/zeta",
                  "developers": [{"name": "Alice"}, {"name": "Alice"}, {"name": "  "}],
                  "licenses": ["Apache-2.0", "Apache-2.0", "Unknown-Id"]
                },
                {
                  "uniqueId": "com.example:alpha",
                  "name": "alpha tool",
                  "organization": {"name": "Example Org"},
                  "licenses": ["MIT"]
                },
                {
                  "uniqueId": "com.example:unnamed",
                  "name": "   ",
                  "licenses": []
                }
              ],
              "licenses": {
                "Apache-2.0": {
                  "name": "The Apache License, Version 2.0",
                  "url": "https://www.apache.org/licenses/LICENSE-2.0.txt",
                  "content": "Apache License full text"
                },
                "MIT": {
                  "name": "MIT License",
                  "content": "MIT full text"
                }
              }
            }
            """.trimIndent()

        val parsed = RawOpenSourceLicensesRepository.parseAboutLibrariesJson(sampleJson)

        assertEquals(listOf("com.example:alpha", "com.example:unnamed", "com.example:zeta"), parsed.map { it.id })

        val alpha = parsed[0]
        assertEquals("alpha tool", alpha.name)
        assertEquals(listOf("Example Org"), alpha.authors)
        assertEquals("MIT License", alpha.licenses.single().name)
        assertEquals("MIT full text", alpha.licenses.single().content)

        val unnamed = parsed[1]
        assertEquals("com.example:unnamed", unnamed.name)

        val zeta = parsed[2]
        assertEquals("2.0.0", zeta.version)
        assertEquals("Zeta description", zeta.description)
        assertEquals(listOf("Alice"), zeta.authors)
        assertEquals(listOf("Apache-2.0", "Unknown-Id"), zeta.licenses.map { it.id })
        assertEquals("Apache License full text", zeta.licenses[0].content)
        assertEquals("Unknown-Id", zeta.licenses[1].name)
    }

    @Test
    fun `loadLibraries caches parsed result across calls`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            var readCount = 0
            val repository =
                RawOpenSourceLicensesRepository(
                    readJsonText = {
                        readCount += 1
                        """{"libraries":[{"uniqueId":"com.example:a","name":"A","licenses":[]}],"licenses":{}}"""
                    },
                    ioDispatcher = dispatcher,
                )

            val first = repository.loadLibraries()
            val second = repository.loadLibraries()

            assertEquals(1, readCount)
            assertEquals(first, second)
        }

    @Test
    fun `loadLibraries parses once when called concurrently`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val readCount = AtomicInteger(0)
            val repository =
                RawOpenSourceLicensesRepository(
                    readJsonText = {
                        readCount.incrementAndGet()
                        """{"libraries":[{"uniqueId":"com.example:a","name":"A","licenses":[]}],"licenses":{}}"""
                    },
                    ioDispatcher = dispatcher,
                )

            val firstDeferred = async { repository.loadLibraries() }
            val secondDeferred = async { repository.loadLibraries() }
            val first = firstDeferred.await()
            val second = secondDeferred.await()

            assertEquals(1, readCount.get())
            assertEquals(first, second)
        }

    @Test
    fun `generated aboutlibraries raw resource includes bundled fonts icons maven deps and full license texts`() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val dispatcher = StandardTestDispatcher(testScheduler)
            val repository = RawOpenSourceLicensesRepository(context = context, ioDispatcher = dispatcher)

            val libraries = repository.loadLibraries()

            assertTrue("Expected non-empty generated libraries list", libraries.isNotEmpty())
            val byId = libraries.associateBy { it.id }

            // Verify bundled custom assets are merged into R.raw.aboutlibraries
            for (requiredAssetId in listOf(
                "font:jetbrains-mono",
                "font:newsreader",
                "font:plus-jakarta-sans",
                "icons:material-icons",
            )) {
                val entry = byId[requiredAssetId]
                assertNotNull("Expected bundled asset $requiredAssetId in aboutlibraries.json", entry)
            }

            // Verify auto-discovered runtime Maven dependencies are present
            assertTrue(
                "Expected AndroidX runtime dependencies",
                libraries.any { it.id.startsWith("androidx.") },
            )
            assertTrue(
                "Expected Firebase runtime dependencies",
                libraries.any { it.id.startsWith("com.google.firebase:") },
            )

            // Offline completeness invariant: every library must have >=1 license with full text
            val missingLicenses = libraries.filter { it.licenses.isEmpty() }.map { it.id }
            assertEquals("Libraries missing license metadata: $missingLicenses", emptyList<String>(), missingLicenses)

            val blankLicenseTexts =
                libraries
                    .flatMap { lib -> lib.licenses.map { lib.id to it } }
                    .filter { (_, license) -> license.content.isNullOrBlank() }
                    .map { (libId, license) -> "$libId -> ${license.id} (${license.name})" }
                    .distinct()
            assertFalse(
                "Offline licenses missing full text content: $blankLicenseTexts",
                blankLicenseTexts.isNotEmpty(),
            )
        }
}
