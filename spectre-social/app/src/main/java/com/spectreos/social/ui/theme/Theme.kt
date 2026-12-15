package com.spectreos.social.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val MatteBlack = Color(0xFF050608)
val ObsidianSurface = Color(0xFF0E1016)
val ObsidianCard = Color(0xFF151821)
val MetallicGold = Color(0xFFF5B027)
val BrushedGold = Color(0xFFC98212)
val SoftGold = Color(0xFFFDE68A)
val TextPrimary = Color(0xFFF3F4F6)
val TextMuted = Color(0xFF9CA3AF)
val DangerRed = Color(0xFFEF4444)

private val SpectreDarkColors = darkColorScheme(
    primary = MetallicGold,
    onPrimary = MatteBlack,
    secondary = BrushedGold,
    onSecondary = MatteBlack,
    background = MatteBlack,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = ObsidianCard,
    onSurfaceVariant = TextMuted,
    error = DangerRed,
)

@Composable
fun SpectreSocialTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SpectreDarkColors,
        content = content
    )
}
