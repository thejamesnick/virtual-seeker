package dev.sms.playground

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Seeker dark: one fixed palette for every SMS app. Near-black navy surfaces that step up in light,
 * one mint accent for actions and success, cool grey for secondary text. No wallpaper-derived color,
 * so the apps look the same on every device and read as part of the Seeker, not stock Android.
 * (Same file in sms-wallet and sms-playground; keep them in sync.)
 */
object Seeker {
    val Ink = Color(0xFF0A0F14)          // background
    val Panel = Color(0xFF111821)        // cards
    val Raised = Color(0xFF17212C)       // rows inside cards, sheet
    val Well = Color(0xFF1D2935)         // inputs, proof boxes, inactive tracks
    val Line = Color(0xFF223040)         // hairlines
    val Edge = Color(0xFF34465A)         // outlines
    val Mint = Color(0xFF2EE6B6)         // the accent
    val MintInk = Color(0xFF00271D)      // text on mint
    val MintDeep = Color(0xFF0E3A31)     // tinted mint wells
    val Text = Color(0xFFE9EFF4)
    val Muted = Color(0xFF94A5B4)        // 7:1 on Panel
    val Danger = Color(0xFFFF7D7D)
    val Glass = Color(0xB80F1620)        // cards over the backdrop: Panel, 72% opaque

    /** The Seeker wallpaper's gradient (navy top, near-black middle, teal bottom), darkened for reading. */
    val Backdrop = Brush.verticalGradient(
        0f to Color(0xFF03213A), 0.38f to Color(0xFF0A0D18), 0.72f to Color(0xFF141A2C), 1f to Color(0xFF0B3445),
    )
}

private val SeekerColors = darkColorScheme(
    primary = Seeker.Mint, onPrimary = Seeker.MintInk,
    primaryContainer = Seeker.MintDeep, onPrimaryContainer = Color(0xFFA6F7DF),
    secondary = Color(0xFF9DB7CB), onSecondary = Color(0xFF0B1B26),
    secondaryContainer = Seeker.Well, onSecondaryContainer = Seeker.Text,
    tertiary = Seeker.Mint, onTertiary = Seeker.MintInk,
    background = Seeker.Ink, onBackground = Seeker.Text,
    surface = Seeker.Ink, onSurface = Seeker.Text,
    surfaceVariant = Seeker.Well, onSurfaceVariant = Seeker.Muted,
    surfaceContainerLowest = Seeker.Ink, surfaceContainerLow = Seeker.Panel,
    surfaceContainer = Seeker.Panel, surfaceContainerHigh = Seeker.Raised, surfaceContainerHighest = Seeker.Well,
    inverseSurface = Seeker.Text, inverseOnSurface = Seeker.Ink, inversePrimary = Color(0xFF006B53),
    outline = Seeker.Edge, outlineVariant = Seeker.Line,
    error = Seeker.Danger, onError = Color(0xFF3B0A0A),
    errorContainer = Color(0xFF4A1616), onErrorContainer = Color(0xFFFFD9D9),
    scrim = Color.Black,
)

private val SeekerType = Typography().run {
    copy(
        displaySmall = displaySmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp, fontFeatureSettings = "tnum"),
        headlineLarge = headlineLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.25).sp),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

/**
 * [backdrop] paints the wallpaper gradient behind the screen; off for the approval sheet, which floats
 * over the app that asked.
 */
@Composable
fun SeekerTheme(backdrop: Boolean = true, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = SeekerColors, typography = SeekerType) {
        if (backdrop) Box(Modifier.fillMaxSize().background(Seeker.Backdrop)) { content() } else content()
    }
}

/** Addresses, signatures and hashes: monospace with tabular figures, for data only. */
val DataStyle: TextStyle
    @Composable get() = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum")

/** Mint pill on a dark track: the Seeker-style single-choice switch. 48dp tall, each option a radio. */
@Composable
fun PillToggle(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Row(
        modifier
            .fillMaxWidth()
            .background(Seeker.Well, CircleShape)
            .border(1.dp, Seeker.Line, CircleShape)
            .padding(4.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            val bg by animateColorAsState(if (on) Seeker.Mint else Color.Transparent, label = "pill")
            val fg by animateColorAsState(if (on) Seeker.MintInk else Seeker.Muted, label = "pillText")
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .background(bg, CircleShape)
                    .selectable(selected = on, enabled = enabled, role = Role.RadioButton, onClick = { if (!on) onSelect(i) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = fg)
            }
        }
    }
}

/** A dark card with a hairline edge: the one container style used across the apps. */
fun Modifier.seekerCard(radius: androidx.compose.ui.unit.Dp = 24.dp) =
    this.background(Seeker.Glass, androidx.compose.foundation.shape.RoundedCornerShape(radius))
        .border(1.dp, Seeker.Line, androidx.compose.foundation.shape.RoundedCornerShape(radius))

/** Compact screen header: bold title, one muted line. Goes first in the screen's list, so it scrolls away. */
@Composable
fun SeekerHeader(title: String, subtitle: String) {
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium, color = Seeker.Text)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Seeker.Muted)
    }
}

/** Keeps the clock and icons readable over scrolled content: the backdrop's top color under the status bar. */
@Composable
fun StatusBarScrim() {
    Box(
        Modifier.fillMaxWidth()
            .windowInsetsTopHeight(androidx.compose.foundation.layout.WindowInsets.statusBars)
            .background(Color(0xF203213A)),
    )
}
