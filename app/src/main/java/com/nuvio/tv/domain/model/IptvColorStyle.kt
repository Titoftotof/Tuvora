package com.nuvio.tv.domain.model

/**
 * Colour ambiance applied to the TiviMate-style IPTV surfaces (Live TV guide, channel overlay,
 * Movies/Series browsers) and the far-left sidebar. Only colours change — layout is shared.
 */
enum class IptvColorStyle {
    /** Slightly blue-tinted slate greys, TiviMate-like. */
    TIVIMATE,

    /** Neutral, deep-black surfaces matching the original Tuvora/Nuvio look. */
    DEEP_BLACK;

    companion object {
        val Default = TIVIMATE

        fun fromName(name: String?): IptvColorStyle =
            entries.firstOrNull { it.name == name } ?: Default
    }
}
