package com.nuvio.tv.ui.screens.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeStableGatePolicyTest {

    @Test
    fun `iptv-only home with contributed catalog rows releases immediately without waiting for timeout`() {
        assertTrue(
            HomeStableGatePolicy.hasCatalogLoadingStarted(
                alreadyStarted = false,
                installedAddonsCount = 0,
                hasCatalogContent = true,
                hasCollectionContent = false,
                hasHeroContent = false
            )
        )
        assertTrue(
            HomeStableGatePolicy.shouldRelease(
                alreadyReleased = false,
                catalogLoadingStarted = false,
                isLoading = false,
                initialCwResolved = true,
                modernPresentationReady = true,
                hasCatalogContent = true,
                hasCollectionContent = false,
                hasHeroContent = false,
                installedAddonsCount = 0
            )
        )
    }

    @Test
    fun `empty home with no addons and no content stays gated until timeout for remote sync`() {
        assertFalse(
            HomeStableGatePolicy.hasCatalogLoadingStarted(
                alreadyStarted = false,
                installedAddonsCount = 0,
                hasCatalogContent = false,
                hasCollectionContent = false,
                hasHeroContent = false
            )
        )
        assertFalse(
            HomeStableGatePolicy.shouldRelease(
                alreadyReleased = false,
                catalogLoadingStarted = false,
                isLoading = false,
                initialCwResolved = true,
                modernPresentationReady = true,
                hasCatalogContent = false,
                hasCollectionContent = false,
                hasHeroContent = false,
                installedAddonsCount = 0
            )
        )
    }

    @Test
    fun `addon home still waits until catalogs and cw are ready`() {
        assertFalse(
            HomeStableGatePolicy.shouldRelease(
                alreadyReleased = false,
                catalogLoadingStarted = true,
                isLoading = false,
                initialCwResolved = true,
                modernPresentationReady = true,
                hasCatalogContent = false,
                hasCollectionContent = false,
                hasHeroContent = false,
                installedAddonsCount = 2
            )
        )
        assertFalse(
            HomeStableGatePolicy.shouldRelease(
                alreadyReleased = false,
                catalogLoadingStarted = true,
                isLoading = false,
                initialCwResolved = false,
                modernPresentationReady = true,
                hasCatalogContent = true,
                hasCollectionContent = false,
                hasHeroContent = false,
                installedAddonsCount = 2
            )
        )
        assertTrue(
            HomeStableGatePolicy.shouldRelease(
                alreadyReleased = false,
                catalogLoadingStarted = true,
                isLoading = false,
                initialCwResolved = true,
                modernPresentationReady = true,
                hasCatalogContent = true,
                hasCollectionContent = false,
                hasHeroContent = false,
                installedAddonsCount = 2
            )
        )
    }
}
