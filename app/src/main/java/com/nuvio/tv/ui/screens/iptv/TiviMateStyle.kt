package com.nuvio.tv.ui.screens.iptv

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.nuvio.tv.domain.model.IptvColorStyle

/**
 * Colour set used by the TiviMate-inspired IPTV surfaces and the far-left sidebar.
 * Layout is identical across palettes; only colours differ.
 */
@Immutable
internal data class TiviMatePalette(
    val background: Color,
    val panelBackground: Color,
    val headerBackground: Color,
    val overlayBackground: Color,
    val overlayGroupsBackground: Color,
    val overlayEpgBackground: Color,
    val cellSurface: Color,
    val cellLiveSurface: Color,
    val cellFillerSurface: Color,
    val focusSurface: Color,
    val focusContent: Color,
    val focusSubContent: Color,
    val selectedSurface: Color,
    val divider: Color,
    val subtleDivider: Color,
    val cardPlaceholder: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val playingAccent: Color,
    val nowLine: Color,
    val ratingBg: Color,
    val ratingText: Color,
    val sidebarSurface: Color,
    val sidebarSelectedSurface: Color,
    val sidebarCollapsedSelectedBg: Color,
    val sidebarEdgeDivider: Color,
    val sidebarTextDefault: Color,
    val sidebarIconMuted: Color,
)

internal object TiviMatePalettes {
    /** Slightly blue-tinted slate greys (TiviMate-like). */
    val BlueGrey = TiviMatePalette(
        background = Color(0xFF131619),
        panelBackground = Color(0xFF191D23),
        headerBackground = Color(0xFF171C22),
        overlayBackground = Color(0xEB131619),
        overlayGroupsBackground = Color(0xF2191E24),
        overlayEpgBackground = Color(0xDE161B21),
        cellSurface = Color(0xFF1C2128),
        cellLiveSurface = Color(0xFF232D38),
        cellFillerSurface = Color(0xFF161A1F),
        focusSurface = Color(0xFFE4E7EB),
        focusContent = Color(0xFF111518),
        focusSubContent = Color(0xFF39424E),
        selectedSurface = Color(0xFF262F3A),
        divider = Color(0x1AFFFFFF),
        subtleDivider = Color(0x0EFFFFFF),
        cardPlaceholder = Color(0xFF1D232A),
        textPrimary = Color(0xFFF1F4F8),
        textSecondary = Color(0xFF9AA5B1),
        textMuted = Color(0xFF6B7785),
        accent = Color(0xFF38BDF8),
        playingAccent = Color(0xFF38BDF8),
        nowLine = Color(0xFFEF4444),
        ratingBg = Color(0xD9111518),
        ratingText = Color(0xFFFBBF24),
        sidebarSurface = Color(0xFF192433),
        sidebarSelectedSurface = Color(0xFF25374D),
        sidebarCollapsedSelectedBg = Color(0x1AFFFFFF),
        sidebarEdgeDivider = Color(0x1AFFFFFF),
        sidebarTextDefault = Color(0xFFB4BDC6),
        sidebarIconMuted = Color(0xFF8B949E),
    )

    /** Neutral deep blacks matching the original app look. */
    val DeepBlack = TiviMatePalette(
        background = Color(0xFF000000),
        panelBackground = Color(0xFF060606),
        headerBackground = Color(0xFF050505),
        overlayBackground = Color(0xEB000000),
        overlayGroupsBackground = Color(0xF2060606),
        overlayEpgBackground = Color(0xDE050505),
        cellSurface = Color(0xFF141414),
        cellLiveSurface = Color(0xFF222222),
        cellFillerSurface = Color(0xFF0A0A0A),
        focusSurface = Color(0xFFF2F2F2),
        focusContent = Color(0xFF0D0D0D),
        focusSubContent = Color(0xFF3A3A3A),
        selectedSurface = Color(0xFF1F1F1F),
        divider = Color(0x1AFFFFFF),
        subtleDivider = Color(0x0EFFFFFF),
        cardPlaceholder = Color(0xFF121212),
        textPrimary = Color(0xFFFFFFFF),
        textSecondary = Color(0xFFB3B3B3),
        textMuted = Color(0xFF7A7A7A),
        accent = Color(0xFF38BDF8),
        playingAccent = Color(0xFF38BDF8),
        nowLine = Color(0xFFEF4444),
        ratingBg = Color(0xD9000000),
        ratingText = Color(0xFFFBBF24),
        sidebarSurface = Color(0xFF000000),
        sidebarSelectedSurface = Color(0xFF1E1E1E),
        sidebarCollapsedSelectedBg = Color.Transparent,
        sidebarEdgeDivider = Color.Transparent,
        sidebarTextDefault = Color(0xFFB3B3B3),
        sidebarIconMuted = Color(0xFF808080),
    )

