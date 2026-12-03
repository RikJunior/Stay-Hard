package com.stayhard.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.stayhard.app.data.settings.ThemeMode

object Dimens {
    val ScreenPadding = 20.dp
    val CardPadding = 16.dp
    val Gap = 12.dp
}

private val StayHardShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
)

private val DarkScheme = darkColorScheme(
    primary = Ember,
    onPrimary = Pure,
    background = Ink,
    onBackground = Bone,
    surface = Ink,
    onSurface = Bone,
    surfaceVariant = Slate,
    onSurfaceVariant = Ash,
    surfaceContainer = Graphite,
    surfaceContainerHigh = Slate,
    outline = Line,
    outlineVariant = Line,
)

private val LightScheme = lightColorScheme(
    primary = EmberDeep,
    onPrimary = Pure,
    background = Paper,
    onBackground = InkText,
    surface = Paper,
    onSurface = InkText,
    surfaceVariant = Mist,
    onSurfaceVariant = AshLight,
    surfaceContainer = Pure,
    surfaceContainerHigh = Mist,
    outline = LineLight,
    outlineVariant = LineLight,
)

@Composable
fun StayHardTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(
        colorScheme = if (dark) DarkScheme else LightScheme,
        typography = StayHardTypography,
        shapes = StayHardShapes,
        content = content,
    )
}
