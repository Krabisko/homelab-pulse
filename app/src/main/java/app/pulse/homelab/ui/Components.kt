@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.pulse.homelab.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

/** Filled, rounded field without the underline: the form look of Material 3 Expressive, on a tonal background. */
@Composable
fun PulseTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    singleLine: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    val none = Color.Transparent
    TextField(
        value = value, onValueChange = onValueChange, modifier = modifier,
        label = label, placeholder = placeholder, supportingText = supportingText,
        isError = isError, singleLine = singleLine, keyboardOptions = keyboardOptions, visualTransformation = visualTransformation,
        shape = RoundedCornerShape(20.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceBright,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            errorContainerColor = MaterialTheme.colorScheme.errorContainer,
            focusedIndicatorColor = none, unfocusedIndicatorColor = none, errorIndicatorColor = none, disabledIndicatorColor = none,
        ),
    )
}

/** A connected row of toggle buttons: pick one option. */
@Composable
fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, o ->
            ToggleButton(
                checked = selected == o,
                onCheckedChange = { onSelect(o) },
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                modifier = Modifier.weight(1f),
            ) { Text(label(o), maxLines = 1) }
        }
    }
}

/** A screen opened from another one: the same large collapsing bar as the main screens, with a back arrow. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SubPage(title: String, onBack: () -> Unit, content: @Composable (androidx.compose.foundation.layout.PaddingValues) -> Unit) {
    val scroll = androidx.compose.material3.TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    androidx.compose.material3.Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            androidx.compose.material3.LargeFlexibleTopAppBar(
                title = { Text(title, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                navigationIcon = {
                    androidx.compose.material3.IconButton(onClick = onBack) {
                        androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(app.pulse.homelab.R.drawable.ic_arrow_back), "Back")
                    }
                },
                scrollBehavior = scroll,
            )
        },
        content = content,
    )
}

/** Rows of a lazy list that move, fade in and fade out with the expressive motion springs when the list changes. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun androidx.compose.foundation.lazy.LazyItemScope.itemMotion(): Modifier = Modifier.animateItem(
    fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
    placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
    fadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
)

/** Show and hide with the expressive springs: size on the spatial spring, fades on the effects spring. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveVisibility(visible: Boolean, modifier: Modifier = Modifier, content: @Composable androidx.compose.animation.AnimatedVisibilityScope.() -> Unit) {
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntSize>()
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    androidx.compose.animation.AnimatedVisibility(
        visible, modifier,
        enter = androidx.compose.animation.fadeIn(fade) + androidx.compose.animation.expandVertically(spatial),
        exit = androidx.compose.animation.fadeOut(fade) + androidx.compose.animation.shrinkVertically(spatial),
        content = content,
    )
}

/**
 * Vibration taps through the view's own haptic feedback, so Android's touch feedback switch and its strength setting
 * (Settings > Sound & vibration) apply on top of the Pulse switch.
 */
class Haptics(private val view: android.view.View?, val enabled: Boolean) {
    /** A hold was recognised. */
    fun hold() = go(android.view.HapticFeedbackConstants.LONG_PRESS)
    /** A small step, such as moving something one place. */
    fun tick() = go(android.view.HapticFeedbackConstants.CLOCK_TICK)
    fun confirm() = go(android.view.HapticFeedbackConstants.CONFIRM)
    fun reject() = go(android.view.HapticFeedbackConstants.REJECT)
    private fun go(kind: Int) { if (enabled) view?.performHapticFeedback(kind) }
}

val LocalHaptics = androidx.compose.runtime.staticCompositionLocalOf { Haptics(null, false) }

@Composable
fun rememberHaptics(enabled: Boolean): Haptics {
    val view = androidx.compose.ui.platform.LocalView.current
    return androidx.compose.runtime.remember(view, enabled) { Haptics(view, enabled) }
}

/**
 * Makes [haptics] the one switch for vibration below it: Pulse's own taps, and also the long-press buzz Compose adds to
 * every hold, which would otherwise ignore the Pulse setting.
 */
@Composable
fun ProvideHaptics(haptics: Haptics, content: @Composable () -> Unit) {
    val system = androidx.compose.ui.platform.LocalHapticFeedback.current
    val gated = androidx.compose.runtime.remember(system, haptics.enabled) {
        if (haptics.enabled) system else object : androidx.compose.ui.hapticfeedback.HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: androidx.compose.ui.hapticfeedback.HapticFeedbackType) {}
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(
        LocalHaptics provides haptics, androidx.compose.ui.platform.LocalHapticFeedback provides gated, content = content,
    )
}
