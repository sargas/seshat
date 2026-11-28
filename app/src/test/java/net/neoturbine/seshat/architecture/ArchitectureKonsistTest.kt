package net.neoturbine.seshat.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.architecture.KoArchitectureCreator.assertArchitecture
import com.lemonappdev.konsist.api.architecture.Layer
import com.lemonappdev.konsist.api.ext.list.withAnnotationNamed
import com.lemonappdev.konsist.api.ext.list.withPackage
import com.lemonappdev.konsist.api.ext.list.withParentNamed
import com.lemonappdev.konsist.api.verify.assertFalse
import com.lemonappdev.konsist.api.verify.assertTrue
import org.junit.Test

/**
 * Enforces Seshat's Decoupled MVI + Ports & Adapters architecture via Konsist.
 */
class ArchitectureKonsistTest {

    private val mainScope = Konsist.scopeFromProduction()

    @Test
    fun `clean architecture layer boundaries are strictly enforced`() {
        mainScope.assertArchitecture {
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
    }

    @Test
    fun `domain layer remains pure kotlin without android or androidx imports`() {
        mainScope
            .files
            .withPackage("net.neoturbine.seshat.domain..")
            .assertFalse { file ->
                file.imports.any { import ->
                    import.name.startsWith("android.") ||
                        import.name.startsWith("androidx.")
                }
            }
    }

    @Test
    fun `presentation layer never imports room or datastore`() {
        mainScope
            .files
            .withPackage("net.neoturbine.seshat.presentation..")
            .assertFalse { file ->
                file.imports.any { import ->
                    import.name.startsWith("androidx.room.") ||
                        import.name.startsWith("androidx.datastore.")
                }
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
    fun `view models reside in presentation and never expose mutable flows publicly`() {
        val viewModels = mainScope
            .classes()
            .withParentNamed("ViewModel")

        viewModels.assertTrue { koClass ->
            koClass.resideInPackage("net.neoturbine.seshat.presentation..") &&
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
    }

    @Test
    fun `room entities and daos reside strictly in data local package`() {
        mainScope
            .classes()
            .withAnnotationNamed("Entity")
            .assertTrue { it.resideInPackage("net.neoturbine.seshat.data.local..") }

        mainScope
            .interfaces()
            .withAnnotationNamed("Dao")
            .assertTrue { it.resideInPackage("net.neoturbine.seshat.data.local..") }
    }
}
