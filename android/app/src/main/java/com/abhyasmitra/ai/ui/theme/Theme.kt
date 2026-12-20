package com.abhyasmitra.ai.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.abhyasmitra.ai.domain.model.ThemeMode

private val LightColors = lightColorScheme(
    primary = Navy,
    onPrimary = SurfaceLight,
    primaryContainer = MistBlue,
    onPrimaryContainer = Navy,
    secondary = Teal,
    onSecondary = SurfaceLight,
    secondaryContainer = ColorTokens.TealContainerLight,
    onSecondaryContainer = TealDark,
    tertiary = SoftBlue,
    onTertiary = SurfaceLight,
    tertiaryContainer = ColorTokens.BlueContainerLight,
    onTertiaryContainer = NavyMuted,
    background = BackgroundLight,
    onBackground = TextPrimaryLight,
    surface = SurfaceLight,
    onSurface = TextPrimaryLight,
    surfaceVariant = ColorTokens.SurfaceVariantLight,
    onSurfaceVariant = TextSecondaryLight,
    outline = OutlineLight,
    outlineVariant = ColorTokens.OutlineVariantLight,
    error = ErrorRed,
    onError = SurfaceLight,
    errorContainer = ErrorContainer,
    onErrorContainer = ErrorRed,
)

private val DarkColors = darkColorScheme(
    primary = PrimaryDark,
    onPrimary = Navy,
    primaryContainer = ColorTokens.NavyContainerDark,
    onPrimaryContainer = ColorTokens.BlueContainerLight,
    secondary = ColorTokens.TealDarkTheme,
    onSecondary = Navy,
    secondaryContainer = ColorTokens.TealContainerDark,
    onSecondaryContainer = ColorTokens.TealDarkTheme,
    tertiary = ColorTokens.SoftBlueDark,
    onTertiary = Navy,
    tertiaryContainer = ColorTokens.BlueContainerDark,
    onTertiaryContainer = ColorTokens.BlueContainerLight,
    background = BackgroundDark,
    onBackground = TextPrimaryDark,
    surface = SurfaceDark,
    onSurface = TextPrimaryDark,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = TextSecondaryDark,
    outline = OutlineDark,
    outlineVariant = ColorTokens.OutlineVariantDark,
    error = ColorTokens.ErrorDarkTheme,
    onError = Navy,
    errorContainer = ColorTokens.ErrorContainerDark,
    onErrorContainer = ColorTokens.ErrorDarkTheme,
)

object ColorTokens {
    val TealContainerLight = androidx.compose.ui.graphics.Color(0xFFD9F5EF)
    val BlueContainerLight = androidx.compose.ui.graphics.Color(0xFFE4EDFF)
    val SurfaceVariantLight = androidx.compose.ui.graphics.Color(0xFFEEF2F7)
    val OutlineVariantLight = androidx.compose.ui.graphics.Color(0xFFE9EEF5)
    val NavyContainerDark = androidx.compose.ui.graphics.Color(0xFF263B5B)
    val TealDarkTheme = androidx.compose.ui.graphics.Color(0xFF6EE7D8)
    val TealContainerDark = androidx.compose.ui.graphics.Color(0xFF0F3F3A)
    val SoftBlueDark = androidx.compose.ui.graphics.Color(0xFF8FB6FF)
    val BlueContainerDark = androidx.compose.ui.graphics.Color(0xFF1E3355)
    val OutlineVariantDark = androidx.compose.ui.graphics.Color(0xFF22314A)
    val ErrorDarkTheme = androidx.compose.ui.graphics.Color(0xFFFCA5A5)
    val ErrorContainerDark = androidx.compose.ui.graphics.Color(0xFF4C1D1D)
}

@Composable
fun AbhyasMitraTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colors = if (darkTheme) DarkColors else LightColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        val context = LocalContext.current
        SideEffect {
            val window = (context as? Activity)?.window ?: return@SideEffect
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
            }
        }
    }
    MaterialTheme(
        colorScheme = colors,
        typography = AppTypography,
        content = content,
    )
}
