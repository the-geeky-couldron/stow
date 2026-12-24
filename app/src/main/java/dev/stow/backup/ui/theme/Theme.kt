package dev.stow.backup.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import dev.stow.backup.data.prefs.ThemePreference

@Immutable
data class StowExtendedColors(
    val heroSurface: Color,
    val heroOnPrimary: Color,
    val heroOnMuted: Color,
    val heroTrackBackground: Color,
    val deltaAccent: Color,
    val deltaOnAccent: Color,
    val deltaContainer: Color,
    val deltaOnContainer: Color,
    val stripPhotos: Color,
    val stripDocs: Color,
    val stripComms: Color,
    val stripOther: Color
)

val LocalStowColors = staticCompositionLocalOf {
    StowExtendedColors(
        heroSurface = HeroSurfaceLight,
        heroOnPrimary = HeroOnPrimaryLight,
        heroOnMuted = HeroOnMutedLight,
        heroTrackBackground = HeroTrackBgLight,
        deltaAccent = OchreSecondary,
        deltaOnAccent = OnOchreSecondary,
        deltaContainer = OchreContainer,
        deltaOnContainer = OnOchreContainer,
        stripPhotos = StripPhotos,
        stripDocs = StripDocs,
        stripComms = StripComms,
        stripOther = StripOther
    )
}

private val StowLightColorScheme = lightColorScheme(
    primary = PineTealPrimary,
    onPrimary = OnPineTealPrimary,
    primaryContainer = PineTealContainer,
    onPrimaryContainer = OnPineTealContainer,
    secondary = PineTealPrimary,
    onSecondary = OnPineTealPrimary,
    secondaryContainer = SageTonalContainerLight,
    onSecondaryContainer = OnSageTonalContainerLight,
    tertiary = SlateTertiary,
    onTertiary = OnSlateTertiary,
    tertiaryContainer = SlateTertiaryContainer,
    onTertiaryContainer = OnSlateTertiaryContainer,
    background = LinenBackground,
    onBackground = ArchivalInk,
    surface = LinenBackground,
    onSurface = ArchivalInk,
    surfaceVariant = LinenSurfaceContainer,
    onSurfaceVariant = ArchivalInkMuted,
    surfaceContainerLowest = LinenSurfaceLowest,
    surfaceContainerLow = LinenSurfaceLow,
    surfaceContainer = LinenSurfaceContainer,
    surfaceContainerHigh = LinenSurfaceHigh,
    surfaceContainerHighest = LinenSurfaceHighest,
    outline = ArchivalOutline,
    outlineVariant = ArchivalHairline,
    error = ErrorRedLight,
    onError = OnErrorRedLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight
)

private val StowDarkColorScheme = darkColorScheme(
    primary = PatinaPrimaryDark,
    onPrimary = OnPatinaPrimaryDark,
    primaryContainer = PatinaContainerDark,
    onPrimaryContainer = OnPatinaContainerDark,
    secondary = PatinaPrimaryDark,
    onSecondary = OnPatinaPrimaryDark,
    secondaryContainer = SageTonalContainerDark,
    onSecondaryContainer = OnSageTonalContainerDark,
    tertiary = SlateTertiaryDark,
    onTertiary = OnSlateTertiaryDark,
    tertiaryContainer = SlateTertiaryContainerDark,
    onTertiaryContainer = OnSlateTertiaryContainerDark,
    background = BasaltBackground,
    onBackground = BasaltInk,
    surface = BasaltBackground,
    onSurface = BasaltInk,
    surfaceVariant = BasaltSurfaceContainer,
    onSurfaceVariant = BasaltInkMuted,
    surfaceContainerLowest = BasaltSurfaceLowest,
    surfaceContainerLow = BasaltSurfaceLow,
    surfaceContainer = BasaltSurfaceContainer,
    surfaceContainerHigh = BasaltSurfaceHigh,
    surfaceContainerHighest = BasaltSurfaceHighest,
    outline = BasaltOutline,
    outlineVariant = BasaltHairline,
    error = ErrorRedDark,
    onError = OnErrorRedDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark
)

@Composable
fun StowTheme(
    themePreference: ThemePreference = ThemePreference.SYSTEM,
    useDynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themePreference) {
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
    }

    val colorScheme = when {
        useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val ctx = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        }
        darkTheme -> StowDarkColorScheme
        else -> StowLightColorScheme
    }

    val extended = if (darkTheme) {
        StowExtendedColors(
            heroSurface = if (useDynamicColor) colorScheme.primaryContainer else HeroSurfaceDark,
            heroOnPrimary = if (useDynamicColor) colorScheme.onPrimaryContainer else HeroOnPrimaryDark,
            heroOnMuted = if (useDynamicColor) colorScheme.onPrimaryContainer.copy(alpha = 0.84f) else HeroOnMutedDark,
            heroTrackBackground = HeroTrackBgDark,
            deltaAccent = OchreSecondaryDark,
            deltaOnAccent = OnOchreSecondaryDark,
            deltaContainer = OchreContainerDark,
            deltaOnContainer = OnOchreContainerDark,
            stripPhotos = StripPhotos,
            stripDocs = StripDocs,
            stripComms = StripComms,
            stripOther = StripOther
        )
    } else {
        StowExtendedColors(
            heroSurface = if (useDynamicColor) colorScheme.primary else HeroSurfaceLight,
            heroOnPrimary = if (useDynamicColor) colorScheme.onPrimary else HeroOnPrimaryLight,
            heroOnMuted = if (useDynamicColor) colorScheme.onPrimary.copy(alpha = 0.86f) else HeroOnMutedLight,
            heroTrackBackground = HeroTrackBgLight,
            deltaAccent = OchreSecondary,
            deltaOnAccent = OnOchreSecondary,
            deltaContainer = OchreContainer,
            deltaOnContainer = OnOchreContainer,
            stripPhotos = StripPhotos,
            stripDocs = StripDocs,
            stripComms = StripComms,
            stripOther = StripOther
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
        }
    }

    CompositionLocalProvider(LocalStowColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = StowTypography,
            content = content
        )
    }
}

