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
                val widget = Layer("Widget", "net.neoturbine.seshat.widget..")
                val app = Layer("App", "net.neoturbine.seshat.app..")

                domain.dependsOnNothing()
                data.dependsOn(domain)
                presentation.dependsOn(domain, theme)
                widget.dependsOn(domain)
                app.dependsOn(domain, data, presentation, widget)
            }

        mainScope
            .files
            .filter { it.nameWithExtension == "MainActivity.kt" }
            .assertFalse { file ->
                file.imports.any { import ->
                    import.name.startsWith("net.neoturbine.seshat.data.") ||
                        import.name.startsWith("net.neoturbine.seshat.widget.")
                }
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
    fun `widget layer never imports persistence cloud auth compose or data frameworks`() {
        val forbiddenPrefixes =
            listOf(
                "androidx.compose.",
                "androidx.room.",
                "androidx.datastore.",
                "com.google.firebase.",
                "androidx.credentials.",
                "com.google.android.libraries.identity.",
                "net.neoturbine.seshat.data.",
                "net.neoturbine.seshat.presentation.",
            )

        mainScope
            .files
            .withPackage("net.neoturbine.seshat.widget..")
            .assertFalse { file ->
                file.imports.any { import ->
                    forbiddenPrefixes.any { prefix -> import.name.startsWith(prefix) }
                }
            }
    }

    @Test
    fun `domain ports are declared strictly as interfaces`() {
        val portInterfaces =
            mainScope
                .interfaces()
                .withPackage("net.neoturbine.seshat.domain.port..")
                .map { it.fullyQualifiedName }
                .toSet()

        mainScope
            .classesAndInterfacesAndObjects(includeNested = false)
            .withPackage("net.neoturbine.seshat.domain.port..")
            .filterNot { it.name == "SystemClockProvider" }
            .assertTrue { declaration ->
                declaration.fullyQualifiedName in portInterfaces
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
    fun `use cases reside in domain usecase package and end with UseCase`() {
        mainScope
            .classes()
            .withPackage("net.neoturbine.seshat.domain.usecase..")
            .assertTrue { koClass ->
                koClass.name.endsWith("UseCase")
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
    fun `production code isolates crashlytics SDK inside data remote adapter and forbids user IDs`() {
        mainScope
            .files
            .filterNot { it.nameWithExtension == "CrashlyticsDiagnosticReporter.kt" }
            .assertFalse { file ->
                file.imports.any { import ->
                    import.name.startsWith("com.google.firebase.crashlytics.")
                }
            }

        mainScope
            .files
            .assertFalse { file ->
                file.text.contains("setUserId(")
            }
    }

    @Test
    fun `presentation layer centralizes DateTimeFormatter patterns`() {
        mainScope
            .files
            .withPackage("net.neoturbine.seshat.presentation..")
            .filterNot { it.nameWithExtension == "JournalDateFormatters.kt" }
            .assertFalse { file ->
                file.text.contains("DateTimeFormatter.ofPattern(")
            }
    }

    @Test
    fun `presentation layer reads window size classes through adaptive helper instead of raw metrics`() {
        val rawWindowTokens =
            listOf(
                "LocalConfiguration",
                "screenWidthDp",
                "screenHeightDp",
                "LocalWindowInfo",
                "WindowMetricsCalculator",
            )
        val adaptiveApiAllowedFiles =
            setOf(
                "SeshatWindowLayout.kt",
                "SeshatApp.kt",
                "ArchiveListDetailScreen.kt",
            )

        mainScope
            .files
            .withPackage("net.neoturbine.seshat.presentation..")
            .assertFalse { file ->
                val usesRawMetrics = rawWindowTokens.any { token -> file.text.contains(token) }
                val usesAdaptiveDirectly =
                    file.nameWithExtension !in adaptiveApiAllowedFiles &&
                        file.text.contains("currentWindowAdaptiveInfo")
                usesRawMetrics || usesAdaptiveDirectly
            }
    }

    private companion object {
        val mainScope by lazy { Konsist.scopeFromProduction() }
    }
}
