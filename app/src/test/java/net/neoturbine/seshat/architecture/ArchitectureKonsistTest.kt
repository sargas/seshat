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
        assertNoForbiddenImports(
            "net.neoturbine.seshat.domain..",
            "android.",
            "androidx.",
            "com.google.firebase.",
            "com.google.android.",
            "kotlinx.serialization.",
        )
    }

    @Test
    fun `presentation layer never imports persistence cloud auth or credential frameworks`() {
        assertNoForbiddenImports(
            "net.neoturbine.seshat.presentation..",
            "androidx.datastore.",
            "com.google.firebase.",
            "androidx.credentials.",
            "com.google.android.libraries.identity.",
        )
    }

    @Test
    fun `widget layer never imports persistence cloud auth or compose frameworks`() {
        assertNoForbiddenImports(
            "net.neoturbine.seshat.widget..",
            "androidx.compose.",
            "androidx.datastore.",
            "com.google.firebase.",
            "androidx.credentials.",
            "com.google.android.libraries.identity.",
        )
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
            .filterNot { !it.isTopLevel && it.hasPrivateModifier }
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
    fun `production code prohibits implicit KTX Firebase firestore import`() {
        val forbiddenImports =
            setOf(
                "com.google.firebase.firestore.firestore",
                "com.google.firebase.firestore.ktx.firestore",
            )

        mainScope
            .files
            .assertFalse { file ->
                file.imports.any { import -> import.name in forbiddenImports }
            }
    }

    @Test
    fun `production code isolates crashlytics SDK inside data remote adapter`() {
        mainScope
            .files
            .filterNot { it.nameWithExtension == "CrashlyticsDiagnosticReporter.kt" }
            .assertFalse { file ->
                file.imports.any { import ->
                    import.name.startsWith("com.google.firebase.crashlytics.")
                }
            }
    }

    @Test
    fun `production code isolates android Log inside debug logcat diagnostic reporter`() {
        mainScope
            .files
            .filterNot { it.nameWithExtension == "LogcatDiagnosticReporter.kt" }
            .assertFalse { file ->
                file.imports.any { import ->
                    import.name == "android.util.Log" || import.name.startsWith("android.util.Log.")
                }
            }
    }

    @Test
    fun `presentation layer reads window size classes through adaptive helper instead of raw metrics`() {
        val rawWindowImports =
            setOf(
                "androidx.compose.ui.platform.LocalConfiguration",
                "androidx.compose.ui.platform.LocalWindowInfo",
                "androidx.window.layout.WindowMetricsCalculator",
            )
        val adaptiveApiAllowedFiles =
            setOf(
                "SeshatWindowLayout.kt",
                "ArchiveListDetailScreen.kt",
            )

        mainScope
            .files
            .withPackage("net.neoturbine.seshat.presentation..")
            .assertFalse { file ->
                val usesRawMetrics = file.imports.any { import -> import.name in rawWindowImports }
                val usesAdaptiveDirectly =
                    file.nameWithExtension !in adaptiveApiAllowedFiles &&
                        file.imports.any { import ->
                            import.name.startsWith("androidx.compose.material3.adaptive.currentWindowAdaptiveInfo")
                        }
                usesRawMetrics || usesAdaptiveDirectly
            }
    }

    private fun assertNoForbiddenImports(
        packagePattern: String,
        vararg forbiddenPrefixes: String,
    ) {
        mainScope
            .files
            .withPackage(packagePattern)
            .assertFalse { file ->
                file.imports.any { import ->
                    forbiddenPrefixes.any { prefix -> import.name.startsWith(prefix) }
                }
            }
    }

    private companion object {
        val mainScope by lazy { Konsist.scopeFromProduction() }
    }
}
