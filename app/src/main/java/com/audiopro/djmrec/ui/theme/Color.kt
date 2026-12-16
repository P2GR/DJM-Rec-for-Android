package com.audiopro.djmrec.ui.theme

import androidx.compose.ui.graphics.Color

// ── Palette ──────────────────────────────────────────────────────────────────────
// Brand palette: every functional pair passes WCAG AA on dark surfaces. Consume the
// SEMANTIC roles below or MaterialTheme.colorScheme, not these raw values, so meaning
// never drifts between screens.

val BackgroundDark = Color(0xFF101416)
val SurfaceDark = Color(0xFF1B2125)
val SurfaceVariantDark = Color(0xFF293238)
val TextPrimary = Color(0xFFF5F6FA)
val TextSecondary = Color(0xFF9AA1B2)

// Tonal steps around the surfaces above for Material's container roles, so no component falls
// back to Material's purple-tinted greys. Menus, dialogs and snackbars sit a step above the cards.
val SurfaceLowestDark = Color(0xFF0B0E10)
val SurfaceHighDark = Color(0xFF242C31)
val SurfaceBrightDark = Color(0xFF323C43)

/** Selected chips, tonal buttons and slider rails: mint over a card, like the Live screen's chosen platform. */
val SelectedContainer = Color(0xFF16443A)

// Mint = armed / ready / connected. Amber = warning / attention.
// Red = on air & recording (and destructive). Keep the three roles separate.
val AccentGreen = Color(0xFF00E5A0)
val AccentAmber = Color(0xFFFFC93C)
val AccentRed = Color(0xFFFF4D4D)

/** On-air / recording status color. */
val StatusLive = AccentRed

/** Hairlines, tile borders and dividers (white at 25%). */
val OutlineSubtle = Color(0x40F5F6FA)

// Waveform spectrum colors (data visualization only, not general accents).
val WaveformLow = Color(0xFFFF315E)
val WaveformMid = Color(0xFF29F19C)
val WaveformHigh = Color(0xFF25A7FF)

// Recorded tracks in the set editor's lanes (data visualization only); the set stays mint, the mic amber.
val TrackColors = listOf(Color(0xFF25A7FF), Color(0xFFA78BFA), Color(0xFFF778BA), Color(0xFF67E8F9))

// CDJ-3000 "3Band" waveform: rekordbox's colour for each set of bands reaching a height.
val WaveformCdjLow = Color(0xFF0055E1)
val WaveformCdjMid = Color(0xFFFFA600)
val WaveformCdjHi = Color(0xFFFFFFFF)
val WaveformCdjLowMid = Color(0xFFB4690A)
val WaveformCdjLowHi = Color(0xFFD2DCFA)
val WaveformCdjMidHi = Color(0xFFFFF0D7)
val WaveformCdjAll = Color(0xFFF5EBD7)

// VU meter gradient stops (green -> amber -> red as level approaches 0 dBFS).
val MeterGreen = AccentGreen
val MeterAmber = AccentAmber
val MeterRed = AccentRed
