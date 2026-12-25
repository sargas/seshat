package net.neoturbine.seshat.presentation.licenses

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import net.neoturbine.seshat.testutil.FakeOpenSourceLicensesRepository
import net.neoturbine.seshat.testutil.MainDispatcherRule
import net.neoturbine.seshat.testutil.sampleOpenSourceLibraries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OpenSourceLicensesViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `init loads libraries and supports selecting and dismissing license detail`() =
        runTest {
            val expected = sampleOpenSourceLibraries()
            val repository = FakeOpenSourceLicensesRepository(libraries = expected)
            val viewModel = OpenSourceLicensesViewModel(repository)

            assertTrue(viewModel.uiState.value.isLoading)

            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isLoading)
            assertFalse(viewModel.uiState.value.hasLoadError)
            assertEquals(expected, viewModel.uiState.value.libraries)
            assertNull(viewModel.uiState.value.selectedLibrary)

            viewModel.onIntent(OpenSourceLicensesIntent.SelectLibrary("font:jetbrains-mono"))
            assertEquals(
                "font:jetbrains-mono",
                viewModel.uiState.value.selectedLibrary
                    ?.id,
            )

            viewModel.onIntent(OpenSourceLicensesIntent.DismissLicenseDetail)
            assertNull(viewModel.uiState.value.selectedLibrary)
        }

    @Test
    fun `load failure exposes error state and RetryLoad recovers cleanly`() =
        runTest {
            val repository = FakeOpenSourceLicensesRepository(failNextLoad = true)
            val viewModel = OpenSourceLicensesViewModel(repository)

            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isLoading)
            assertTrue(viewModel.uiState.value.hasLoadError)
            assertTrue(
                viewModel.uiState.value.libraries
                    .isEmpty(),
            )

            viewModel.onIntent(OpenSourceLicensesIntent.RetryLoad)
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isLoading)
            assertFalse(viewModel.uiState.value.hasLoadError)
            assertEquals(sampleOpenSourceLibraries(), viewModel.uiState.value.libraries)
            assertEquals(2, repository.loadCount)
        }
}
