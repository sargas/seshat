package net.neoturbine.seshat

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import net.neoturbine.seshat.app.SeshatApplication
import net.neoturbine.seshat.domain.model.DisplayPreferences
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.presentation.SeshatApp
import net.neoturbine.seshat.presentation.journal.JournalViewModel
import net.neoturbine.seshat.ui.theme.SeshatTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as SeshatApplication).container

        setContent {
            val displayPreferences by container.preferencesRepository
                .observeDisplayPreferences()
                .collectAsStateWithLifecycle(initialValue = DisplayPreferences())

            val systemDark = isSystemInDarkTheme()
            val useDarkTheme = when (displayPreferences.themePreference) {
                ThemePreference.SYSTEM -> systemDark
                ThemePreference.LIGHT -> false
                ThemePreference.DARK -> true
            }

            DisposableEffect(useDarkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = if (useDarkTheme) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (useDarkTheme) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    }
                )
                onDispose {}
            }

            SeshatTheme(
                darkTheme = useDarkTheme,
                dynamicColor = displayPreferences.dynamicColor
            ) {
                val journalViewModel: JournalViewModel = viewModel(
                    factory = container.journalViewModelFactory()
                )
                SeshatApp(
                    viewModel = journalViewModel,
                    monthlyReflectionViewModelFactory = container.monthlyReflectionViewModelFactory(),
                    archiveViewModelFactory = container.archiveViewModelFactory(),
                    settingsViewModelFactory = container.settingsViewModelFactory()
                )
            }
        }
    }
}
