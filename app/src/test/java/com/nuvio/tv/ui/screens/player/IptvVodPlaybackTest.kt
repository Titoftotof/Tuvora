package com.nuvio.tv.ui.screens.player

import androidx.lifecycle.SavedStateHandle
import com.nuvio.tv.domain.repository.StreamRepository
import com.nuvio.tv.ui.navigation.Screen
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.net.URLDecoder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class IptvVodPlaybackTest {
    @Test
    fun onlyVod458BypassesGenericRetries() {
        assertTrue(isIptvVodRefusal(true, 458))
        assertFalse(isIptvVodRefusal(false, 458))
        for (code in listOf(401, 403, 410, 416, 500, null)) {
            assertFalse(isIptvVodRefusal(true, code))
        }
    }

    @Test
    fun tmdbRouteKeepsThePlaylistReferenceAfterOneDecode() {
        val ref = "https://panel.example:8443|u+ser%20&abc"
        val route = Screen.Player.createRoute(
            streamUrl = "https://panel.example/video.mkv", title = "Movie",
            contentId = "tmdb:603", videoId = "tmdb:603", launchStartedAtMs = 0L,
            deviceSourceKind = "iptv", deviceSourceRef = ref,
        )
        val args = route.substringAfter('?').split('&').associate {
            it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }
        val player = PlayerNavigationArgs.from(SavedStateHandle(args))
        assertEquals("tmdb:603", player.videoId)
        assertEquals("iptv", player.deviceSourceKind)
        assertEquals(ref, player.deviceSourceRef)
    }

    @Test
    fun switchingAwayFromIptvAndLiveOrCatchUpBypassVodRecovery() {
        val player = mockk<PlayerRuntimeController>(relaxed = true)
        every { player.livePlayback.classifier.refreshableIptvId(any()) } returns null
        every { player.currentDeviceSourceKind } returns "iptv"
        assertTrue(player.isIptvVodPlayback())
        assertFalse(player.handleIptvVodRefusal(403))
        every { player.currentDeviceSourceKind } returns "addon"
        assertFalse(player.handleIptvVodRefusal(458))
        every { player.currentDeviceSourceKind } returns "iptv"
        every { player.isLiveContent() } returns true
        assertFalse(player.handleIptvVodRefusal(458))
        every { player.isLiveContent() } returns false
        every { player.isCatchUpPlayback } returns true
        assertFalse(player.handleIptvVodRefusal(458))
        every { player.isCatchUpPlayback } returns false
        every { player.currentDeviceSourceKind } returns null
        every { player.livePlayback.classifier.refreshableIptvId(any()) } returns "xtream:account:vod:42"
        assertTrue(player.isIptvVodPlayback())
    }

    @Test
    fun tmdb458WaitsThreeSecondsAndOnlyRefreshesOnceAtTheRequestedPosition() = runTest {
        val player = mockk<PlayerRuntimeController>(relaxed = true)
        val state = MutableStateFlow(PlayerUiState(currentStreamName = "Movie UHD"))
        val repo = mockk<StreamRepository>()
        val testScope = this
        every { player.scope } returns testScope
        every { player._uiState } returns state
        every { player._exoPlayer } returns null
        every { player.errorRetryJob } returns null
        every { player.pendingPreviewSeekPosition } returns null
        every { player.requestedStartPositionMs } returns 2_403_000L
        every { player.currentDeviceSourceKind } returns "iptv"
        every { player.currentDeviceSourceRef } returns "panel|user"
        every { player.livePlayback.classifier.refreshableIptvId(any()) } returns null
        every { player.currentVideoId } returns "tmdb:603"
        every { player.contentId } returns "tmdb:603"
        every { player.contentType } returns "movie"
        every { player.currentStreamUrl } returns "https://panel/42.mkv"
        every { player.currentAddonName } returns "Films"
        every { player.context.getString(any<Int>()) } returns "HTTP 458"
        every { player.streamRepository } returns repo
        var attempted = false
        every { player.hasAttemptedIptvLinkRefresh } answers { attempted }
        every { player.hasAttemptedIptvLinkRefresh = any() } answers { attempted = firstArg() }
        coEvery {
            repo.refreshMatchedIptvStreamUrl(
                "movie", "tmdb:603", null, null, "Films", "Movie UHD",
                "https://panel/42.mkv", "panel|user", retryAfter458 = true
            )
        } returns null

        assertTrue(player.handleIptvVodRefusal(458))
        assertEquals(2_403_000L, state.value.pendingSeekPosition)
        advanceTimeBy(2_999)
        coVerify(exactly = 0) { repo.refreshMatchedIptvStreamUrl(any(), any(), any(), any(), any(), any(), any(), any(), any()) }
        advanceTimeBy(1)
        runCurrent()
        assertTrue(attempted)
        assertEquals(2_403_000L, state.value.iptvRetryPositionMs)
        assertTrue(player.handleIptvVodRefusal(458))
        advanceTimeBy(3_001)
        coVerify(exactly = 1) {
            repo.refreshMatchedIptvStreamUrl(
                "movie", "tmdb:603", null, null, "Films", "Movie UHD",
                "https://panel/42.mkv", "panel|user", retryAfter458 = true
            )
        }
    }

    @Test
    fun repeatedKeysCommitOnlyLastTarget() = runTest {
        val seeks = mutableListOf<Long>()
        val debounce = IptvSeekDebouncer()
        debounce.schedule(this) { seeks.add(10_000L) }
        advanceTimeBy(150)
        debounce.schedule(this) { seeks.add(20_000L) }
        advanceTimeBy(249)
        assertTrue(seeks.isEmpty())
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(20_000L), seeks)
    }

    @Test
    fun leavingOrSwitchingCancelsPendingSeek() = runTest {
        val debounce = IptvSeekDebouncer()
        debounce.schedule(this) { error("Stale seek") }
        advanceTimeBy(100)
        debounce.cancel()
        advanceTimeBy(500)
    }
}
