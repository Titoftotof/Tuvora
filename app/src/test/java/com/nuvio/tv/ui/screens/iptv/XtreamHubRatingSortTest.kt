package com.nuvio.tv.ui.screens.iptv

import android.content.Context
import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.core.iptv.BoundedLoad
import com.nuvio.tv.core.iptv.IptvClient
import com.nuvio.tv.core.iptv.IptvClientFactory
import com.nuvio.tv.core.iptv.XtreamAccount
import com.nuvio.tv.core.iptv.XtreamCategory
import com.nuvio.tv.core.iptv.XtreamChannel
import com.nuvio.tv.core.iptv.XtreamItemRegistry
import com.nuvio.tv.core.iptv.XtreamMovie
import com.nuvio.tv.core.iptv.XtreamProgram
import com.nuvio.tv.core.iptv.XtreamSeriesDetail
import com.nuvio.tv.core.iptv.XtreamSeriesItem
import com.nuvio.tv.core.iptv.match.VodSortOrder
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.data.local.MDBListSettingsDataStore
import com.nuvio.tv.data.local.RememberedHubSelection
import com.nuvio.tv.data.local.XtreamAccountStore
import com.nuvio.tv.data.local.XtreamHubSelectionStore
import com.nuvio.tv.data.local.XtreamLiveStore
import com.nuvio.tv.data.repository.MDBListRepository
import com.nuvio.tv.domain.model.HomeImdbRatingsVisibility
import com.nuvio.tv.domain.model.MDBListRatings
import com.nuvio.tv.domain.model.MDBListSettings
import com.nuvio.tv.domain.model.PosterRatingSource
import com.nuvio.tv.domain.repository.LibraryRepository
import io.mockk.coEvery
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
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class XtreamHubRatingSortTest {
    @get:Rule val main = MainDispatcherRule()

    private val realSink = BoundedLoad.sink

    @Before
    fun setUp() {
        BoundedLoad.sink = { _, _ -> }
    }

    @After
    fun tearDown() {
        BoundedLoad.sink = realSink
    }

    @Test
    fun `sortXtreamVodItems sorts RATING by resolved source score with fallback and unrated last`() {
        val items = listOf(
            XtreamHubItem(
                cardId = "a", name = "High Catalog Low IMDb", poster = null, isLive = false,
                contentId = "a", streamUrl = null,
                imdbRating = 9.0f, posterImdbRating = 6.1f, posterTmdbRating = 7.0f,
            ),
            XtreamHubItem(
                cardId = "b", name = "Low Catalog High IMDb", poster = null, isLive = false,
                contentId = "b", streamUrl = null,
                imdbRating = 5.5f, posterImdbRating = 8.7f, posterTmdbRating = 6.8f,
            ),
            XtreamHubItem(
                cardId = "c", name = "Highest TMDB Only", poster = null, isLive = false,
                contentId = "c", streamUrl = null,
                imdbRating = 6.0f, posterImdbRating = null, posterTmdbRating = 8.9f,
            ),
            XtreamHubItem(
                cardId = "d", name = "Unrated", poster = null, isLive = false,
                contentId = "d", streamUrl = null,
                imdbRating = null, posterImdbRating = null, posterTmdbRating = null,
            ),
        )

        assertEquals(
            listOf("a", "c", "b", "d"),
            sortXtreamVodItems(items, VodSortOrder.RATING, PosterRatingSource.CATALOG).map { it.cardId },
        )
        assertEquals(
            listOf("b", "a", "c", "d"),
            sortXtreamVodItems(items, VodSortOrder.RATING, PosterRatingSource.IMDB).map { it.cardId },
        )
        assertEquals(
            listOf("c", "a", "b", "d"),
            sortXtreamVodItems(items, VodSortOrder.RATING, PosterRatingSource.TMDB).map { it.cardId },
        )
    }

    @Test
    fun `sortXtreamVodItems uses resolved source rating as RELEASE_YEAR tie-breaker`() {
        val items = listOf(
            XtreamHubItem(
                cardId = "older", name = "2023 Hit", poster = null, isLive = false,
                contentId = "older", streamUrl = null,
                year = 2023, imdbRating = 9.5f, posterImdbRating = 9.5f,
            ),
            XtreamHubItem(
                cardId = "y2024_low_imdb", name = "2024 A", poster = null, isLive = false,
                contentId = "y2024_low_imdb", streamUrl = null,
                year = 2024, imdbRating = 8.5f, posterImdbRating = 5.4f,
            ),
            XtreamHubItem(
                cardId = "y2024_high_imdb", name = "2024 B", poster = null, isLive = false,
                contentId = "y2024_high_imdb", streamUrl = null,
                year = 2024, imdbRating = 6.0f, posterImdbRating = 8.3f,
            ),
        )

        assertEquals(
            listOf("y2024_low_imdb", "y2024_high_imdb", "older"),
            sortXtreamVodItems(items, VodSortOrder.RELEASE_YEAR, PosterRatingSource.CATALOG).map { it.cardId },
        )
        assertEquals(
            listOf("y2024_high_imdb", "y2024_low_imdb", "older"),
            sortXtreamVodItems(items, VodSortOrder.RELEASE_YEAR, PosterRatingSource.IMDB).map { it.cardId },
        )
    }

    @Test
    fun `rating sort re-orders loaded category items when MDBList IMDb scores land and restores on CATALOG`() = runTest(main.dispatcher) {
        val account = XtreamAccount(
            id = "http://vod.invalid|u", name = "VOD", baseUrl = "http://vod.invalid", username = "u", password = "p",
        )
        val movies = listOf(
            XtreamMovie(streamId = 1, name = "Panel Favorite", poster = null, categoryId = "cat1", rating = "9.2", streamUrl = "http://vod.invalid/1.mp4", tmdb = 101),
            XtreamMovie(streamId = 2, name = "IMDb Masterpiece", poster = null, categoryId = "cat1", rating = "5.8", streamUrl = "http://vod.invalid/2.mp4", tmdb = 202),
            XtreamMovie(streamId = 3, name = "TMDB Darling", poster = null, categoryId = "cat1", rating = "6.5", streamUrl = "http://vod.invalid/3.mp4", tmdb = 303),
        )
        val provider = object : IptvClient {
            override suspend fun liveCategories(acc: XtreamAccount) = Result.success(emptyList<XtreamCategory>())
            override suspend fun vodCategories(acc: XtreamAccount) = Result.success(listOf(XtreamCategory("cat1", "Action")))
            override suspend fun seriesCategories(acc: XtreamAccount) = Result.success(emptyList<XtreamCategory>())
            override suspend fun liveChannels(acc: XtreamAccount, categoryId: String?) = Result.success(emptyList<XtreamChannel>())
            override suspend fun vodMovies(acc: XtreamAccount, categoryId: String?) = Result.success(movies)
            override suspend fun series(acc: XtreamAccount, categoryId: String?) = Result.success(emptyList<XtreamSeriesItem>())
            override suspend fun seriesInfo(acc: XtreamAccount, seriesId: Int): Result<XtreamSeriesDetail> = Result.failure(UnsupportedOperationException())
            override suspend fun shortEpg(acc: XtreamAccount, streamId: Int, limit: Int) = Result.success(emptyList<XtreamProgram>())
            override suspend fun resolveStreamUrl(acc: XtreamAccount, kind: String, streamId: Int, forceFresh: Boolean): String? = null
        }

        val sourceFlow = MutableStateFlow(PosterRatingSource.IMDB)
        val layoutPrefs = mockk<LayoutPreferenceDataStore> {
            every { posterCardWidthDp } returns flowOf(126)
            every { posterCardHeightDp } returns flowOf(189)
            every { posterCardCornerRadiusDp } returns flowOf(12)
            every { posterLabelsEnabled } returns flowOf(true)
            every { iptvStartOnLiveTv } returns flowOf(false)
            every { homeImdbRatingsVisibility } returns flowOf(HomeImdbRatingsVisibility.SHOW_ALL)
            every { posterRatingSource } returns sourceFlow
        }
        val mdbSettings = MDBListSettings(enabled = true, apiKey = "key")
        val mdbListSettingsDataStore = mockk<MDBListSettingsDataStore>(relaxed = true) {
            every { settings } returns flowOf(mdbSettings)
        }
        val mdbListRepository = mockk<MDBListRepository>(relaxed = true) {
            every { isAvailable(any()) } returns true
            coEvery { getPosterRatingsForTmdbBatch(any(), mdbSettings) } coAnswers {
                firstArg<List<com.nuvio.tv.data.repository.TmdbPosterLookup>>().associate { lookup ->
                    lookup.key to when (lookup.tmdbId) {
                        101 -> MDBListRatings(imdb = 6.0, tmdb = 62.0)
                        202 -> MDBListRatings(imdb = 8.9, tmdb = 71.0)
                        else -> MDBListRatings(imdb = 7.4, tmdb = 88.0)
                    }
                }
            }
        }

        val vm = XtreamHubViewModel(
            store = mockk<XtreamAccountStore> { every { accounts } returns MutableStateFlow(listOf(account)) },
            clientFactory = mockk<IptvClientFactory> { every { clientFor(any()) } returns provider },
            registry = XtreamItemRegistry(),
            liveStore = mockk<XtreamLiveStore>(relaxed = true) { every { recents } returns flowOf(emptyList()) },
            selectionStore = mockk<XtreamHubSelectionStore>(relaxed = true) {
                coEvery { read() } returns RememberedHubSelection(account.id, XtreamSection.MOVIES.name)
            },
            libraryRepository = mockk<LibraryRepository>(relaxed = true) { every { libraryItems } returns flowOf(emptyList()) },
            fileStore = mockk(relaxed = true),
            contentDb = mockk(relaxed = true),
            matchIndex = mockk(relaxed = true) {
                coEvery { categoriesFor(any(), any()) } returns emptyList()
                coEvery { builtAt(any(), any()) } returns null
            },
            posterEnricher = mockk(relaxed = true) { every { updates } returns MutableSharedFlow() },
            failover = mockk(relaxed = true) { every { lastFailedServerUrl(any()) } returns null },
            metaRepository = mockk(relaxed = true),
            mdbListRepository = mdbListRepository,
            mdbListSettingsDataStore = mdbListSettingsDataStore,
            layoutPreferenceDataStore = layoutPrefs,
            context = mockk<Context>(relaxed = true) { every { getString(any()) } returns "unreachable" },
            resolver = mockk(relaxed = true),
            savedStateHandle = androidx.lifecycle.SavedStateHandle(),
        )

        runCurrent()
        vm.setVodSortOrder(VodSortOrder.RATING)
        vm.loadCategory("cat1")
        // Wait for Dispatchers.IO batch rating lookups to complete and post back to state.
        val deadline = System.currentTimeMillis() + 5_000L
        while (System.currentTimeMillis() < deadline) {
            runCurrent()
            val items = vm.uiState.value.itemsByCategory["cat1"].orEmpty()
            if (items.size == 3 && items.all { it.posterImdbRating != null }) break
            Thread.sleep(20)
        }
        runCurrent()

        // Under IMDb source: 202 (8.9) -> 303 (7.4) -> 101 (6.0)
        assertEquals(
            listOf("IMDb Masterpiece", "TMDB Darling", "Panel Favorite"),
            vm.uiState.value.itemsByCategory["cat1"]?.map { it.name },
        )

        // Switching to TMDB re-orders immediately: 303 (8.8) -> 202 (7.1) -> 101 (6.2)
        sourceFlow.value = PosterRatingSource.TMDB
        runCurrent()
        assertEquals(
            listOf("TMDB Darling", "IMDb Masterpiece", "Panel Favorite"),
            vm.uiState.value.itemsByCategory["cat1"]?.map { it.name },
        )

        // Switching back to CATALOG restores panel rating order: 101 (9.2) -> 303 (6.5) -> 202 (5.8)
        sourceFlow.value = PosterRatingSource.CATALOG
        runCurrent()
        assertEquals(
            listOf("Panel Favorite", "TMDB Darling", "IMDb Masterpiece"),
            vm.uiState.value.itemsByCategory["cat1"]?.map { it.name },
        )
    }
}
