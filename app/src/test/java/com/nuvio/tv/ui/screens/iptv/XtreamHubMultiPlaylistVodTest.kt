package com.nuvio.tv.ui.screens.iptv

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.core.iptv.BoundedLoad
import com.nuvio.tv.core.iptv.IptvClient
import com.nuvio.tv.core.iptv.IptvClientFactory
import com.nuvio.tv.core.iptv.LoadStatus
import com.nuvio.tv.core.iptv.XtreamAccount
import com.nuvio.tv.core.iptv.XtreamCategory
import com.nuvio.tv.core.iptv.XtreamClient
import com.nuvio.tv.core.iptv.XtreamItemRegistry
import com.nuvio.tv.core.iptv.XtreamMovie
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.data.local.RememberedHubSelection
import com.nuvio.tv.data.local.XtreamAccountStore
import com.nuvio.tv.data.local.XtreamHubSelectionStore
import com.nuvio.tv.data.local.XtreamLiveStore
import com.nuvio.tv.domain.repository.LibraryRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.seconds
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class XtreamHubMultiPlaylistVodTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val realSink = BoundedLoad.sink

    private val accountA = XtreamAccount(
        id = "acc-a", name = "Provider A", baseUrl = "http://a.test", username = "u", password = "p",
        sourceType = XtreamAccount.SOURCE_XTREAM,
    )
    private val accountB = XtreamAccount(
        id = "acc-b", name = "Provider B", baseUrl = "http://b.test", username = "u", password = "p",
        sourceType = XtreamAccount.SOURCE_XTREAM,
    )

    @Before
    fun setUp() {
        BoundedLoad.sink = { _, _ -> }
    }

    @After
    fun tearDown() {
        BoundedLoad.sink = realSink
    }

    private fun buildVm(
        fixedSection: XtreamSection? = XtreamSection.MOVIES,
        remembered: RememberedHubSelection = RememberedHubSelection(accountA.id, XtreamSection.MOVIES.name),
        sharedAccountFlow: MutableStateFlow<String?> = MutableStateFlow(accountA.id),
        sharedVodFlow: MutableStateFlow<Set<String>> = MutableStateFlow(remembered.vodAccountIds),
        sharedLiveFlow: MutableStateFlow<Set<String>> = MutableStateFlow(remembered.liveAccountIds),
        accountsList: List<XtreamAccount> = listOf(accountA, accountB),
        clientA: IptvClient,
        clientB: IptvClient,
    ): Pair<XtreamHubViewModel, XtreamHubSelectionStore> {
        val store = mockk<XtreamAccountStore> {
            every { accounts } returns MutableStateFlow(accountsList)
        }
        val factory = mockk<IptvClientFactory> {
            every { clientFor(accountA) } returns clientA
            every { clientFor(accountB) } returns clientB
            every { clientFor(match { it.id != accountA.id && it.id != accountB.id }) } returns clientA
        }
        val selection = mockk<XtreamHubSelectionStore>(relaxed = true) {
            coEvery { read() } returns remembered
            every { selectedAccountId } returns sharedAccountFlow
            every { selectedVodAccountIds } returns sharedVodFlow
            every { selectedLiveAccountIds } returns sharedLiveFlow
        }
        val matchIndex = mockk<com.nuvio.tv.core.iptv.match.XtreamMatchIndex>(relaxed = true) {
            coEvery { categoriesFor(any(), any()) } returns emptyList()
            coEvery { builtAt(any(), any()) } returns null
        }
        val liveStore = mockk<XtreamLiveStore>(relaxed = true) { every { recents } returns flowOf(emptyList()) }
        val library = mockk<LibraryRepository>(relaxed = true) { every { libraryItems } returns flowOf(emptyList()) }
        val enricher = mockk<com.nuvio.tv.core.iptv.match.PosterEnricher>(relaxed = true) {
            every { updates } returns MutableSharedFlow()
        }
        val failover = mockk<com.nuvio.tv.core.iptv.PlaylistServerFailover>(relaxed = true) {
            every { lastFailedServerUrl(any()) } returns null
        }
        val layout = mockk<LayoutPreferenceDataStore> {
            every { posterCardWidthDp } returns flowOf(126)
            every { posterCardHeightDp } returns flowOf(189)
            every { posterCardCornerRadiusDp } returns flowOf(12)
            every { posterLabelsEnabled } returns flowOf(true)
            every { homeImdbRatingsVisibility } returns flowOf(com.nuvio.tv.domain.model.HomeImdbRatingsVisibility.SHOW_ALL)
            every { posterRatingSource } returns flowOf(com.nuvio.tv.domain.model.PosterRatingSource.CATALOG)
            every { iptvStartOnLiveTv } returns flowOf(false)
        }
        val mdbSettingsStore = mockk<com.nuvio.tv.data.local.MDBListSettingsDataStore>(relaxed = true) {
            every { settings } returns flowOf(com.nuvio.tv.domain.model.MDBListSettings())
        }
        val savedState = if (fixedSection != null) {
            SavedStateHandle(mapOf(XtreamHubViewModel.ARG_FIXED_SECTION to fixedSection.name))
        } else {
            SavedStateHandle()
        }
        val vm = XtreamHubViewModel(
            store = store,
            clientFactory = factory,
            registry = XtreamItemRegistry(),
            liveStore = liveStore,
            selectionStore = selection,
            libraryRepository = library,
            fileStore = mockk(relaxed = true),
            contentDb = mockk(relaxed = true),
            resolver = mockk(relaxed = true),
            matchIndex = matchIndex,
            posterEnricher = enricher,
            failover = failover,
            metaRepository = mockk(relaxed = true),
            mdbListRepository = mockk(relaxed = true),
            mdbListSettingsDataStore = mdbSettingsStore,
            layoutPreferenceDataStore = layout,
            context = mockk<Context>(relaxed = true),
            savedStateHandle = savedState,
        )
        return vm to selection
    }

    @Test
    fun `multi-playlist VOD merges categories without raw id collisions and loads each playlist independently`() =
        runTest(main.dispatcher) {
            val clientA = mockk<XtreamClient>(relaxed = true) {
                coEvery { vodCategories(accountA) } returns Result.success(listOf(XtreamCategory("1", "Action A")))
                coEvery { vodMovies(accountA, "1") } returns Result.success(
                    listOf(
                        XtreamMovie(
                            streamId = 101,
                            name = "Alpha Movie",
                            poster = null,
                            categoryId = "1",
                            rating = null,
                            streamUrl = "http://a/101.mp4",
                        )
                    )
                )
            }
            val clientB = mockk<XtreamClient>(relaxed = true) {
                coEvery { vodCategories(accountB) } returns Result.success(listOf(XtreamCategory("1", "Action B")))
                coEvery { vodMovies(accountB, "1") } returns Result.success(
                    listOf(
                        XtreamMovie(
                            streamId = 202,
                            name = "Beta Movie",
                            poster = null,
                            categoryId = "1",
                            rating = null,
                            streamUrl = "http://b/202.mp4",
                        )
                    )
                )
            }
            val (vm, selection) = buildVm(clientA = clientA, clientB = clientB)
            runCurrent()

            // Single-playlist default preserves raw category ids.
            assertFalse(vm.uiState.value.isMultiPlaylistVod)
            assertEquals(listOf("1"), vm.uiState.value.categories.map { it.id })

            // Select both playlists for VOD.
            vm.selectVodAccounts(setOf(accountA.id, accountB.id))
            runCurrent()

            val state = vm.uiState.value
            assertTrue(state.isMultiPlaylistVod)
            assertEquals(2, state.categories.size)
            val keyA = HubCategoryKey.encode(accountA.id, "1")
            val keyB = HubCategoryKey.encode(accountB.id, "1")
            assertEquals(listOf(keyA, keyB), state.categories.map { it.id })
            assertEquals(accountA.id, state.categoryAccountIds[keyA])
            assertEquals(accountB.id, state.categoryAccountIds[keyB])
            coVerify { selection.saveVodAccounts(setOf(accountA.id, accountB.id)) }

            // Loading both colliding categories routes to the right client and tags accountId.
            vm.loadCategory(keyA)
            vm.loadCategory(keyB)
            runCurrent()

            val itemsA = vm.uiState.value.itemsByCategory[keyA].orEmpty()
            val itemsB = vm.uiState.value.itemsByCategory[keyB].orEmpty()
            assertEquals(listOf("Alpha Movie"), itemsA.map { it.name })
            assertEquals(listOf(accountA.id), itemsA.map { it.accountId })
            assertEquals(listOf("Beta Movie"), itemsB.map { it.name })
            assertEquals(listOf(accountB.id), itemsB.map { it.accountId })
        }

    @Test
    fun `partial failure in multi-playlist VOD still shows categories from healthy playlist`() =
        runTest(main.dispatcher) {
            val clientA = mockk<XtreamClient>(relaxed = true) {
                coEvery { vodCategories(accountA) } returns Result.success(listOf(XtreamCategory("1", "Sci-Fi")))
            }
            val clientB = mockk<XtreamClient>(relaxed = true) {
                coEvery { vodCategories(accountB) } returns Result.failure(RuntimeException("timeout"))
            }
            val (vm, _) = buildVm(
                remembered = RememberedHubSelection(
                    accountId = accountA.id,
                    section = XtreamSection.MOVIES.name,
                    vodAccountIds = setOf(accountA.id, accountB.id),
                ),
                clientA = clientA,
                clientB = clientB,
            )
            runCurrent()

            val state = vm.uiState.value
            assertTrue(state.isMultiPlaylistVod)
            assertNull(state.error)
            assertEquals(LoadStatus.Loaded, state.categoriesLoad)
            assertEquals(listOf("Sci-Fi"), state.categories.map { it.name })
        }

    @Test
    fun `multi-playlist VOD search aggregates results across all selected playlists`() =
        runTest(main.dispatcher) {
            val clientA = mockk<XtreamClient>(relaxed = true) {
                coEvery { vodCategories(accountA) } returns Result.success(listOf(XtreamCategory("1", "Movies A")))
                coEvery { vodMovies(accountA, null) } returns Result.success(
                    listOf(
                        XtreamMovie(
                            streamId = 11,
                            name = "Dune Part One",
                            poster = null,
                            categoryId = "1",
                            rating = null,
                            streamUrl = "http://a/11.mp4",
                        )
                    )
                )
            }
            val clientB = mockk<XtreamClient>(relaxed = true) {
                coEvery { vodCategories(accountB) } returns Result.success(listOf(XtreamCategory("2", "Movies B")))
                coEvery { vodMovies(accountB, null) } returns Result.success(
                    listOf(
                        XtreamMovie(
                            streamId = 22,
                            name = "Dune Part Two",
                            poster = null,
                            categoryId = "2",
                            rating = null,
                            streamUrl = "http://b/22.mp4",
                        )
                    )
                )
            }
            val (vm, _) = buildVm(
                remembered = RememberedHubSelection(
                    accountId = accountA.id,
                    section = XtreamSection.MOVIES.name,
                    vodAccountIds = setOf(accountA.id, accountB.id),
                ),
                clientA = clientA,
                clientB = clientB,
            )
            runCurrent()

            vm.searchVod("Dune")
            val settled = withContext(Dispatchers.Default) {
                withTimeout(5.seconds) {
                    vm.uiState.first {
                        it.vodSearchLoad is LoadStatus.Loaded ||
                            it.vodSearchLoad is LoadStatus.Empty ||
                            it.vodSearchLoad is LoadStatus.Failed
                    }
                }
            }

            val results = settled.vodSearchResults
            assertEquals(2, results.size)
            assertEquals(setOf("Dune Part One", "Dune Part Two"), results.map { it.name }.toSet())
            assertEquals(setOf(accountA.id, accountB.id), results.map { it.accountId }.toSet())
        }

    @Test
    fun `live tv account switch preserves multi-playlist VOD selection and split screens stay synced`() =
        runTest(main.dispatcher) {
            val sharedAccount = MutableStateFlow<String?>(accountA.id)
            val sharedVod = MutableStateFlow(setOf(accountA.id, accountB.id))
            val clientA = mockk<XtreamClient>(relaxed = true) {
                coEvery { vodCategories(accountA) } returns Result.success(listOf(XtreamCategory("1", "Movies A")))
            }
            val clientB = mockk<XtreamClient>(relaxed = true) {
                coEvery { vodCategories(accountB) } returns Result.success(listOf(XtreamCategory("2", "Movies B")))
            }
            val (vm, _) = buildVm(
                remembered = RememberedHubSelection(
                    accountId = accountA.id,
                    section = XtreamSection.MOVIES.name,
                    vodAccountIds = setOf(accountA.id, accountB.id),
                ),
                sharedAccountFlow = sharedAccount,
                sharedVodFlow = sharedVod,
                clientA = clientA,
                clientB = clientB,
            )
            runCurrent()

            // Live TV switches its single playlist -> Movies keeps both playlists selected.
            sharedAccount.value = accountB.id
            runCurrent()
            assertEquals(setOf(accountA.id, accountB.id), vm.uiState.value.selectedVodAccountIds)
            assertTrue(vm.uiState.value.isMultiPlaylistVod)

            // Series screen changes shared VOD playlists to just accountB -> Movies syncs.
            sharedVod.value = setOf(accountB.id)
            runCurrent()
            assertEquals(setOf(accountB.id), vm.uiState.value.selectedVodAccountIds)
            assertFalse(vm.uiState.value.isMultiPlaylistVod)
            assertEquals(listOf("Movies B"), vm.uiState.value.categories.map { it.name })
        }

    @Test
    fun `live tv multi-playlist selection lets user pick 2 of 3 and preserves selection on silent switch`() =
        runTest(main.dispatcher) {
            val accountC = XtreamAccount(
                id = "http://gamma.invalid|u",
                name = "Playlist C",
                baseUrl = "http://gamma.invalid",
                username = "u",
                password = "p",
            )
            val clientA = mockk<XtreamClient>(relaxed = true)
            val clientB = mockk<XtreamClient>(relaxed = true)
            val (vm, selection) = buildVm(
                fixedSection = XtreamSection.LIVE,
                remembered = RememberedHubSelection(accountA.id, XtreamSection.LIVE.name),
                accountsList = listOf(accountA, accountB, accountC),
                clientA = clientA,
                clientB = clientB,
            )
            runCurrent()

            // Default: single playlist selected until user opts into multiple.
            assertEquals(setOf(accountA.id), vm.uiState.value.selectedLiveAccountIds)
            assertFalse(vm.uiState.value.isMultiPlaylistLive)

            // User picks 2 of 3 (A + C): keeps active A without interrupting it, persists set.
            vm.selectLiveAccounts(setOf(accountA.id, accountC.id))
            runCurrent()
            assertEquals(setOf(accountA.id, accountC.id), vm.uiState.value.selectedLiveAccountIds)
            assertEquals(accountA.id, vm.uiState.value.selectedAccountId)
            assertTrue(vm.uiState.value.isMultiPlaylistLive)
            coVerify { selection.saveLiveAccounts(setOf(accountA.id, accountC.id)) }

            // User opens a group in Playlist C -> selectAccount(C) switches active account WITHOUT dropping A!
            vm.selectAccount(accountC.id)
            runCurrent()
            assertEquals(accountC.id, vm.uiState.value.selectedAccountId)
            assertEquals(setOf(accountA.id, accountC.id), vm.uiState.value.selectedLiveAccountIds)
            assertTrue(vm.uiState.value.isMultiPlaylistLive)

            // User unchecks C and selects only B -> active account switches to B and multi-mode ends.
            vm.selectLiveAccounts(setOf(accountB.id))
            runCurrent()
            assertEquals(accountB.id, vm.uiState.value.selectedAccountId)
            assertEquals(setOf(accountB.id), vm.uiState.value.selectedLiveAccountIds)
            assertFalse(vm.uiState.value.isMultiPlaylistLive)
            coVerify { selection.saveLiveAccounts(setOf(accountB.id)) }
        }

    @Test
    fun `live tv and vod maintain independent custom playlist orders`() =
        runTest(main.dispatcher) {
            val clientA = mockk<XtreamClient>(relaxed = true) {
                coEvery { vodCategories(accountA) } returns Result.success(listOf(XtreamCategory("1", "Movies A")))
            }
            val clientB = mockk<XtreamClient>(relaxed = true) {
                coEvery { vodCategories(accountB) } returns Result.success(listOf(XtreamCategory("2", "Movies B")))
            }
            val (vm, selection) = buildVm(
                fixedSection = null,
                remembered = RememberedHubSelection(
                    accountId = accountA.id,
                    section = XtreamSection.MOVIES.name,
                    vodAccountIds = setOf(accountA.id, accountB.id),
                    liveAccountIds = setOf(accountA.id, accountB.id),
                ),
                clientA = clientA,
                clientB = clientB,
            )
            runCurrent()

            // VOD puts B first, A second -> categories follow B then A.
            vm.selectVodAccounts(setOf(accountA.id, accountB.id), orderedIds = listOf(accountB.id, accountA.id))
            runCurrent()
            assertEquals(listOf(accountB.id, accountA.id), vm.uiState.value.activeVodAccounts.map { it.id })
            assertEquals(listOf("Movies B", "Movies A"), vm.uiState.value.categories.map { it.name })
            coVerify { selection.saveVodAccountOrder(listOf(accountB.id, accountA.id)) }

            // Live TV keeps its own independent order (A first, B second), then flips to B first.
            vm.selectSection(XtreamSection.LIVE)
            runCurrent()
            assertEquals(listOf(accountA.id, accountB.id), vm.uiState.value.activeLiveAccounts.map { it.id })

            vm.selectLiveAccounts(setOf(accountA.id, accountB.id), orderedIds = listOf(accountB.id, accountA.id))
            runCurrent()
            assertEquals(listOf(accountB.id, accountA.id), vm.uiState.value.activeLiveAccounts.map { it.id })
            coVerify { selection.saveLiveAccountOrder(listOf(accountB.id, accountA.id)) }

            // Reversing VOD back to A, B does NOT affect Live TV's B, A order!
            vm.selectSection(XtreamSection.MOVIES)
            runCurrent()
            vm.selectVodAccounts(setOf(accountA.id, accountB.id), orderedIds = listOf(accountA.id, accountB.id))
            runCurrent()
            assertEquals(listOf(accountA.id, accountB.id), vm.uiState.value.activeVodAccounts.map { it.id })
            assertEquals(listOf(accountB.id, accountA.id), vm.uiState.value.activeLiveAccounts.map { it.id })
        }
}
