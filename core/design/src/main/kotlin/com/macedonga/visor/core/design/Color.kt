package com.macedonga.visor.core.design

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Skynet: black with dark warm greys, and its red. [accent] is what is on or moving (a switch, a slider, progress,
 * the HUD corners); [signal] marks state (recording, live, critical battery, errors), lighter so the two stay apart.
 */
@Immutable
data class VisorColors(
    val canvas: Color = Color(0xFF000000),
    val surface: Color = Color(0xFF141011),
    val raised: Color = Color(0xFF1B1517),
    val control: Color = Color(0xFF2F2527),
    val hairline: Color = Color(0x24FF2D1F),
    val textPrimary: Color = Color(0xFFFFFFFF),
    val textSecondary: Color = Color(0xFFA39698),
    val textTertiary: Color = Color(0xFF8F8284),
    val accent: Color = Color(0xFFFF2D1F),
    val signal: Color = Color(0xFFFF6A5C),
    /** The glasses' light: Skynet's red glow, from its rim to its pale core, and the cold of glasses far away. */
    val lightWarm: Color = Color(0xFFFF5A3C),
    val lightNeutral: Color = Color(0xFFFFD6CF),
    val lightCold: Color = Color(0xFFC9A3A6),
)

val LocalVisorColors = staticCompositionLocalOf { VisorColors() }
