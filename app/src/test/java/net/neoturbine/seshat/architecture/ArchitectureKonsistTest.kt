package net.neoturbine.seshat.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.architecture.KoArchitectureCreator.assertArchitecture
import com.lemonappdev.konsist.api.architecture.Layer
import com.lemonappdev.konsist.api.ext.list.withAnnotationNamed
import com.lemonappdev.konsist.api.ext.list.withNameEndingWith
import com.lemonappdev.konsist.api.ext.list.withPackage
import com.lemonappdev.konsist.api.ext.list.withParentNamed
import com.lemonappdev.konsist.api.verify.assertFalse
import com.lemonappdev.konsist.api.verify.assertTrue
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Enforces Seshat's Decoupled MVI + Ports & Adapters architecture, domain purity,
 * Material 3 theming discipline, and cloud persistence guardrails via Konsist.
 */
class ArchitectureKonsistTest {
    @Test
    fun `clean architecture layer boundaries are strictly enforced`() {
        // MainActivity resides in the root Android namespace package shared with generated R and
        // BuildConfig classes, so exclude it from package-based layer assertions and guard it separately.
        mainScope
            .files
            .filterNot { it.nameWithExtension == "MainActivity.kt" }
            .assertArchitecture {
                val domain = Layer("Domain", "net.neoturbine.seshat.domain..")
                val data = Layer("Data", "net.neoturbine.seshat.data..")
                val presentation = Layer("Presentation", "net.neoturbine.seshat.presentation..")
                val theme = Layer("Theme", "net.neoturbine.seshat.ui.theme..")
                val app = Layer("App", "net.neoturbine.seshat.app..")

                domain.dependsOnNothing()
                data.dependsOn(domain)
                presentation.dependsOn(domain, theme)
                app.dependsOn(domain, data, presentation)
            }

        mainScope
            .files
            .filter { it.nameWithExtension == "MainActivity.kt" }
            .assertFalse { file ->
                file.imports.any { import -> import.name.startsWith("net.neoturbine.seshat.data.") }
            }
    }

    @Test
    fun `domain layer remains pure kotlin without android firebase or credential imports`() {
        val forbiddenPrefixes =
            listOf(
                "android.",
                "androidx.",
                "com.google.firebase.",
                "com.google.android.",
                "kotlinx.serialization.",
            )

        mainScope
            .files
            .withPackage("net.neoturbine.seshat.domain..")
            .assertFalse { file ->
                file.imports.any { import ->
                    forbiddenPrefixes.any { prefix -> import.name.startsWith(prefix) }
                }
            }
    }

    @Test
    fun `presentation layer never imports persistence cloud auth or credential frameworks`() {
        val forbiddenPrefixes =
            listOf(
                "androidx.room.",
                "androidx.datastore.",
                "com.google.firebase.",
                "androidx.credentials.",
                "com.google.android.libraries.identity.",
            )

        mainScope
            .files
            .withPackage("net.neoturbine.seshat.presentation..")
            .assertFalse { file ->
                file.imports.any { import ->
                    forbiddenPrefixes.any { prefix -> import.name.startsWith(prefix) }
                }
            }
    }

    @Test
    fun `domain repository ports are declared strictly as interfaces`() {
        mainScope
            .classesAndInterfacesAndObjects()
            .withPackage("net.neoturbine.seshat.domain.port..")
            .withNameEndingWith("Repository")
            .assertTrue { declaration ->
                declaration.text.contains("interface ${declaration.name}")
            }
    }

    @Test
    fun `domain models expose only immutable val properties`() {
        mainScope
            .classes()
            .withPackage("net.neoturbine.seshat.domain.model..")
            .assertFalse { koClass ->
                koClass.properties().any { property -> property.isVar }
            }
    }

    @Test
    fun `use cases models and presentation use ClockProvider instead of system now calls`() {
        val forbiddenClockCalls =
            listOf(
                "LocalDate.now(",
                "YearMonth.now(",
                "Instant.now(",
                "LocalDateTime.now(",
                "ZonedDateTime.now(",
                "System.currentTimeMillis(",
            )

        mainScope
            .files
            .filter { file ->
                val pkg = file.packagee?.name.orEmpty()
                pkg.startsWith("net.neoturbine.seshat.domain.usecase") ||
                    pkg.startsWith("net.neoturbine.seshat.domain.model") ||
                    pkg.startsWith("net.neoturbine.seshat.presentation")
            }.assertFalse { file ->
                forbiddenClockCalls.any { call -> file.text.contains(call) }
            }
    }

