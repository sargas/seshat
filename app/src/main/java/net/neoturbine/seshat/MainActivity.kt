package net.neoturbine.seshat

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import net.neoturbine.seshat.app.SeshatApplication
import net.neoturbine.seshat.domain.model.ThemePreference
import net.neoturbine.seshat.presentation.SeshatApp
import net.neoturbine.seshat.presentation.journal.JournalViewModel
import net.neoturbine.seshat.ui.theme.SeshatTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as SeshatApplication).container

        // Hold the first frame on the native launch screen until DataStore emits the saved
        // DisplayPreferences instead of passing a synchronous default (e.g. ThemePreference.SYSTEM)
        // to collectAsStateWithLifecycle. Passing a default immediately draws one frame in the
        // wrong theme when a user chose explicit Dark or Light mode, causing a visible cold-start
        // flash. DataStore reads typically resolve in <15 ms and always emit (even on IO/corruption
        // errors via emptyPreferences fallback), so this never stalls launch.
        var preferencesLoaded = false
        val contentView = findViewById<View>(android.R.id.content)
        contentView.viewTreeObserver.addOnPreDrawListener(
            object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    return if (preferencesLoaded) {
                        contentView.viewTreeObserver.removeOnPreDrawListener(this)
                        true
                    } else {
                        false
                    }
                }
            }
        )

        setContent {
            val displayPreferences by container.preferencesRepository
                .observeDisplayPreferences()
                .collectAsStateWithLifecycle(initialValue = null)

            val loadedPreferences = displayPreferences ?: return@setContent
            SideEffect {
                if (!preferencesLoaded) {
                    preferencesLoaded = true
                }
            }

            val systemDark = isSystemInDarkTheme()
            val useDarkTheme = when (loadedPreferences.themePreference) {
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
                dynamicColor = loadedPreferences.dynamicColor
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
