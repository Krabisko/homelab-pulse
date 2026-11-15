package app.pulse.homelab.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext

/** Up/down colors. Green and red are nudged toward the wallpaper's primary so they sit in the palette. */
@Immutable
data class StatusColors(
    val up: Color,
    val onUp: Color,
    val upContainer: Color,
    val onUpContainer: Color,
    val down: Color,
    val onDown: Color,
    val downContainer: Color,
    val onDownContainer: Color,
)

private fun statusColors(scheme: ColorScheme, dark: Boolean): StatusColors {
    val green = if (dark) Color(0xFF7DDC8F) else Color(0xFF1B6D33)
    val greenContainer = if (dark) Color(0xFF0F5226) else Color(0xFFA6F5B4)
    val onGreenContainer = if (dark) Color(0xFFA6F5B4) else Color(0xFF00210A)
    val h = 0.15f
    return StatusColors(
        up = lerp(green, scheme.primary, h),
        onUp = if (dark) Color(0xFF00391A) else Color.White,
        upContainer = lerp(greenContainer, scheme.primaryContainer, h),
        onUpContainer = lerp(onGreenContainer, scheme.onPrimaryContainer, h),
        down = scheme.error,
        onDown = scheme.onError,
        downContainer = scheme.errorContainer,
        onDownContainer = scheme.onErrorContainer,
    )
}

val MaterialTheme.statusColors: StatusColors
    @Composable @ReadOnlyComposable
    get() = statusColors(colorScheme, dark = colorScheme.surface.luminance() < 0.5f)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PulseTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val context = LocalContext.current
    // minSdk 37, so Material You dynamic color is always available.
    val scheme = if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    MaterialExpressiveTheme(
        colorScheme = scheme,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}