    @Test
    fun `use cases reside in domain usecase package end with UseCase and have matching unit tests`() {
        val useCases =
            mainScope
                .classes()
                .withPackage("net.neoturbine.seshat.domain.usecase..")

        useCases.assertTrue { koClass ->
            koClass.name.endsWith("UseCase")
        }

        val testClassNames = testScope.classes().map { it.name }.toSet()
        useCases.assertTrue { koClass ->
            "${koClass.name}Test" in testClassNames
        }
    }

    @Test
    fun `view models follow MVI conventions and avoid context or public mutable flows`() {
        val viewModels =
            mainScope
                .classes()
                .withParentNamed("ViewModel")

        viewModels.assertTrue { koClass ->
            koClass.residesInPackage("net.neoturbine.seshat.presentation..") &&
                koClass.name.endsWith("ViewModel")
        }

        viewModels.assertFalse { koClass ->
            koClass.properties().any { prop ->
                val isPublic = prop.hasPublicOrDefaultModifier
                val typeName = prop.type?.name.orEmpty()
                isPublic && (
                    typeName.startsWith("MutableStateFlow") ||
                        typeName.startsWith("MutableSharedFlow")
                )
            }
        }

        viewModels.assertTrue { koClass ->
            val exposesUiState =
                koClass.properties().any { prop ->
                    prop.hasPublicOrDefaultModifier &&
                        prop.name == "uiState" &&
                        prop.type
                            ?.name
                            .orEmpty()
                            .startsWith("StateFlow")
                }
            val exposesOnIntent =
                koClass.functions().any { fn ->
                    fn.hasPublicOrDefaultModifier && fn.name == "onIntent"
                }
            exposesUiState && exposesOnIntent
        }

        viewModels.assertFalse { koClass ->
            koClass.containingFile.imports.any { import ->
                import.name == "android.content.Context" ||
                    import.name == "android.app.Activity"
            }
        }
    }

    @Test
    fun `every ViewModel has a matching unit test class`() {
        val viewModels =
            mainScope
                .classes()
                .withParentNamed("ViewModel")

        assertTrue("Expected ViewModel classes to be present", viewModels.isNotEmpty())

        val testClassNames = testScope.classes().map { it.name }.toSet()
        viewModels.assertTrue { koClass ->
            "${koClass.name}Test" in testClassNames
        }
    }

    @Test
    fun `firebase task and auth repository adapters have matching unit tests`() {
        val repositoryAdapters =
            mainScope
                .classes()
                .withPackage("net.neoturbine.seshat.data.repository..")
                .filter { koClass ->
                    koClass.containingFile.imports.any { import ->
                        import.name in
                            setOf(
                                "net.neoturbine.seshat.domain.port.AuthSessionRepository",
                                "net.neoturbine.seshat.domain.port.TaskRepository",
                            )
                    }
                }

        assertTrue("Expected Firebase task and auth repository adapters to be present", repositoryAdapters.isNotEmpty())

        val testClassNames = testScope.classes().map { it.name }.toSet()
        repositoryAdapters.assertTrue { koClass ->
            "${koClass.name}Test" in testClassNames
        }
    }

    @Test
    fun `reusable presentation components remain stateless without ViewModel parameters`() {
        mainScope
            .functions()
            .withPackage("net.neoturbine.seshat.presentation.components..")
            .withAnnotationNamed("Composable")
            .assertFalse { fn ->
                fn.parameters.any { param ->
                    param.type.name.endsWith("ViewModel")
                }
            }
    }

