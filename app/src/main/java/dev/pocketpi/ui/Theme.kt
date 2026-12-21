package dev.pocketpi.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The app's Material 3 theme. Colour comes from the live web-app theme (via [D]), never from
 * system night mode or Android 12+ dynamic colour. Light/dark is decided from the painted
 * page-background luminance, so the native shell stays in step with the web app.
 */
@Composable
fun PocketTheme(
    content: @Composable () -> Unit,
) {
    val dark = D.dark
    val scheme = if (dark) {
        darkColorScheme().copy(
            background = D.bg,
            onBackground = D.text,
            surface = D.surface,
            onSurface = D.text,
            surfaceVariant = D.tonal,
            onSurfaceVariant = D.muted,
            primary = D.clay,
            onPrimary = D.onClay,
            primaryContainer = D.heroContainer,
            onPrimaryContainer = D.heroText,
            secondary = D.tonal,
            onSecondary = D.muted,
            secondaryContainer = D.selected,
            onSecondaryContainer = D.text,
            error = D.danger,
            onError = Color.White,
        )
    } else {
        lightColorScheme().copy(
            background = D.bg,
            onBackground = D.text,
            surface = D.surface,
            onSurface = D.text,
            surfaceVariant = D.tonal,
            onSurfaceVariant = D.muted,
            primary = D.clay,
            onPrimary = D.onClay,
            primaryContainer = D.heroContainer,
            onPrimaryContainer = D.heroText,
            secondary = D.tonal,
            onSecondary = D.muted,
            secondaryContainer = D.selected,
            onSecondaryContainer = D.text,
            error = D.danger,
            onError = Color.White,
        )
    }

    val typography = Typography().let { base ->
        base.copy(
            headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp),
            titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, letterSpacing = 0.1.sp),
        )
    }

    val shapes = Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(16.dp),
        large = RoundedCornerShape(24.dp),
        extraLarge = RoundedCornerShape(32.dp),
    )

    MaterialTheme(colorScheme = scheme, typography = typography, shapes = shapes, content = content)
}
