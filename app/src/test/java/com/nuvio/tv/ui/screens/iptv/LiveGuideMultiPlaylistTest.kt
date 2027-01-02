package com.nuvio.tv.ui.screens.iptv

import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.core.iptv.BoundedLoad
import com.nuvio.tv.core.iptv.IptvClient
import com.nuvio.tv.core.iptv.IptvClientFactory
import com.nuvio.tv.core.iptv.IptvPanelGuard
import com.nuvio.tv.core.iptv.LoadStatus
import com.nuvio.tv.core.iptv.XtreamAccount
import com.nuvio.tv.core.iptv.XtreamCategory
import com.nuvio.tv.core.iptv.XtreamChannel
import com.nuvio.tv.core.iptv.XtreamItemRegistry
import com.nuvio.tv.core.iptv.XtreamLivePlaylist
import com.nuvio.tv.core.iptv.XtreamMovie
import com.nuvio.tv.core.iptv.XtreamProgram
import com.nuvio.tv.core.iptv.XtreamSeriesDetail
import com.nuvio.tv.core.iptv.XtreamSeriesItem
import com.nuvio.tv.core.iptv.overlay.OverlaySnapshot
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.local.XtreamLiveStore
import com.nuvio.tv.domain.repository.LibraryRepository
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class LiveGuideMultiPlaylistTest {
    @get:Rule val main = MainDispatcherRule()

    private val accountA = XtreamAccount(
        id = "http://alpha.invalid|u",
        name = "Playlist A",
        baseUrl = "http://alpha.invalid",
        username = "u",
        password = "p",
    )
    private val accountB = XtreamAccount(
        id = "http://beta.invalid|u",
        name = "Playlist B",
        baseUrl = "http://beta.invalid",
        username = "u",
        password = "p",
    )
    private val vodOnlyAccount = XtreamAccount(
        id = "http://vodonly.invalid|u",
        name = "VOD Only",
        baseUrl = "http://vodonly.invalid",
        username = "u",
        password = "p",
        contentTypes = setOf(XtreamAccount.TYPE_MOVIES, XtreamAccount.TYPE_SERIES),
    )

    private val realSink = BoundedLoad.sink
    private val liveCategoriesCalls = mutableMapOf<String, AtomicInteger>()
    private var failBetaCategories = false

    private val provider = object : IptvClient {
        override suspend fun liveCategories(acc: XtreamAccount): Result<List<XtreamCategory>> {
            liveCategoriesCalls.getOrPut(acc.id) { AtomicInteger(0) }.incrementAndGet()
            return when (acc.id) {
                accountA.id -> Result.success(listOf(XtreamCategory("1", "News A"), XtreamCategory("2", "Sports A")))
                accountB.id -> {
                    if (failBetaCategories) Result.failure(IOException("panel unreachable"))
                    else Result.success(listOf(XtreamCategory("10", "Cinema B"), XtreamCategory("20", "Docs B")))
                }
                else -> Result.success(emptyList())
            }
        }

        override suspend fun vodCategories(acc: XtreamAccount) = Result.success(emptyList<XtreamCategory>())
        override suspend fun seriesCategories(acc: XtreamAccount) = Result.success(emptyList<XtreamCategory>())

        override suspend fun liveChannels(acc: XtreamAccount, categoryId: String?): Result<List<XtreamChannel>> =
            when (acc.id) {
                accountA.id -> Result.success(
                    listOf(
                        XtreamChannel(
                            streamId = 101,
                            name = "Alpha One",
                            logo = null,
                            epgChannelId = null,
                            categoryId = categoryId ?: "1",
                            hasArchive = false,
                            streamUrl = "http://alpha.invalid/live/101.ts",
                        ),
                    ),
                )
                accountB.id -> Result.success(
                    listOf(
                        XtreamChannel(
                            streamId = 201,
                            name = "Beta Cinema",
                            logo = null,
                            epgChannelId = null,
                            categoryId = categoryId ?: "10",
                            hasArchive = false,
                            streamUrl = "http://beta.invalid/live/201.ts",
                        ),
                    ),
                )
                else -> Result.success(emptyList())
            }

        override suspend fun vodMovies(acc: XtreamAccount, categoryId: String?) = Result.success(emptyList<XtreamMovie>())
        override suspend fun series(acc: XtreamAccount, categoryId: String?) = Result.success(emptyList<XtreamSeriesItem>())
        override suspend fun seriesInfo(acc: XtreamAccount, seriesId: Int): Result<XtreamSeriesDetail> =
            Result.failure(UnsupportedOperationException())
        override suspend fun shortEpg(acc: XtreamAccount, streamId: Int, limit: Int) = Result.success(emptyList<XtreamProgram>())
        override suspend fun resolveStreamUrl(acc: XtreamAccount, kind: String, streamId: Int, forceFresh: Boolean): String? = null
    }

    @Before
    fun setUp() {
        BoundedLoad.sink = { _, _ -> }
        liveCategoriesCalls.clear()
        failBetaCategories = false
        IptvPanelGuard.resetForAccount(accountA)
        IptvPanelGuard.resetForAccount(accountB)
    }

    @After
    fun tearDown() {
        BoundedLoad.sink = realSink
    }

    private fun guide(accounts: List<XtreamAccount>): XtreamLiveGuideViewModel {
        val factory = mockk<IptvClientFactory> { every { clientFor(any()) } returns provider }
        val profiles = mockk<ProfileManager>(relaxed = true) { every { activeProfileId } returns MutableStateFlow(1) }
        val overlay = mockk<com.nuvio.tv.core.iptv.overlay.IptvOverlayRepository>(relaxed = true) {
            every { uiState } returns MutableStateFlow(OverlaySnapshot.EMPTY)
        }
        val mirror = mockk<com.nuvio.tv.core.epg.EpgMirrorRepository>(relaxed = true) {
            every { programmesCommitted } returns MutableSharedFlow()
        }
        return XtreamLiveGuideViewModel(
            clientFactory = factory,
            registry = XtreamItemRegistry(),
            liveStore = mockk<XtreamLiveStore>(relaxed = true) { every { recents } returns flowOf(emptyList()) },
            livePlaylist = XtreamLivePlaylist(),
            profileManager = profiles,
            libraryRepository = mockk<LibraryRepository>(relaxed = true) { every { libraryItems } returns flowOf(emptyList()) },
            epgMirror = mirror,
            contentDb = mockk(relaxed = true),
            catchUp = mockk(relaxed = true),
            matchIndex = mockk(relaxed = true),
            xmltv = mockk<com.nuvio.tv.core.iptv.epg.XmltvClient>(relaxed = true) {
                every { guideCommitted } returns MutableSharedFlow()
            },
            overlayRepository = overlay,
            accountStore = mockk<com.nuvio.tv.data.local.XtreamAccountStore>(relaxed = true) {
                every { this@mockk.accounts } returns flowOf(accounts)
            },
            layoutPreferenceDataStore = mockk<com.nuvio.tv.data.local.LayoutPreferenceDataStore>(relaxed = true) {
                every { iptvGuideDirectFullscreen } returns flowOf(false)
            },
        )
    }

    private fun kotlinx.coroutines.test.TestScope.settle(
        vm: XtreamLiveGuideViewModel,
        done: (LiveGuideUiState) -> Boolean,
    ) {
        val until = System.currentTimeMillis() + 5_000
        while (!done(vm.uiState.value) && System.currentTimeMillis() < until) {
            runCurrent()
            Thread.sleep(5)
        }
        runCurrent()
    }

    @Test
    fun `single live playlist keeps playlistSections empty`() = runTest(main.dispatcher) {
        val vm = guide(listOf(accountA, vodOnlyAccount))
        vm.setAccount(accountA)
        settle(vm) { it.channelsLoad == LoadStatus.Loaded }

        assertTrue(vm.uiState.value.playlistSections.isEmpty())
    }

    @Test
    fun `multiple live playlists load secondary section on demand and open category switches cleanly from cache`() = runTest(main.dispatcher) {
        val vm = guide(listOf(accountA, accountB, vodOnlyAccount))
        vm.setAccount(accountA)
        settle(vm) { it.channelsLoad == LoadStatus.Loaded }

        val initialSections = vm.uiState.value.playlistSections
        assertEquals(listOf(accountA.id, accountB.id), initialSections.map { it.accountId })
        assertTrue(initialSections[0].categories.any { it.id == "1" })
        assertTrue(initialSections[0].categories.none { it.special == GuideSpecial.ALL_FAVORITES || it.special == GuideSpecial.SEARCH })
        // Secondary playlist stays lazy (no network fetch until expanded).
        assertEquals(LoadStatus.Idle, initialSections[1].loadStatus)
        assertEquals(0, liveCategoriesCalls[accountB.id]?.get() ?: 0)

        // Expanding Playlist B loads its categories without disturbing Playlist A's channels.
        vm.loadPlaylistSectionCategories(accountB.id)
        settle(vm) { st -> st.playlistSections.firstOrNull { it.accountId == accountB.id }?.loadStatus == LoadStatus.Loaded }

        assertEquals(accountA.id, vm.uiState.value.accountId)
        assertEquals("Alpha One", vm.uiState.value.channels.single().name)
        val betaSection = vm.uiState.value.playlistSections.first { it.accountId == accountB.id }
        assertTrue(betaSection.categories.any { it.id == "10" && it.name == "Cinema B" })
        assertEquals(1, liveCategoriesCalls[accountB.id]?.get())

        // Opening category "10" in Playlist B requests a silent account switch and remembers the target category.
        vm.openCategoryInAccount(accountB.id, "10")
        assertEquals(accountB.id, vm.uiState.value.switchAccountRequest)
        assertEquals("10", vm.uiState.value.pendingCategoryEnter)

        // Host handles switchAccountRequest -> calls setAccount(accountB).
        vm.consumeSwitchAccountRequest()
        vm.setAccount(accountB)
        settle(vm) { it.accountId == accountB.id && it.channelsLoad == LoadStatus.Loaded }

        // Instant cache hit: no second liveCategories call for Playlist B!
        assertEquals(1, liveCategoriesCalls[accountB.id]?.get())
        assertEquals("10", vm.uiState.value.selectedCategoryId)
        assertEquals("10", vm.uiState.value.pendingCategoryEnter)
        assertEquals("Beta Cinema", vm.uiState.value.channels.single().name)

        vm.consumePendingCategoryEnter()
        assertNull(vm.uiState.value.pendingCategoryEnter)
    }

    @Test
    fun `failing secondary playlist does not break active guide and retries cleanly`() = runTest(main.dispatcher) {
        failBetaCategories = true
        val vm = guide(listOf(accountA, accountB))
        vm.setAccount(accountA)
        settle(vm) { it.channelsLoad == LoadStatus.Loaded }

        vm.loadPlaylistSectionCategories(accountB.id)
        settle(vm) { st -> st.playlistSections.firstOrNull { it.accountId == accountB.id }?.loadStatus is LoadStatus.Failed }

        // Active Playlist A stays completely healthy.
        assertEquals(accountA.id, vm.uiState.value.accountId)
        assertEquals(LoadStatus.Loaded, vm.uiState.value.channelsLoad)
        assertNull(vm.uiState.value.error)

        // Retry after recovery succeeds.
        failBetaCategories = false
        vm.loadPlaylistSectionCategories(accountB.id, force = true)
        settle(vm) { st -> st.playlistSections.firstOrNull { it.accountId == accountB.id }?.loadStatus == LoadStatus.Loaded }

        val betaSection = vm.uiState.value.playlistSections.first { it.accountId == accountB.id }
        assertTrue(betaSection.categories.any { it.id == "20" && it.name == "Docs B" })
    }

    @Test
    fun `setVisibleAccountIds displays only selected 2 of 3 playlists and collapses when 1 selected`() = runTest(main.dispatcher) {
        val accountC = XtreamAccount(
            id = "http://gamma.invalid|u",
            name = "Playlist C",
            baseUrl = "http://gamma.invalid",
            username = "u",
            password = "p",
        )
        val vm = guide(listOf(accountA, accountB, accountC))
        vm.setVisibleAccountIds(setOf(accountA.id, accountB.id))
        vm.setAccount(accountA)
        settle(vm) { it.channelsLoad == LoadStatus.Loaded }

        // Only the 2 checked playlists appear; Playlist C is hidden.
        assertEquals(listOf(accountA.id, accountB.id), vm.uiState.value.playlistSections.map { it.accountId })

        // Choosing only 1 playlist collapses back to the standard single-playlist flat sidebar.
        vm.setVisibleAccountIds(setOf(accountA.id))
        runCurrent()
        assertTrue(vm.uiState.value.playlistSections.isEmpty())

        // Re-selecting all 3 in custom order (C, B, A) displays collapsible blocks in that exact order.
        vm.setVisibleAccountIds(listOf(accountC.id, accountB.id, accountA.id))
        runCurrent()
        assertEquals(listOf(accountC.id, accountB.id, accountA.id), vm.uiState.value.playlistSections.map { it.accountId })
    }

    @Test
    fun `focusing category in another playlist switches guide without pulling focus into channel list`() = runTest(main.dispatcher) {
        val vm = guide(listOf(accountA, accountB))
        vm.setAccount(accountA)
        settle(vm) { it.channelsLoad == LoadStatus.Loaded }

        vm.loadPlaylistSectionCategories(accountB.id)
        settle(vm) { st -> st.playlistSections.firstOrNull { it.accountId == accountB.id }?.loadStatus == LoadStatus.Loaded }

        // Moving focus onto category "10" in Playlist B switches account and selects it without entering channels.
        vm.focusCategoryInAccount(accountB.id, "10")
        assertEquals(accountB.id, vm.uiState.value.switchAccountRequest)
        assertNull(vm.uiState.value.pendingCategoryEnter)

        vm.consumeSwitchAccountRequest()
        vm.setAccount(accountB)
        settle(vm) { it.accountId == accountB.id && it.channelsLoad == LoadStatus.Loaded }

        assertEquals("10", vm.uiState.value.selectedCategoryId)
        assertNull(vm.uiState.value.pendingCategoryEnter)
        assertEquals("Beta Cinema", vm.uiState.value.channels.single().name)
    }
}
