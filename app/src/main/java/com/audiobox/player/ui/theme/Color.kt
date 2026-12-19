package com.audiobox.player.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.lerp

// Apple Music Inspired Dark Palette
private val backgroundState = mutableStateOf(Color(0xFF002D2A))
private val surfaceState = mutableStateOf(Color(0xFF121212))
private val elevatedState = mutableStateOf(Color(0xFF1C1C1E))
private val highlightState = mutableStateOf(Color(0xFF2C2C2E))
private val borderState = mutableStateOf(Color(0x1FFFFFFF))
private val accentState = mutableStateOf(Color(0xFF64D8CB))
private val secondaryAccentState = mutableStateOf(Color(0xFF26A69A))
private val primaryTextState = mutableStateOf(Color.White)
private val secondaryTextState = mutableStateOf(Color(0xFF98989D))
private val mutedTextState = mutableStateOf(Color(0xFF636366))
private val tertiaryTextState = mutableStateOf(Color(0xFF48484A))
val DarkBackground get() = backgroundState.value
val DarkSurface get() = surfaceState.value
val DarkSurfaceElevated get() = elevatedState.value
val DarkSurfaceHighlight get() = highlightState.value
val DarkCardBorder get() = borderState.value

// Signature Apple Music Pink-Red Accent with Audiobox identity
val AudioboxAccent get() = accentState.value
val AudioboxSecondary get() = secondaryAccentState.value
val AudioboxGold = Color(0xFFFFD60A)            // Hi-Res gold badge accent

// Crisp White & Apple Gray Typography
val TextPrimary get() = primaryTextState.value
val TextSecondary get() = secondaryTextState.value
val TextMuted get() = mutedTextState.value
val TextTertiary get() = tertiaryTextState.value

internal fun setAudioboxPalette(light: Boolean, artworkPalette: AppThemeState) {
    if (light) {
        backgroundState.value = Color(0xFFF7F7F8)
        surfaceState.value = lerp(Color.White, artworkPalette.accent, 0.025f)
        elevatedState.value = lerp(Color(0xFFEFEFF1), artworkPalette.accent, 0.05f)
        highlightState.value = lerp(Color(0xFFE2E2E7), artworkPalette.accent, 0.08f)
        borderState.value = Color(0x1F000000)
        primaryTextState.value = Color(0xFF17171B)
        secondaryTextState.value = Color(0xFF57575F)
        mutedTextState.value = Color(0xFF74747C)
        tertiaryTextState.value = Color(0xFF96969D)
    } else {
        backgroundState.value = artworkPalette.dark
        surfaceState.value = lerp(Color(0xFF121212), artworkPalette.dark, 0.24f)
        elevatedState.value = lerp(Color(0xFF1C1C1E), artworkPalette.dark, 0.30f)
        highlightState.value = lerp(Color(0xFF2C2C2E), artworkPalette.accent, 0.16f)
        borderState.value = Color(0x1FFFFFFF)
        primaryTextState.value = Color.White
        secondaryTextState.value = Color(0xFF98989D)
        mutedTextState.value = Color(0xFF636366)
        tertiaryTextState.value = Color(0xFF48484A)
    }
    accentState.value = artworkPalette.accent
    secondaryAccentState.value = artworkPalette.primary
}
