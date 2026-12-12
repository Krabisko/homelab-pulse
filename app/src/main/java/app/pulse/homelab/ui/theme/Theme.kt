package app.pulse.homelab.ui.theme

import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import app.pulse.homelab.container
import app.pulse.homelab.data.ThemeMode
import kotlinx.coroutines.runBlocking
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

/** Near-black surfaces for OLED panels; containers stay a few steps up so cards still read against the black. */
private fun ColorScheme.oled() = copy(
    background = Color.Black, surface = Color.Black, surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF0A0A0A), surfaceContainer = Color(0xFF111111),
    surfaceContainerHigh = Color(0xFF181818), surfaceContainerHighest = Color(0xFF202020), surfaceBright = Color(0xFF262626),
)

/** Theme from the saved settings (read once at start so the first frame is right, then followed live). */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PulseTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val repo = context.container.settings
    val s by repo.settings.collectAsState(remember { runBlocking { repo.current() } })
    val dark = when (s.themeMode) {
        ThemeMode.AUTO -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    // minSdk 37, so Material You dynamic color is always available.
    val scheme = if (dark) dynamicDarkColorScheme(context).let { if (s.oled) it.oled() else it } else dynamicLightColorScheme(context)
    // The system bar icons follow the chosen theme, not only the system's.
    (context as? ComponentActivity)?.let { a ->
        DisposableEffect(dark) {
            a.enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark },
                navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark },
            )
            onDispose {}
        }
    }
    MaterialExpressiveTheme(
        colorScheme = scheme,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}

/** Backdrop behind grouped cards on settings-style pages: tonal grey, or true black in OLED mode. */
val MaterialTheme.pageBackdrop: Color
    @Composable @ReadOnlyComposable
    get() = if (colorScheme.background == Color.Black) Color.Black else colorScheme.surfaceContainer
