package com.nuvio.tv.ui.screens

import androidx.lifecycle.SavedStateHandle
import com.nuvio.tv.core.contracts.*
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.data.local.MDBListSettingsDataStore
import com.nuvio.tv.data.repository.MDBListRepository
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.HomeImdbRatingsVisibility
import com.nuvio.tv.domain.model.MDBListRatings
import com.nuvio.tv.domain.model.MDBListSettings
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterRatingSource
import com.nuvio.tv.domain.model.PosterShape
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ServerCatalogViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(dispatcher)
        HomeSectionContributorRegistry.resetForTest()
    }

    @After
    fun cleanup() {
        HomeSectionContributorRegistry.resetForTest()
        Dispatchers.resetMain()
    }

    private fun layoutPrefs(
        source: PosterRatingSource = PosterRatingSource.CATALOG,
        visibility: HomeImdbRatingsVisibility = HomeImdbRatingsVisibility.SHOW_ALL
    ): LayoutPreferenceDataStore = mockk(relaxed = true) {
        every { posterRatingSource } returns flowOf(source)
        every { homeImdbRatingsVisibility } returns flowOf(visibility)
    }

    private fun mdbSettingsStore(
        settings: MDBListSettings = MDBListSettings()
    ): MDBListSettingsDataStore = mockk(relaxed = true) {
        every { this@mockk.settings } returns flowOf(settings)
    }

    @Test
    fun `pagination failure keeps loaded items and retries the same offset`() = runTest(dispatcher) {
        val active = MutableStateFlow(1)
        val profile = mockk<ProfileManager> { every { activeProfileId } returns active }
        val item = MetaPreview(
            id = "item",
            type = ContentType.MOVIE,
            name = "Movie",
            poster = null,
            posterShape = PosterShape.POSTER,
            background = null,
            logo = null,
            description = null,
            releaseInfo = null,
            imdbRating = null,
            genres = emptyList()
        )
        var calls = 0
        val offsets = mutableListOf<Int?>()
        HomeSectionContributorRegistry.register(object : HomeSectionContributor {
            override val name = "test"
            override fun ownsSource(sourceKey: String) = true
            override suspend fun sections(forceRefresh: Boolean) = listOf(
                ContributedHomeRow("row", "source", "list", "Category", "Provider", "movie", listOf(item), true)
            )
            override suspend fun loadSourcePage(sourceKey: String, listId: String, skip: Int?): ContributedPage {
                offsets += skip
                if (calls++ == 0) throw java.io.IOException()
                return ContributedPage(listOf(item.copy(id = "second")), null)
            }
        })
        val vm = ServerCatalogViewModel(
            savedStateHandle = SavedStateHandle(mapOf("addonId" to ContributedRows.ADDON_ID, "catalogId" to "row")),
            serverCatalog = mockk(relaxed = true),
            profileManager = profile,
            mdbListRepository = mockk(relaxed = true),
            mdbListSettingsDataStore = mdbSettingsStore(),
            layoutPreferenceDataStore = layoutPrefs(),
            ioDispatcher = dispatcher
        )
        runCurrent()
        vm.loadMore()
        runCurrent()
        assertTrue(vm.failed.value)
        assertEquals(listOf("item"), vm.row.value!!.items.map { it.id })
        assertTrue(vm.row.value!!.hasMore)
        vm.retry()
        runCurrent()
        assertFalse(vm.failed.value)
        assertEquals(listOf(1, 1), offsets)
        assertEquals(listOf("item", "second"), vm.row.value!!.items.map { it.id })
        assertFalse(vm.row.value!!.hasMore)
        active.value = 2
        vm.loadMore()
        assertNull(vm.row.value)
    }

    @Test
    fun `enriches initial and paginated contributed items with MDBList ratings when source requires lookup`() = runTest(dispatcher) {
        val active = MutableStateFlow(1)
        val profile = mockk<ProfileManager> { every { activeProfileId } returns active }
        val firstItem = MetaPreview(
            id = "xtream:acct:vod:1",
            type = ContentType.MOVIE,
            name = "Club Kid",
            poster = null,
            posterShape = PosterShape.POSTER,
            background = null,
            logo = null,
            description = null,
            releaseInfo = "2024",
            imdbRating = 8.0f,
            genres = emptyList(),
            tmdbId = 1001
        )
        val secondItem = firstItem.copy(id = "xtream:acct:vod:2", name = "Second Movie", imdbRating = 7.0f, tmdbId = 1002)
        HomeSectionContributorRegistry.register(object : HomeSectionContributor {
            override val name = "iptv"
            override fun ownsSource(sourceKey: String) = true
            override suspend fun sections(forceRefresh: Boolean) = listOf(
                ContributedHomeRow("row", "source", "list", "Movies", "IPTV", "movie", listOf(firstItem), true)
            )
            override suspend fun loadSourcePage(sourceKey: String, listId: String, skip: Int?): ContributedPage =
                ContributedPage(listOf(secondItem), null)
        })
        val enabledSettings = MDBListSettings(enabled = true, apiKey = "key")
        val mdbRepo = mockk<MDBListRepository> {
            every { isAvailable(enabledSettings) } returns true
            coEvery { getPosterRatingsForPreviews(any(), enabledSettings) } coAnswers {
                firstArg<List<MetaPreview>>().associate { item ->
                    item.id to if (item.id.endsWith(":1")) MDBListRatings(imdb = 7.9, tmdb = 76.0)
                    else MDBListRatings(imdb = 8.3, tmdb = 81.0)
                }
            }
        }

        val vm = ServerCatalogViewModel(
            savedStateHandle = SavedStateHandle(mapOf("addonId" to ContributedRows.ADDON_ID, "catalogId" to "row")),
            serverCatalog = mockk(relaxed = true),
            profileManager = profile,
            mdbListRepository = mdbRepo,
            mdbListSettingsDataStore = mdbSettingsStore(enabledSettings),
            layoutPreferenceDataStore = layoutPrefs(source = PosterRatingSource.IMDB),
            ioDispatcher = dispatcher
        )
        runCurrent()

        val initialItem = vm.row.value!!.items.single()
        assertEquals(7.9f, initialItem.posterImdbRating)
        assertEquals(7.6f, initialItem.posterTmdbRating)

        vm.loadMore()
        runCurrent()

        val allItems = vm.row.value!!.items
        assertEquals(2, allItems.size)
        assertEquals(7.9f, allItems[0].posterImdbRating)
        assertEquals(8.3f, allItems[1].posterImdbRating)
        assertEquals(8.1f, allItems[1].posterTmdbRating)
        coVerify(exactly = 1) { mdbRepo.getPosterRatingsForPreviews(match { it.singleOrNull()?.id == "xtream:acct:vod:1" }, enabledSettings) }
        coVerify(exactly = 1) { mdbRepo.getPosterRatingsForPreviews(match { it.singleOrNull()?.id == "xtream:acct:vod:2" }, enabledSettings) }
    }
}