    fun forStyle(
        style: IptvColorStyle,
        appAccent: Color? = null
    ): TiviMatePalette = when (style) {
        IptvColorStyle.TIVIMATE -> BlueGrey
        IptvColorStyle.DEEP_BLACK -> if (appAccent != null) {
            DeepBlack.copy(accent = appAccent, playingAccent = appAccent)
        } else {
            DeepBlack
        }
    }
}

/** Provided once at the app root (MainActivity) from the user's Appearance setting. */
internal val LocalTiviMatePalette = staticCompositionLocalOf { TiviMatePalettes.BlueGrey }

/**
 * Shared visual tokens & pre-allocated shapes for the TiviMate-inspired IPTV surfaces
 * (Live TV Guide, Fullscreen Channel/Groups Overlay, Movies & Series browsers).
 *
 * Colours resolve from [LocalTiviMatePalette] so the user can switch between the blue-grey
 * TiviMate ambiance and the original deep-black look without changing any layout.
 *
 * Pre-allocating shapes avoids per-row / per-cell allocations during fast D-pad scrolling
 * on constrained TV boxes (e.g. 32-bit ARM Fire TV).
 */
internal object TiviMateStyle {
    val palette: TiviMatePalette
        @Composable @ReadOnlyComposable get() = LocalTiviMatePalette.current

    val Background: Color @Composable @ReadOnlyComposable get() = palette.background
    val PanelBackground: Color @Composable @ReadOnlyComposable get() = palette.panelBackground
    val HeaderBackground: Color @Composable @ReadOnlyComposable get() = palette.headerBackground
    val OverlayBackground: Color @Composable @ReadOnlyComposable get() = palette.overlayBackground
    val OverlayGroupsBackground: Color @Composable @ReadOnlyComposable get() = palette.overlayGroupsBackground
    val OverlayEpgBackground: Color @Composable @ReadOnlyComposable get() = palette.overlayEpgBackground

    val CellSurface: Color @Composable @ReadOnlyComposable get() = palette.cellSurface
    val CellLiveSurface: Color @Composable @ReadOnlyComposable get() = palette.cellLiveSurface
    val CellFillerSurface: Color @Composable @ReadOnlyComposable get() = palette.cellFillerSurface

    val FocusSurface: Color @Composable @ReadOnlyComposable get() = palette.focusSurface
    val FocusContent: Color @Composable @ReadOnlyComposable get() = palette.focusContent
    val FocusSubContent: Color @Composable @ReadOnlyComposable get() = palette.focusSubContent
    val SelectedSurface: Color @Composable @ReadOnlyComposable get() = palette.selectedSurface

    val Divider: Color @Composable @ReadOnlyComposable get() = palette.divider
    val SubtleDivider: Color @Composable @ReadOnlyComposable get() = palette.subtleDivider
    val CardPlaceholder: Color @Composable @ReadOnlyComposable get() = palette.cardPlaceholder

    val TextPrimary: Color @Composable @ReadOnlyComposable get() = palette.textPrimary
    val TextSecondary: Color @Composable @ReadOnlyComposable get() = palette.textSecondary
    val TextMuted: Color @Composable @ReadOnlyComposable get() = palette.textMuted

    val Accent: Color @Composable @ReadOnlyComposable get() = palette.accent
    val PlayingAccent: Color @Composable @ReadOnlyComposable get() = palette.playingAccent
    val NowLine: Color @Composable @ReadOnlyComposable get() = palette.nowLine
    val RatingBg: Color @Composable @ReadOnlyComposable get() = palette.ratingBg
    val RatingText: Color @Composable @ReadOnlyComposable get() = palette.ratingText

    val ShapeXs = RoundedCornerShape(3.dp)
    val ShapeSm = RoundedCornerShape(5.dp)
    val ShapeMd = RoundedCornerShape(8.dp)
    val ShapePill = RoundedCornerShape(999.dp)
}
