package io.github.ksvxydv.bunkmath

import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import io.github.ksvxydv.bunkmath.data.preferences.ThemeMode
import io.github.ksvxydv.bunkmath.ui.components.motion.LocalThemeTransitionController
import io.github.ksvxydv.bunkmath.ui.components.motion.ThemeTransitionController
import io.github.ksvxydv.bunkmath.ui.navigation.BunkMathNavShell
import io.github.ksvxydv.bunkmath.ui.settings.SettingsViewModel
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathTheme
import io.github.ksvxydv.bunkmath.ui.theme.CosmosLightBg
import io.github.ksvxydv.bunkmath.ui.theme.ObsidianBlack

/** Single-activity host for the BunkMath Compose navigation shell. */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val settingsViewModel: SettingsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settingsState by settingsViewModel.uiState.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val settledDarkTheme = when (settingsState.themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            val themeTransitionController = remember {
                ThemeTransitionController(initialDark = settledDarkTheme)
            }
            val effectiveThemeMix = themeTransitionController.overrideThemeMix
                ?: if (settledDarkTheme) 1f else 0f
            val useDarkChrome = effectiveThemeMix >= 0.5f

            val view = LocalView.current
            LaunchedEffect(useDarkChrome) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !useDarkChrome
                controller.isAppearanceLightNavigationBars = !useDarkChrome
            }
            SideEffect {
                val bgColor = when {
                    effectiveThemeMix <= 0.001f -> CosmosLightBg
                    effectiveThemeMix >= 0.999f -> ObsidianBlack
                    else -> lerp(CosmosLightBg, ObsidianBlack, effectiveThemeMix)
                }
                window.setBackgroundDrawable(ColorDrawable(bgColor.toArgb()))
            }

            CompositionLocalProvider(
                LocalThemeTransitionController provides themeTransitionController,
            ) {
                BunkMathTheme(
                    darkTheme = useDarkChrome,
                    darkThemeMix = effectiveThemeMix,
                ) {
                    BunkMathNavShell(settingsViewModel = settingsViewModel)
                }
            }
        }
    }
}