    @Test
    fun `presentation UI state contracts are annotated with Immutable and expose only val properties`() {
        val uiStateClasses =
            mainScope
                .classes()
                .withPackage("net.neoturbine.seshat.presentation..")
                .withNameEndingWith("UiState")

        assertTrue("Expected presentation UiState classes to be present", uiStateClasses.isNotEmpty())

        uiStateClasses.assertTrue { koClass ->
            val hasImmutableAnnotation = koClass.annotations.any { it.name == "Immutable" }
            val hasOnlyValProperties = koClass.properties().none { it.isVar }
            hasImmutableAnnotation && hasOnlyValProperties
        }
    }

    @Test
    fun `presentation screen files remain modular under 500 lines`() {
        val screenFiles =
            mainScope
                .files
                .withPackage("net.neoturbine.seshat.presentation.screens..")

        assertTrue("Expected presentation screen files to be present", screenFiles.isNotEmpty())

        screenFiles.assertTrue { file ->
            file.text
                .trimEnd('\n')
                .lines()
                .size < MAX_SCREEN_FILE_LINES
        }
    }

    @Test
    fun `presentation component files remain modular under 400 lines`() {
        val componentFiles =
            mainScope
                .files
                .withPackage("net.neoturbine.seshat.presentation.components..")

        assertTrue("Expected presentation component files to be present", componentFiles.isNotEmpty())

        componentFiles.assertTrue { file ->
            file.text
                .trimEnd('\n')
                .lines()
                .size < MAX_COMPONENT_FILE_LINES
        }
    }

    @Test
    fun `data repository files remain modular under 650 lines`() {
        val repositoryFiles =
            mainScope
                .files
                .withPackage("net.neoturbine.seshat.data.repository..")

        assertTrue("Expected data repository files to be present", repositoryFiles.isNotEmpty())

        repositoryFiles.assertTrue { file ->
            file.text
                .trimEnd('\n')
                .lines()
                .size < MAX_REPOSITORY_FILE_LINES
        }
    }

    @Test
    fun `presentation layer consumes theme tokens instead of hardcoded hex colors`() {
        val rawHexColorRegex = Regex("""\bColor\s*\(\s*0x[0-9A-Fa-f_]+""")

        mainScope
            .files
            .withPackage("net.neoturbine.seshat.presentation..")
            .assertFalse { file ->
                rawHexColorRegex.containsMatchIn(file.text)
            }
    }

    @Test
    fun `production code prohibits anonymous auth and default firestore database access`() {
        val defaultFirestoreCall = Regex("""FirebaseFirestore\.getInstance\s*\(\s*\)""")
        val ktxDefaultFirestore = Regex("""\bFirebase\.firestore\b""")

        mainScope
            .files
            .assertFalse { file ->
                file.text.contains("signInAnonymously(") ||
                    defaultFirestoreCall.containsMatchIn(file.text) ||
                    ktxDefaultFirestore.containsMatchIn(file.text)
            }
    }

    @Test
    fun `firestore error handler never logs user email or uid PII`() {
        val errorHandlerFile =
            mainScope
                .files
                .first { it.nameWithExtension == "FirestoreErrorHandler.kt" }

        val forbiddenPiiAccess = Regex("""\.(email|uid)\b""")
        assertTrue(
            "FirestoreErrorHandler must not access user .email or .uid properties",
            !forbiddenPiiAccess.containsMatchIn(errorHandlerFile.text),
        )
    }

    @Test
    fun `composition root uses unified viewModelFactory DSL and registers every ViewModel`() {
        val manualFactoryPattern = Regex("""object\s*:\s*ViewModelProvider\.Factory""")

        mainScope
            .files
            .assertFalse { file ->
                manualFactoryPattern.containsMatchIn(file.text)
            }

        val containerFile =
            mainScope
                .files
                .first { it.nameWithExtension == "SeshatContainer.kt" }

        mainScope
            .classes()
            .withParentNamed("ViewModel")
            .assertTrue { viewModelClass ->
                containerFile.text.contains("${viewModelClass.name}(")
            }
    }

    private companion object {
        const val MAX_SCREEN_FILE_LINES = 500
        const val MAX_COMPONENT_FILE_LINES = 400
        const val MAX_REPOSITORY_FILE_LINES = 650
        val mainScope by lazy { Konsist.scopeFromProduction() }
        val testScope by lazy { Konsist.scopeFromTest() }
    }
}
