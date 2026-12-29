package com.nuvio.tv.ui.screens.iptv

import com.nuvio.tv.core.iptv.XtreamAccount

/**
 * Fix 1 (sticky provider): which account the hub lands on.
 *
 * The in-session choice wins; a fresh entry (current == null) restores the remembered provider —
 * but only while that account still exists AND is enabled. Otherwise the first ENABLED account
 * (the pre-fix behavior): a remembered id whose playlist was deleted or toggled off must fall
 * back, never resurrect. Content-type clamping (a section the account has disabled) stays the
 * caller's job — this only decides WHICH account.
 */
internal fun resolveStickyAccount(
    current: String?,
    remembered: String?,
    accounts: List<XtreamAccount>,
): String? {
    val enabled = accounts.filter { it.availableOnDevice }
    return (current ?: remembered)?.takeIf { id -> enabled.any { it.id == id } }
        ?: enabled.firstOrNull()?.id
}

/**
 * The remembered section tab (stored by name), tolerating junk or names written by other builds —
 * anything unrecognized reads as "nothing remembered" and yields [fallback], never a throw.
 */
internal fun resolveStickySection(remembered: String?, fallback: XtreamSection): XtreamSection =
    XtreamSection.entries.firstOrNull { it.name == remembered } ?: fallback

/**
 * Multi-playlist selection resolver for VOD (Movies & Series).
 *
 * The in-session selection wins over the remembered set; disabled/deleted playlist ids are
 * pruned; if nothing survives, falls back to [fallbackAccountId] (or the first enabled account).
 */
internal fun resolveStickyVodAccounts(
    current: Set<String>,
    remembered: Set<String>,
    fallbackAccountId: String?,
    accounts: List<XtreamAccount>,
): Set<String> {
    val enabledIds = accounts.filter { it.availableOnDevice }.map { it.id }.toSet()
    if (enabledIds.isEmpty()) return emptySet()
    val preferred = if (current.isNotEmpty()) current else remembered
    val surviving = preferred.filterTo(LinkedHashSet()) { it in enabledIds }
    if (surviving.isNotEmpty()) return surviving
    val fallback = fallbackAccountId?.takeIf { it in enabledIds } ?: enabledIds.first()
    return setOf(fallback)
}
