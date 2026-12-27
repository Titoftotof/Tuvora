package com.nuvio.tv.ui.screens.home

/**
 * Decides when [HomeScreen]'s startup gate can release and reveal content.
 *
 * Historically `catalogLoadingStarted` only flipped when `installedAddonsCount > 0`, which meant
 * IPTV-only or media-server-only setups (`installedAddonsCount == 0`) with contributed Home rows
 * never released early and always stalled for the full 5-second safety timeout.
 */
internal object HomeStableGatePolicy {
    fun hasCatalogLoadingStarted(
        alreadyStarted: Boolean,
        installedAddonsCount: Int,
        hasCatalogContent: Boolean,
        hasCollectionContent: Boolean,
        hasHeroContent: Boolean
    ): Boolean = alreadyStarted ||
        installedAddonsCount > 0 ||
        hasCatalogContent ||
        hasCollectionContent ||
        hasHeroContent

    fun shouldRelease(
        alreadyReleased: Boolean,
        catalogLoadingStarted: Boolean,
        isLoading: Boolean,
        initialCwResolved: Boolean,
        modernPresentationReady: Boolean,
        hasCatalogContent: Boolean,
        hasCollectionContent: Boolean,
        hasHeroContent: Boolean,
        installedAddonsCount: Int
    ): Boolean {
        if (alreadyReleased) return true
        val started = hasCatalogLoadingStarted(
            alreadyStarted = catalogLoadingStarted,
            installedAddonsCount = installedAddonsCount,
            hasCatalogContent = hasCatalogContent,
            hasCollectionContent = hasCollectionContent,
            hasHeroContent = hasHeroContent
        )
        if (!started || isLoading || !initialCwResolved || !modernPresentationReady) {
            return false
        }
        return hasCatalogContent || hasCollectionContent || hasHeroContent || installedAddonsCount == 0
    }
}
