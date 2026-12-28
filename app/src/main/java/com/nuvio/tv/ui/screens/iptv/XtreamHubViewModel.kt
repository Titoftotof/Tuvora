package com.nuvio.tv.ui.screens.iptv

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.core.iptv.BoundedLoad
import com.nuvio.tv.core.iptv.IptvClientFactory
import com.nuvio.tv.core.iptv.IptvImportProgress
import com.nuvio.tv.core.iptv.IptvLoadFailurePolicy
import com.nuvio.tv.core.iptv.IptvPanelGuard
import com.nuvio.tv.core.iptv.LoadOutcome
import com.nuvio.tv.core.iptv.LoadStatus
import com.nuvio.tv.core.iptv.LoadSurface
import com.nuvio.tv.core.iptv.XtreamAccount
import com.nuvio.tv.core.iptv.XtreamCategory
import com.nuvio.tv.core.iptv.XtreamItemRegistry
import com.nuvio.tv.core.iptv.XtreamResolvedItem
import com.nuvio.tv.core.iptv.isM3UBacked
import com.nuvio.tv.core.iptv.isM3UFile
import com.nuvio.tv.core.iptv.isXtream
import com.nuvio.tv.core.iptv.match.VodSortOrder
import androidx.compose.runtime.Immutable
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.data.local.MDBListSettingsDataStore
import com.nuvio.tv.data.local.XtreamAccountStore
import com.nuvio.tv.data.local.LiveChannelRef
import com.nuvio.tv.data.local.XtreamHubSelectionStore
import com.nuvio.tv.data.local.XtreamLiveStore
import com.nuvio.tv.data.repository.MDBListRepository
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.LibraryEntryInput
import com.nuvio.tv.domain.model.MDBListRatings
import com.nuvio.tv.domain.model.MDBListSettings
import com.nuvio.tv.domain.model.PosterRatingSource
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.repository.LibraryRepository
import com.nuvio.tv.domain.repository.MetaRepository
import com.nuvio.tv.ui.util.formatHeroRuntime
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import javax.inject.Inject

enum class XtreamSection { LIVE, MOVIES, SERIES }

/** The content-type key this section maps to in [XtreamAccount.contentTypes]. */
val XtreamSection.typeKey: String
    get() = when (this) {
        XtreamSection.LIVE -> XtreamAccount.TYPE_LIVE
        XtreamSection.MOVIES -> XtreamAccount.TYPE_MOVIES
        XtreamSection.SERIES -> XtreamAccount.TYPE_SERIES
    }

/** One browsable item in the hub: a movie/series opens a detail; a channel plays directly. */
data class XtreamHubItem(
    val cardId: String,        // MetaPreview id used for card key + click matching
    val name: String,
    val poster: String?,
    val isLive: Boolean,
    val contentId: String?,    // movies/series -> xtream: detail id
    val streamUrl: String?,    // live -> direct play url
    val detailType: String = "movie",  // "movie" | "series"
    /** Provider's own score, straight from the indexed catalog. Live rows never carry one. */
    val imdbRating: Float? = null,
    val year: Int? = null,
    val addedAt: Long? = null,
    val tmdbId: Int? = null,
    val posterImdbRating: Float? = null,
    val posterTmdbRating: Float? = null,
) {
    fun resolvedPosterRatingWithSource(source: PosterRatingSource): com.nuvio.tv.domain.model.ResolvedPosterRating? =
        source.resolveRatingWithSource(
            catalogRating = imdbRating,
            posterImdbRating = posterImdbRating,
            posterTmdbRating = posterTmdbRating,
        )

    fun resolvedPosterRating(source: PosterRatingSource): Float? =
        resolvedPosterRatingWithSource(source)?.score

    fun hasResolvedPosterSourceRatings(): Boolean =
        posterImdbRating != null || posterTmdbRating != null
}

/**
 * Home-screen-parity hero metadata for the currently focused VOD movie or series.
 * Starts with instant catalog info (title + provider rating) and upgrades asynchronously
 * with TMDB/provider details (backdrop, logo, synopsis, genres, runtime, year, age/status,
 * language, IMDb/MDBList ratings) after a brief focus debounce.
 */
@Immutable
data class VodHeroPreview(
    val cardId: String,
    val title: String,
    val logo: String? = null,
    val backdrop: String? = null,
    val description: String? = null,
    val isSeries: Boolean = false,
    val genres: List<String> = emptyList(),
    val runtimeText: String? = null,
    val yearText: String? = null,
    val ageRatingText: String? = null,
    val statusText: String? = null,
    val languageText: String? = null,
    val imdbRating: Float? = null,
    val mdbListRatings: MDBListRatings? = null,
    val enriched: Boolean = false,
)

data class XtreamHubUiState(
    val accounts: List<XtreamAccount> = emptyList(),
    val hasConfiguredAccounts: Boolean = accounts.isNotEmpty(),
    val selectedAccountId: String? = null,
    val section: XtreamSection = XtreamSection.MOVIES,
    val categories: List<XtreamCategory> = emptyList(),
    val itemsByCategory: Map<String, List<XtreamHubItem>> = emptyMap(),
    /** categoryId -> more rows exist past the loaded window (item 5). */
    val hasMoreByCategory: Map<String, Boolean> = emptyMap(),
    /** categoryId -> known exact total rows in the category (sort-order independent). */
    val totalCountByCategory: Map<String, Int> = emptyMap(),
    /** The category-list load. Entered only through [BoundedLoad], so it always ends (see that file). */
    val categoriesLoad: LoadStatus = LoadStatus.Idle,
    /**
     * Each row's load, by category id. [LoadStatus.Failed] keeps the row on the page with its Retry tile
     * (a failure used to read as an empty category and the row vanished); a failed row is asked again only
     * by that Retry or a "catalog landed" event — never by composing it again.
     */
    val rowLoads: Map<String, LoadStatus> = emptyMap(),
    val catalogueGeneration: Long = 0L,
    val error: String? = null,
    // The user's poster-size preference (Layout settings) — the hub's rails derive their card
    // size from the SAME source as the Modern home rows so the two surfaces always match.
    val posterCardWidthDp: Int = 126,
    val posterCardHeightDp: Int = 189,
    val posterCardCornerRadiusDp: Int = 12,
    val posterLabelsEnabled: Boolean = true,
    /** Mirrors the Home "overall ratings" toggle so the hub hides poster scores with it. */
    val showImdbRatings: Boolean = true,
    /** Mirrors the Home "poster rating source" setting (Catalog / IMDb / TMDB). */
    val posterRatingSource: PosterRatingSource = PosterRatingSource.CATALOG,
    /** Active sort order for Movies & Series grids (default: newest added in playlist). */
    val vodSortOrder: VodSortOrder = VodSortOrder.RECENTLY_ADDED,
    /** Active in-section search query for IPTV Movies & Series (blank = no search). */
    val vodSearchQuery: String = "",
    val vodSearchResults: List<XtreamHubItem> = emptyList(),
    val vodSearchLoad: LoadStatus = LoadStatus.Idle,
    /** Mirrors Home's MDBList hero toggle & provider ordering. */
    val mdbListShowOnHero: Boolean = false,
    val mdbListRatingOrder: List<String> = MDBListSettings.DEFAULT_RATING_ORDER,
) {
    val selectedAccount: XtreamAccount? get() = accounts.firstOrNull { it.id == selectedAccountId }
    val loading: Boolean get() = categoriesLoad is LoadStatus.Loading
}

/**
 * Rows per category window (item 5). A category is loaded window-by-window — first window on
 * row-compose, the next appended as focus nears the row's end — instead of materializing a
 * 10k-item category as one List.
 */
private const val PAGE_SIZE = 400
private const val INITIAL_VOD_PAGE_SIZE = 80
private const val RATING_SORT_INITIAL_VOD_PAGE_SIZE = 200

/** Only for the local Xtream index. The extra row is a lookahead, never a displayed item. */
internal class IndexedHubWindow(
    section: XtreamSection,
    offset: Int,
    initialPageSize: Int = INITIAL_VOD_PAGE_SIZE,
) {
    private val size = if (section != XtreamSection.LIVE && offset == 0) initialPageSize else PAGE_SIZE
    val queryLimit = size + 1

    fun <T> split(rows: List<T>): Pair<List<T>, Boolean> = rows.take(size) to (rows.size > size)
}

internal fun sortXtreamVodItems(
    items: List<XtreamHubItem>,
    sortOrder: VodSortOrder,
    ratingSource: PosterRatingSource = PosterRatingSource.CATALOG,
): List<XtreamHubItem> {
    if (items.size <= 1 || sortOrder == VodSortOrder.PLAYLIST_ORDER) return items
    return when (sortOrder) {
        VodSortOrder.PLAYLIST_ORDER -> items
        VodSortOrder.RECENTLY_ADDED -> items.sortedWith(
            compareBy<XtreamHubItem> { if ((it.addedAt ?: 0L) > 0L) 0 else 1 }
                .thenByDescending { it.addedAt ?: 0L }
        )
        VodSortOrder.RATING -> items.sortedWith(
            compareBy<XtreamHubItem> { if ((it.resolvedPosterRating(ratingSource) ?: 0f) > 0f) 0 else 1 }
                .thenByDescending { it.resolvedPosterRating(ratingSource) ?: 0f }
                .thenByDescending { it.imdbRating ?: 0f }
        )
        VodSortOrder.RELEASE_YEAR -> items.sortedWith(
            compareBy<XtreamHubItem> { if ((it.year ?: 0) > 0) 0 else 1 }
                .thenByDescending { it.year ?: 0 }
                .thenBy { if ((it.resolvedPosterRating(ratingSource) ?: 0f) > 0f) 0 else 1 }
                .thenByDescending { it.resolvedPosterRating(ratingSource) ?: 0f }
        )
    }
}

/** How many category fetches may be in flight (fetching + parsing) at the same time. */
private const val MAX_CONCURRENT_CATEGORY_LOADS = 3

/** How many categories keep their loaded items cached — see itemsCache. */
private const val MAX_LOADED_CATEGORIES = 40

/** Past this many claimed fetches, best-effort prefetches are DROPPED rather than queued. */
private const val MAX_OUTSTANDING_CATEGORY_LOADS = 6

/** Focus debounce before fetching rich hero metadata when browsing inside the poster grid. */
private const val HERO_ENRICH_DEBOUNCE_MS = 380L

/** Longer debounce while moving across the left category column so visible posters download first. */
private const val HERO_ENRICH_CATEGORY_BROWSE_DEBOUNCE_MS = 650L

/** Bounded in-memory LRU cache of enriched VOD hero previews for instant back-and-forth scrolling. */
private const val MAX_CACHED_HERO_PREVIEWS = 80

/**
 * Drives the top-level IPTV hub: pick an account (dropdown), pick a section (Live/Movies/Series),
 * browse category rows. Channels play directly; movies/series open the native detail (which the
 * meta + stream short-circuits handle). Per-category lazy loading (catalogs can be 100k+ items)
 * with a small bounded lookahead ([prefetchCategory]) so the next rows arrive filled in.
 */
@HiltViewModel
class XtreamHubViewModel @Inject constructor(
    private val store: XtreamAccountStore,
    private val clientFactory: IptvClientFactory,
    private val registry: XtreamItemRegistry,
    private val liveStore: XtreamLiveStore,
    private val selectionStore: XtreamHubSelectionStore,
    private val libraryRepository: LibraryRepository,
    private val fileStore: com.nuvio.tv.core.iptv.content.M3UFileStore,
    private val contentDb: com.nuvio.tv.core.iptv.content.IptvContentDb,
    private val resolver: com.nuvio.tv.core.iptv.match.XtreamTmdbResolver,
    private val matchIndex: com.nuvio.tv.core.iptv.match.XtreamMatchIndex,
    private val posterEnricher: com.nuvio.tv.core.iptv.match.PosterEnricher,
    /** Step 0.3b: which of a playlist's servers failed last — the host the error card names. */
    private val failover: com.nuvio.tv.core.iptv.PlaylistServerFailover,
    private val metaRepository: MetaRepository,
    private val mdbListRepository: MDBListRepository,
    private val mdbListSettingsDataStore: MDBListSettingsDataStore,
    layoutPreferenceDataStore: LayoutPreferenceDataStore,
    @ApplicationContext private val context: Context,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val fixedSection: XtreamSection? = savedStateHandle
        .get<String>(ARG_FIXED_SECTION)
        ?.let { raw -> XtreamSection.entries.firstOrNull { it.name == raw } }

    // Starts in a bounded Loading (the accounts store has not answered yet), so even a store that never
    // emits ends the wait at the page deadline instead of an indefinite blank page.
    private val _uiState = MutableStateFlow(
        XtreamHubUiState(
            section = fixedSection ?: XtreamSection.LIVE,
            categoriesLoad = BoundedLoad.begin(LoadSurface.HUB_CATEGORIES)
        )
    )
    val uiState: StateFlow<XtreamHubUiState> = _uiState.asStateFlow()

    /**
     * Separate from [uiState] so hero enrichment updates (baseline -> TMDB -> MDBList) recompose
     * ONLY [VodHeroBanner] instead of the whole screen, category sidebar, and poster grid.
     */
    private val _focusedHeroPreview = MutableStateFlow<VodHeroPreview?>(null)
    val focusedHeroPreview: StateFlow<VodHeroPreview?> = _focusedHeroPreview.asStateFlow()

    /** Recently-watched channels, newest first — the hub's "Recent Channels" row. */
    val recents: StateFlow<List<XtreamHubItem>> = liveStore.recents
        .map { refs -> refs.map { it.toHubItem() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Live channel ids currently in the platform Library (for the favorite star). */
    val favoriteLiveIds: StateFlow<Set<String>> = libraryRepository.libraryItems
        .map { items -> items.filter { XtreamItemRegistry.isLiveContentId(it.id) }.map { it.id }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    /**
     * Categories with a fetch claimed (queued or running), keyed "accountId|section|categoryId" —
     * the single-flight guard. Released in a `finally`, so a cancelled/failed fetch can be retried
     * (the old never-released "requested" set stranded a row as empty forever). Only ever touched
     * from the main dispatcher (composition + viewModelScope), so it needs no lock.
     */
    private val inFlightCategories = mutableSetOf<String>()

    // In-memory caches so switching sections/accounts and coming back is instant (no spinner, no re-fetch).
    private val pendingHeals = mutableSetOf<String>()
    private val catalogEpochs = mutableMapOf<String, Long>()
    private fun catalogEpoch(id: String) = catalogEpochs[id] ?: 0L
    private val cacheCheckedAt = mutableMapOf<String, Long>()
    private val categoriesCache = mutableMapOf<String, List<XtreamCategory>>()          // "accountId|section"

    /**
     * Loaded category items, LRU-bounded. This map used to only grow for the ViewModel's whole
     * life — every category ever browsed, across sections and accounts, stayed retained (and
     * every item in it is retained a second time by XtreamItemRegistry). On 2 GB sticks that
     * unbounded growth is heap the player and Coil don't get. Past the cap the
     * least-recently-loaded category drops and re-fetches if scrolled back to — a cheap
     * category call. (research/iptv-catalog-loading.md)
     */
    private val itemsCache = object : LinkedHashMap<String, List<XtreamHubItem>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<XtreamHubItem>>): Boolean =
            size > MAX_LOADED_CATEGORIES
    }
    private val hasMoreCache = mutableMapOf<String, Boolean>()
    private val totalCountCache = mutableMapOf<String, Int>()
    private var prewarmJob: Job? = null
    // Declared above init because IptvCatalogChanges.state is a StateFlow collected on
    // Dispatchers.Main.immediate and invokes onCatalogLanded() synchronously during construction.
    private val deferredPosters = mutableMapOf<Pair<String, XtreamSection>, Pair<String, List<Int>>>()

    // A single category can be tens of MB of JSON on a real panel, so the row lookahead must never
    // turn into a fan-out: at most MAX_CONCURRENT_CATEGORY_LOADS responses are ever being fetched
    // and parsed at once, and best-effort prefetches are dropped as soon as
    // MAX_OUTSTANDING_CATEGORY_LOADS fetches are already claimed (which also makes prefetch back
    // off by itself while the user flings and the visible rows are hogging the pipe).
    private val categoryLoadGate = Semaphore(MAX_CONCURRENT_CATEGORY_LOADS)

    // Hero preview enrichment state: single cancellable job + bounded LRU cache so fast D-pad
    // scrolling never spams network requests and returning to a card is 0ms instant.
    @Volatile
    private var currentMdbListSettings: MDBListSettings = MDBListSettings()
    @Volatile
    private var currentPosterRatingSource: PosterRatingSource = PosterRatingSource.CATALOG
    private val posterRatingCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Float?, Float?>>()
    private val posterRatingNegativeKeys = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val posterRatingInFlightKeys = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    @Volatile
    private var focusedHeroCardId: String? = null
    private var focusedHeroJob: Job? = null
    private var vodSearchJob: Job? = null
    private val heroPreviewCache = object : LinkedHashMap<String, VodHeroPreview>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, VodHeroPreview>): Boolean =
            size > MAX_CACHED_HERO_PREVIEWS
    }

    init {
        viewModelScope.launch {
            mdbListSettingsDataStore.settings
                .distinctUntilChanged()
                .collect { settings ->
                    currentMdbListSettings = settings
                    posterRatingNegativeKeys.clear()
                    _uiState.update {
                        it.copy(
                            mdbListShowOnHero = settings.enabled && settings.showOnHero,
                            mdbListRatingOrder = settings.enabledRatingOrder(),
                        )
                    }
                    if (shouldFetchPosterRatings()) {
                        enqueuePosterRatingsForVisibleState()
                    }
                }
        }
        viewModelScope.launch {
            var seen = emptyMap<com.nuvio.tv.core.iptv.IptvCatalogKey, Long>()
            com.nuvio.tv.core.iptv.IptvCatalogChanges.state.collect { revisions ->
                revisions.forEach { (key, revision) ->
                    val id = key.accountId
                    if (seen[key] != revision) {
                        onCatalogLanded(id)
                    }
                }
                seen = revisions
            }
        }
        // Track the poster-size preference so the hub's rails resize live with Layout settings,
        // exactly like the home rows do.
        viewModelScope.launch {
            combine(
                layoutPreferenceDataStore.posterCardWidthDp,
                layoutPreferenceDataStore.posterCardHeightDp,
                layoutPreferenceDataStore.posterCardCornerRadiusDp,
                layoutPreferenceDataStore.posterLabelsEnabled
            ) { widthDp, heightDp, cornerRadiusDp, labelsEnabled ->
                CardPrefs(widthDp, heightDp, cornerRadiusDp, labelsEnabled)
            }
                .distinctUntilChanged()
                .collect { prefs ->
                    _uiState.update {
                        it.copy(
                            posterCardWidthDp = prefs.widthDp,
                            posterCardHeightDp = prefs.heightDp,
                            posterCardCornerRadiusDp = prefs.cornerRadiusDp,
                            posterLabelsEnabled = prefs.labelsEnabled
                        )
                    }
                }
        }
        // Poster scores follow the same Home toggle the rows use, so one switch decides both.
        viewModelScope.launch {
            layoutPreferenceDataStore.homeImdbRatingsVisibility
                .map { it.showRatings }
                .distinctUntilChanged()
                .collect { show ->
                    _uiState.update { it.copy(showImdbRatings = show) }
                    if (show && shouldFetchPosterRatings()) {
                        enqueuePosterRatingsForVisibleState()
                    }
                }
        }
        viewModelScope.launch {
            layoutPreferenceDataStore.posterRatingSource
                .distinctUntilChanged()
                .collect { source ->
                    currentPosterRatingSource = source
                    reSortCachedRatingLists(source)
                    _uiState.update { state ->
                        val resortVisible =
                            state.section != XtreamSection.LIVE &&
                                (state.vodSortOrder == VodSortOrder.RATING || state.vodSortOrder == VodSortOrder.RELEASE_YEAR)
                        if (!resortVisible) {
                            state.copy(posterRatingSource = source)
                        } else {
                            val resortedCategories = state.itemsByCategory.mapValues { (_, list) ->
                                sortXtreamVodItems(list, state.vodSortOrder, source)
                            }
                            val resortedSearch = if (state.vodSearchResults.size > 1) {
                                sortXtreamVodItems(state.vodSearchResults, state.vodSortOrder, source)
                            } else {
                                state.vodSearchResults
                            }
                            state.copy(
                                posterRatingSource = source,
                                itemsByCategory = resortedCategories,
                                vodSearchResults = resortedSearch,
                            )
                        }
                    }
                    if (shouldFetchPosterRatings()) {
                        posterRatingNegativeKeys.clear()
                        enqueuePosterRatingsForVisibleState()
                    }
                }
        }
        viewModelScope.launch {
            // Lazily enriched posters (PosterEnricher) patch loaded rows in place — the DB row
            // is already updated, this just repaints cards that are on screen right now.
            posterEnricher.updates.collect { u -> applyPosterUpdate(u) }
        }
        viewModelScope.launch {
            // Self-heal, event-driven (never a poll): an import the page gave up waiting on has landed, or
            // a playlist's catalog index finished building — show it, and ask the failed rows once more.
            IptvImportProgress.completed.collect { onCatalogLanded(it) }
        }
        viewModelScope.launch {
            // Fix 1 (sticky provider): what the last visit left on screen, read BEFORE the first
            // accounts emission so a fresh entry restores it instead of resetting to the first
            // account. The section seeds once; after that the in-memory state is the truth.
            val remembered = selectionStore.read()
            val startOnLiveTv = if (fixedSection == null) {
                layoutPreferenceDataStore.iptvStartOnLiveTv.first()
            } else {
                false
            }
            var restoreSection = true
            // Keep observing so playlist edits/enables from Settings refresh a hub VM that
            // stayed on the backstack (a one-shot first() served stale accounts until death).
            store.accounts
                .map { list -> list.isNotEmpty() to list.filter { it.availableOnDevice } }
                .distinctUntilChanged()
                .collect { (hasConfiguredAccounts, accounts) ->
                    val selected = resolveStickyAccount(_uiState.value.selectedAccountId, remembered.accountId, accounts)
                    val section = if (fixedSection != null) {
                        restoreSection = false
                        fixedSection
                    } else {
                        val wanted = if (restoreSection) {
                            restoreSection = false
                            if (startOnLiveTv) {
                                XtreamSection.LIVE
                            } else {
                                resolveStickySection(remembered.section, _uiState.value.section)
                            }
                        } else {
                            _uiState.value.section
                        }
                        // A disabled content type hides its tab — never leave the section on one.
                        coerceSection(wanted, accounts.firstOrNull { it.id == selected })
                    }
                    _uiState.update { it.copy(accounts = accounts, hasConfiguredAccounts = hasConfiguredAccounts, selectedAccountId = selected, section = section) }
                    if (accounts.isEmpty()) {
                        _uiState.update { it.copy(categoriesLoad = LoadStatus.Idle) }
                    } else {
                        loadCategories()
                    }
                }
        }
        // Keep the selected provider synchronized across split IPTV screens (Live TV / Movies / Series).
        viewModelScope.launch {
            selectionStore.selectedAccountId.collect { sharedAccountId ->
                if (sharedAccountId == null) return@collect
                val current = _uiState.value
                if (current.selectedAccountId == sharedAccountId) return@collect
                if (current.accounts.none { it.id == sharedAccountId }) return@collect
                selectAccountInternal(sharedAccountId, persist = false)
            }
        }
    }

    fun selectAccount(accountId: String) {
        selectAccountInternal(accountId, persist = true)
    }

    private fun selectAccountInternal(accountId: String, persist: Boolean) {
        if (accountId == _uiState.value.selectedAccountId) return
        // Whatever browse work the OLD provider still has queued belongs to a screen the user just
        // left — drop it rather than let it drain ahead of the new provider (which may share the
        // same throttled host; measured on a phone: Xtream posters waiting minutes behind an
        // abandoned Stalker scroll backlog).
        com.nuvio.tv.core.iptv.stalker.StalkerPlaybackTraffic.onProviderSwitched()
        posterEnricher.onProviderSwitched(accountId)
        val section = fixedSection ?: coerceSection(_uiState.value.section, _uiState.value.accounts.firstOrNull { it.id == accountId })
        vodSearchJob?.cancel()
        vodSearchJob = null
        clearFocusedHero()
        _uiState.update {
            it.copy(
                selectedAccountId = accountId,
                section = section,
                categories = emptyList(),
                itemsByCategory = emptyMap(),
                hasMoreByCategory = emptyMap(),
                totalCountByCategory = emptyMap(),
                rowLoads = emptyMap(),
                vodSearchQuery = "",
                vodSearchResults = emptyList(),
                vodSearchLoad = LoadStatus.Idle,
            )
        }
        if (persist) rememberSelection()
        loadCategories()
    }

    private fun effectiveSortOrder(section: XtreamSection, sortOrder: VodSortOrder = _uiState.value.vodSortOrder): VodSortOrder =
        if (section == XtreamSection.LIVE) VodSortOrder.PLAYLIST_ORDER else sortOrder

    private fun itemsCacheKey(accountId: String, section: XtreamSection, sortOrder: VodSortOrder, categoryId: String): String =
        "$accountId|$section|${effectiveSortOrder(section, sortOrder).name}|$categoryId"

    private fun totalCountCacheKey(accountId: String, section: XtreamSection, categoryId: String): String =
        "$accountId|$section|$categoryId"

    private fun cachedTotalCounts(accountId: String, section: XtreamSection, categoryIds: Iterable<String>): Map<String, Int> =
        categoryIds.mapNotNull { catId -> totalCountCache[totalCountCacheKey(accountId, section, catId)]?.let { catId to it } }.toMap()

    fun setVodSortOrder(order: VodSortOrder) {
        val current = _uiState.value
        if (current.vodSortOrder == order) return
        clearFocusedHero()
        val acc = current.selectedAccount
        val section = current.section
        val cachedItems = if (acc != null && section != XtreamSection.LIVE) {
            current.categories.mapNotNull { c ->
                val cacheKey = itemsCacheKey(acc.id, section, order, c.id)
                itemsCache[cacheKey]?.let { list ->
                    val hydrated = hydrateAndSort(list, order)
                    if (hydrated != list) itemsCache[cacheKey] = hydrated
                    c.id to hydrated
                }
            }.toMap()
        } else {
            emptyMap()
        }
        val cachedHasMore = if (acc != null && section != XtreamSection.LIVE) {
            cachedItems.keys.associateWith { catId ->
                hasMoreCache[itemsCacheKey(acc.id, section, order, catId)] == true
            }
        } else {
            emptyMap()
        }
        val cachedTotals = if (acc != null && section != XtreamSection.LIVE) {
            cachedTotalCounts(acc.id, section, current.categories.map { it.id })
        } else {
            emptyMap()
        }
        val sortedSearchResults = if (current.vodSearchResults.size > 1) {
            sortVodItems(current.vodSearchResults, order)
        } else {
            current.vodSearchResults
        }
        _uiState.update {
            it.copy(
                vodSortOrder = order,
                itemsByCategory = cachedItems,
                hasMoreByCategory = cachedHasMore,
                totalCountByCategory = cachedTotals,
                rowLoads = cachedItems.mapValues { (_, list) -> if (list.isEmpty()) LoadStatus.Empty else LoadStatus.Loaded },
                vodSearchResults = sortedSearchResults,
            )
        }
        if (shouldFetchPosterRatings()) {
            enqueuePosterRatingsForVisibleState()
        }
    }

    fun selectSection(section: XtreamSection) {
        if (fixedSection != null || section == _uiState.value.section) return
        prewarmJob?.cancel()
        vodSearchJob?.cancel()
        vodSearchJob = null
        clearFocusedHero()
        val acc = _uiState.value.selectedAccount
        val sortOrder = effectiveSortOrder(section)
        val catKey = acc?.let { "${it.id}|$section" }
        val cached = if (catKey != null && section != XtreamSection.LIVE) categoriesCache[catKey] else null
        if (acc != null && cached != null && acc.typeEnabled(section.typeKey)) {
            val visible = cached.filter { acc.allowsCategory(section.typeKey, it.id, it.name) }
            val items = visible.mapNotNull { c ->
                val cacheKey = itemsCacheKey(acc.id, section, sortOrder, c.id)
                itemsCache[cacheKey]?.let { list ->
                    val hydrated = hydrateAndSort(list, sortOrder)
                    if (hydrated != list) itemsCache[cacheKey] = hydrated
                    c.id to hydrated
                }
            }.toMap()
            val hasMore = items.keys.associateWith { catId -> hasMoreCache[itemsCacheKey(acc.id, section, sortOrder, catId)] == true }
            val totalCounts = cachedTotalCounts(acc.id, section, visible.map { it.id })
            deferredPosters.remove(acc.id to section)?.let { (key, missing) ->
                if (items.keys.any { itemsCacheKey(acc.id, section, sortOrder, it) == key }) {
                    viewModelScope.launch { resolver.ensureIndexed(acc, section.matchKind) }
                    if (missing.isNotEmpty()) posterEnricher.enqueue(acc, section.matchKind, missing)
                }
            }
            _uiState.update {
                it.copy(
                    section = section,
                    categories = visible,
                    itemsByCategory = items,
                    hasMoreByCategory = hasMore,
                    totalCountByCategory = totalCounts,
                    rowLoads = items.mapValues { (_, list) -> if (list.isEmpty()) LoadStatus.Empty else LoadStatus.Loaded },
                    categoriesLoad = if (visible.isEmpty()) LoadStatus.Empty else LoadStatus.Loaded,
                    vodSearchQuery = "",
                    vodSearchResults = emptyList(),
                    vodSearchLoad = LoadStatus.Idle,
                    error = null,
                )
            }
            if (items.isNotEmpty()) {
                enqueuePosterRatingsForItems(items.values.flatten())
            }
            rememberSelection()
            return
        }
        _uiState.update {
            it.copy(
                section = section,
                categories = emptyList(),
                itemsByCategory = emptyMap(),
                hasMoreByCategory = emptyMap(),
                totalCountByCategory = emptyMap(),
                rowLoads = emptyMap(),
                vodSearchQuery = "",
                vodSearchResults = emptyList(),
                vodSearchLoad = LoadStatus.Idle,
            )
        }
        rememberSelection()
        loadCategories()
    }

    /** Clears the active IPTV Movies/Series search query and results. */
    fun clearVodSearch() {
        vodSearchJob?.cancel()
        vodSearchJob = null
        _uiState.update {
            it.copy(
                vodSearchQuery = "",
                vodSearchResults = emptyList(),
                vodSearchLoad = LoadStatus.Idle,
            )
        }
    }

    /** Searches Movies or Series within the active IPTV playlist (Xtream, M3U, or Stalker). */
    fun searchVod(query: String) {
        val trimmed = query.trim()
        val current = _uiState.value
        val acc = current.selectedAccount ?: return
        val section = current.section
        if (section == XtreamSection.LIVE) return
        if (trimmed.isBlank()) {
            clearVodSearch()
            return
        }
        vodSearchJob?.cancel()
        val epoch = catalogEpoch(acc.id)
        _uiState.update {
            it.copy(
                vodSearchQuery = trimmed,
                vodSearchResults = emptyList(),
                vodSearchLoad = BoundedLoad.begin(LoadSurface.HUB_ROW),
            )
        }
        vodSearchJob = viewModelScope.launch(Dispatchers.IO) {
            val outcome = BoundedLoad.run(
                surface = LoadSurface.HUB_ROW,
                isEmpty = { it.isEmpty() },
                report = mapOf("source_type" to acc.sourceType, "section" to "${section.name.lowercase()}_search"),
            ) {
                executeVodSearch(acc, section, trimmed)
            }
            if (catalogEpoch(acc.id) != epoch || !isCurrent(acc.id, section)) return@launch
            val found = outcome.valueOrNull()
            if (found != null) {
                val hydrated = hydrateAndSort(found, _uiState.value.vodSortOrder)
                _uiState.update {
                    it.copy(
                        vodSearchResults = hydrated,
                        vodSearchLoad = if (hydrated.isEmpty()) LoadStatus.Empty else LoadStatus.Loaded,
                    )
                }
                enqueuePosterRatingsForItems(hydrated)
            } else {
                _uiState.update {
                    it.copy(
                        vodSearchResults = emptyList(),
                        vodSearchLoad = outcome.status,
                    )
                }
            }
        }
    }

    private suspend fun executeVodSearch(
        acc: XtreamAccount,
        section: XtreamSection,
        query: String,
    ): List<XtreamHubItem> {
        val rawItems: List<XtreamHubItem> = when {
            acc.isXtream() -> {
                val kind = section.matchKind
                if (matchIndex.builtAt(acc.id, kind) == null) {
                    kotlinx.coroutines.withTimeoutOrNull(VOD_SEARCH_INDEX_WAIT_MS) {
                        resolver.ensureIndexed(acc, kind)
                    }
                }
                val client = clientFactory.clientFor(acc) as com.nuvio.tv.core.iptv.XtreamClient
                if (matchIndex.builtAt(acc.id, kind) != null) {
                    val scanLimit = com.nuvio.tv.core.iptv.match.IptvSourceCategoryPolicy.scanLimit(
                        acc, section.typeKey, VOD_SEARCH_LIMIT,
                    )
                    val direct = matchIndex.searchByName(acc.id, kind, query, scanLimit)
                    val longestToken = query.split(Regex("\\s+")).maxByOrNull { it.length }
                    val candidates = if (direct.size < VOD_SEARCH_LIMIT && !longestToken.isNullOrBlank() && longestToken != query) {
                        (direct + matchIndex.searchByName(acc.id, kind, longestToken, scanLimit)).distinctBy { it.sid }
                    } else {
                        direct
                    }
                    val allowed = candidates.filter { row ->
                        acc.allowsCategory(section.typeKey, row.categoryId) &&
                            com.nuvio.tv.core.iptv.IptvChannelSearchPolicy.matches(query, row.name)
                    }
                    val ranked = com.nuvio.tv.core.iptv.IptvChannelSearchPolicy
                        .search(allowed, query) { it.name }
                        .take(VOD_SEARCH_LIMIT)
                    ranked.filter { it.poster == null }.map { it.sid }
                        .takeIf { it.isNotEmpty() }
                        ?.let { posterEnricher.enqueue(acc, kind, it, prioritize = true) }
                    ranked.map { r ->
                        if (section == XtreamSection.MOVIES) {
                            val id = XtreamItemRegistry.vodId(acc.id, r.sid)
                            registry.register(
                                XtreamResolvedItem(
                                    id = id, type = ContentType.MOVIE, name = r.name, poster = r.poster,
                                    streamUrl = client.buildStreamUrl(acc, "movie", r.sid, r.ext ?: "mp4"),
                                    accountId = acc.id, streamId = r.sid,
                                )
                            )
                            XtreamHubItem(
                                id, r.name, r.poster, isLive = false, contentId = id, streamUrl = null,
                                imdbRating = r.rating, year = r.year, addedAt = r.addedAt, tmdbId = r.tmdb,
                            )
                        } else {
                            val id = XtreamItemRegistry.seriesId(acc.id, r.sid)
                            registry.register(
                                XtreamResolvedItem(
                                    id = id, type = ContentType.SERIES, name = r.name, poster = r.poster,
                                    streamUrl = "", kind = com.nuvio.tv.core.iptv.XtreamKind.SERIES,
                                    accountId = acc.id, streamId = r.sid,
                                )
                            )
                            XtreamHubItem(
                                id, r.name, r.poster, isLive = false, contentId = id, streamUrl = null,
                                detailType = "series", imdbRating = r.rating, year = r.year, addedAt = r.addedAt, tmdbId = r.tmdb,
                            )
                        }
                    }
                } else if (section == XtreamSection.MOVIES) {
                    fun parseRating(raw: String?): Float? =
                        raw?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f && it <= 10f }
                    val all = client.vodMovies(acc, null).getOrThrow()
                        .filter { acc.allowsCategory(XtreamAccount.TYPE_MOVIES, it.categoryId) }
                    com.nuvio.tv.core.iptv.IptvChannelSearchPolicy
                        .search(all.filter { com.nuvio.tv.core.iptv.IptvChannelSearchPolicy.matches(query, it.name) }, query) { it.name }
                        .take(VOD_SEARCH_LIMIT)
                        .map { m ->
                            val id = XtreamItemRegistry.vodId(acc.id, m.streamId)
                            val rating = parseRating(m.rating)
                            registry.register(
                                XtreamResolvedItem(
                                    id = id, type = ContentType.MOVIE, name = m.name, poster = m.poster,
                                    imdbRating = rating, streamUrl = m.streamUrl,
                                    accountId = acc.id, streamId = m.streamId,
                                )
                            )
                            XtreamHubItem(
                                id, m.name, m.poster, isLive = false, contentId = id, streamUrl = null,
                                imdbRating = rating, year = m.year, addedAt = m.addedAt, tmdbId = m.tmdb,
                            )
                        }
                } else {
                    fun parseRating(raw: String?): Float? =
                        raw?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f && it <= 10f }
                    val all = client.series(acc, null).getOrThrow()
                        .filter { acc.allowsCategory(XtreamAccount.TYPE_SERIES, it.categoryId) }
                    com.nuvio.tv.core.iptv.IptvChannelSearchPolicy
                        .search(all.filter { com.nuvio.tv.core.iptv.IptvChannelSearchPolicy.matches(query, it.name) }, query) { it.name }
                        .take(VOD_SEARCH_LIMIT)
                        .map { s ->
                            val id = XtreamItemRegistry.seriesId(acc.id, s.seriesId)
                            val rating = parseRating(s.rating)
                            registry.register(
                                XtreamResolvedItem(
                                    id = id, type = ContentType.SERIES, name = s.name, poster = s.poster,
                                    description = s.plot, imdbRating = rating,
                                    streamUrl = "", kind = com.nuvio.tv.core.iptv.XtreamKind.SERIES,
                                    accountId = acc.id, streamId = s.seriesId,
                                )
                            )
                            XtreamHubItem(
                                id, s.name, s.poster, isLive = false, contentId = id, streamUrl = null,
                                detailType = "series", imdbRating = rating, year = s.year, addedAt = s.addedAt, tmdbId = s.tmdb,
                            )
                        }
                }
            }
            acc.isM3UBacked() -> {
                kotlinx.coroutines.withTimeoutOrNull(VOD_SEARCH_INDEX_WAIT_MS) {
                    clientFactory.m3u().ensureIngested(acc)
                }
                val scanLimit = com.nuvio.tv.core.iptv.match.IptvSourceCategoryPolicy.scanLimit(
                    acc, section.typeKey, VOD_SEARCH_LIMIT,
                )
                val probe = query.split(Regex("\\s+")).maxByOrNull { it.length } ?: query
                if (section == XtreamSection.MOVIES) {
                    val rows = contentDb.searchVod(acc.id, probe, scanLimit)
                        .filter { acc.allowsCategory(XtreamAccount.TYPE_MOVIES, it.categoryId) && com.nuvio.tv.core.iptv.IptvChannelSearchPolicy.matches(query, it.name) }
                    com.nuvio.tv.core.iptv.IptvChannelSearchPolicy.search(rows, query) { it.name }
                        .take(VOD_SEARCH_LIMIT)
                        .map { r ->
                            val id = XtreamItemRegistry.vodId(acc.id, r.sid)
                            registry.register(
                                XtreamResolvedItem(
                                    id = id, type = ContentType.MOVIE, name = r.name, poster = r.logo,
                                    streamUrl = r.url, accountId = acc.id, streamId = r.sid,
                                )
                            )
                            XtreamHubItem(
                                id, r.name, r.logo, isLive = false, contentId = id, streamUrl = null,
                                year = com.nuvio.tv.core.iptv.match.TitleNormalizer.yearOf(r.name),
                            )
                        }
                } else {
                    val rows = contentDb.searchSeries(acc.id, probe, scanLimit)
                        .filter { acc.allowsCategory(XtreamAccount.TYPE_SERIES, it.categoryId) && com.nuvio.tv.core.iptv.IptvChannelSearchPolicy.matches(query, it.name) }
                    com.nuvio.tv.core.iptv.IptvChannelSearchPolicy.search(rows, query) { it.name }
                        .take(VOD_SEARCH_LIMIT)
                        .map { r ->
                            val id = XtreamItemRegistry.seriesId(acc.id, r.sid)
                            registry.register(
                                XtreamResolvedItem(
                                    id = id, type = ContentType.SERIES, name = r.name, poster = r.logo,
                                    streamUrl = "", kind = com.nuvio.tv.core.iptv.XtreamKind.SERIES,
                                    accountId = acc.id, streamId = r.sid,
                                )
                            )
                            XtreamHubItem(
                                id, r.name, r.logo, isLive = false, contentId = id, streamUrl = null,
                                detailType = "series",
                                year = com.nuvio.tv.core.iptv.match.TitleNormalizer.yearOf(r.name),
                            )
                        }
                }
            }
            acc.sourceType == XtreamAccount.SOURCE_STALKER -> {
                fun parseRating(raw: String?): Float? =
                    raw?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f && it <= 10f }
                if (section == XtreamSection.MOVIES) {
                    clientFactory.stalker().searchMovies(acc, query)
                        .filter { acc.allowsCategory(XtreamAccount.TYPE_MOVIES, it.categoryId) }
                        .take(VOD_SEARCH_LIMIT)
                        .map { m ->
                            val id = XtreamItemRegistry.vodId(acc.id, m.streamId)
                            val rating = parseRating(m.rating)
                            registry.register(
                                XtreamResolvedItem(
                                    id = id, type = ContentType.MOVIE, name = m.name, poster = m.poster,
                                    imdbRating = rating, streamUrl = m.streamUrl,
                                    accountId = acc.id, streamId = m.streamId,
                                )
                            )
                            XtreamHubItem(
                                id, m.name, m.poster, isLive = false, contentId = id, streamUrl = null,
                                imdbRating = rating, year = m.year, addedAt = m.addedAt,
                            )
                        }
                } else {
                    clientFactory.stalker().searchSeries(acc, query)
                        .filter { acc.allowsCategory(XtreamAccount.TYPE_SERIES, it.categoryId) }
                        .take(VOD_SEARCH_LIMIT)
                        .map { s ->
                            val id = XtreamItemRegistry.seriesId(acc.id, s.seriesId)
                            val rating = parseRating(s.rating)
                            registry.register(
                                XtreamResolvedItem(
                                    id = id, type = ContentType.SERIES, name = s.name, poster = s.poster,
                                    description = s.plot, imdbRating = rating,
                                    streamUrl = "", kind = com.nuvio.tv.core.iptv.XtreamKind.SERIES,
                                    accountId = acc.id, streamId = s.seriesId,
                                )
                            )
                            XtreamHubItem(
                                id, s.name, s.poster, isLive = false, contentId = id, streamUrl = null,
                                detailType = "series", imdbRating = rating, year = s.year, addedAt = s.addedAt,
                            )
                        }
                }
            }
            else -> emptyList()
        }
        return com.nuvio.tv.core.iptv.IptvSearchRowFilter.withoutDividers(rawItems) { it.name }
            .distinctBy { it.cardId }
    }

    /**
     * Updates the VOD hero preview for the focused movie/series card.
     * - Returns immediately from the LRU cache if already enriched.
     * - Otherwise publishes an instant baseline (title + provider rating) and enriches
     *   asynchronously after a focus debounce so rapid D-pad scrolling stays 60fps and
     *   visible category posters download without panel/TMDB/decode contention.
     */
    fun onFocusedVodItem(item: XtreamHubItem?, inGrid: Boolean = true) {
        if (item == null || item.isLive) {
            clearFocusedHero()
            return
        }
        val cardId = item.cardId
        val contentId = item.contentId ?: cardId
        val isSeries = item.detailType.equals("series", ignoreCase = true)
        val cached = synchronized(heroPreviewCache) { heroPreviewCache[cardId] }
        if (cached != null) {
            val needsMdbList = shouldFetchMdbList() && cached.mdbListRatings == null
            if (!needsMdbList) {
                focusedHeroJob?.cancel()
                focusedHeroCardId = cardId
                if (_focusedHeroPreview.value != cached) {
                    _focusedHeroPreview.value = cached
                }
                return
            }
        }
        if (focusedHeroCardId == cardId && focusedHeroJob?.isActive == true) return
        focusedHeroCardId = cardId
        focusedHeroJob?.cancel()

        val baseline = cached ?: VodHeroPreview(
            cardId = cardId,
            title = item.name,
            isSeries = isSeries,
            imdbRating = item.imdbRating,
            enriched = false,
        )
        _focusedHeroPreview.value = baseline

        val debounceMs = if (inGrid) HERO_ENRICH_DEBOUNCE_MS else HERO_ENRICH_CATEGORY_BROWSE_DEBOUNCE_MS
        focusedHeroJob = viewModelScope.launch(Dispatchers.IO) {
            delay(debounceMs)
            if (focusedHeroCardId != cardId) return@launch

            val result = runCatching {
                metaRepository.getMetaFromAllAddons(
                    type = item.detailType,
                    id = contentId,
                ).first { it is NetworkResult.Success || it is NetworkResult.Error }
            }.getOrNull()

            if (focusedHeroCardId != cardId) return@launch

            val meta = (result as? NetworkResult.Success)?.data ?: return@launch
            var preview = VodHeroPreview(
                cardId = cardId,
                title = meta.name.takeIf { it.isNotBlank() } ?: item.name,
                logo = meta.logo?.takeIf { it.isNotBlank() },
                backdrop = meta.background?.takeIf { it.isNotBlank() },
                description = meta.description?.takeIf { it.isNotBlank() },
                isSeries = isSeries,
                genres = meta.genres.filter { it.isNotBlank() }.take(3),
                runtimeText = formatHeroRuntime(meta.runtime),
                yearText = meta.releaseInfo?.trim()?.takeIf { it.isNotBlank() },
                ageRatingText = meta.ageRating?.trim()?.takeIf { it.isNotBlank() },
                statusText = meta.status?.trim()?.takeIf { it.isNotBlank() },
                languageText = meta.language?.trim()?.takeIf { it.isNotBlank() }?.uppercase(),
                imdbRating = meta.imdbRating?.takeIf { it > 0f } ?: item.imdbRating,
                mdbListRatings = cached?.mdbListRatings,
                enriched = true,
            )
            synchronized(heroPreviewCache) { heroPreviewCache[cardId] = preview }
            if (focusedHeroCardId == cardId) {
                _focusedHeroPreview.value = preview
            }

            val mdbSettings = currentMdbListSettings
            if (mdbListRepository.isAvailable(mdbSettings) && mdbSettings.showOnHero) {
                val ratingsResult = runCatching {
                    mdbListRepository.getRatingsForMeta(meta, contentId, item.detailType)
                }.getOrNull()
                if (ratingsResult != null && focusedHeroCardId == cardId) {
                    preview = preview.copy(
                        mdbListRatings = ratingsResult.ratings,
                        imdbRating = ratingsResult.ratings.imdb?.toFloat() ?: preview.imdbRating,
                    )
                    synchronized(heroPreviewCache) { heroPreviewCache[cardId] = preview }
                    _focusedHeroPreview.value = preview
                }
            }
        }
    }

    private fun shouldFetchMdbList(): Boolean {
        val settings = currentMdbListSettings
        return mdbListRepository.isAvailable(settings) && settings.showOnHero
    }

    private fun clearFocusedHero() {
        focusedHeroJob?.cancel()
        focusedHeroJob = null
        focusedHeroCardId = null
        if (_focusedHeroPreview.value != null) {
            _focusedHeroPreview.value = null
        }
    }

    /** Fix 1: persist the on-screen provider + tab (per profile) so the next entry restores them. */
    private fun rememberSelection() {
        val st = _uiState.value
        viewModelScope.launch {
            if (fixedSection != null) {
                selectionStore.saveAccount(st.selectedAccountId)
            } else {
                selectionStore.save(st.selectedAccountId, st.section.name)
            }
        }
    }

    /** Keeps the section on a content type the account has enabled (first enabled one otherwise). */
    private fun coerceSection(current: XtreamSection, acc: XtreamAccount?): XtreamSection {
        if (acc == null || acc.typeEnabled(current.typeKey)) return current
        return XtreamSection.entries.firstOrNull { acc.typeEnabled(it.typeKey) } ?: current
    }

    /** Retry after a failed category-list load (the ErrorState's Retry button). */
    fun retry() {
        // User-driven retry: clear the panel breaker FIRST (WP6) so it can never fast-fail the
        // very attempt the user just asked for.
        _uiState.value.selectedAccount?.let { IptvPanelGuard.resetForAccount(it) }
        _uiState.update { it.copy(error = null) }
        loadCategories()
    }

    private fun isCurrent(accountId: String, section: XtreamSection, sortOrder: VodSortOrder? = null): Boolean {
        val st = _uiState.value
        return st.selectedAccountId == accountId &&
            st.section == section &&
            (sortOrder == null || effectiveSortOrder(section, st.vodSortOrder) == effectiveSortOrder(section, sortOrder))
    }

    /**
     * [accountId]'s catalog is now local (an import landed, or its catalog index finished building): a page
     * that ended Failed — or empty — re-shows, and the rows that failed are asked once more. Driven by
     * [IptvImportProgress.completed] only, so a dead provider never becomes a request loop.
     */
    private fun onCatalogLanded(accountId: String) {
        if (_uiState.value.selectedAccountId == accountId) pendingHeals.addAll(_uiState.value.rowLoads.filterValues { it is LoadStatus.Failed }.keys)
        catalogEpochs[accountId] = catalogEpoch(accountId) + 1L
        cacheCheckedAt[accountId] = System.currentTimeMillis()
        inFlightCategories.removeAll { it.startsWith("$accountId|") }
        categoriesCache.keys.removeAll { it.startsWith("$accountId|") }
        itemsCache.keys.removeAll { it.startsWith("$accountId|") }
        hasMoreCache.keys.removeAll { it.startsWith("$accountId|") }
        totalCountCache.keys.removeAll { it.startsWith("$accountId|") }
        deferredPosters.keys.removeAll { it.first == accountId }
        if (_uiState.value.selectedAccountId == accountId) {
            _uiState.update { it.copy(catalogueGeneration = it.catalogueGeneration + 1L, itemsByCategory = emptyMap(), rowLoads = emptyMap(), hasMoreByCategory = emptyMap(), totalCountByCategory = emptyMap()) }
            loadCategories()
        }
    }

    private fun healRows() {
        val ids = pendingHeals.toList()
        pendingHeals.clear()
        ids.forEach { requestCategory(it, prefetch = false, explicit = true) }
    }

    private fun scheduleVodPrewarm(acc: XtreamAccount) {
        if (fixedSection != null || !acc.isXtream()) return
        val epoch = catalogEpoch(acc.id)
        prewarmJob = viewModelScope.launch {
            delay(3_000)
            for (section in listOf(XtreamSection.MOVIES, XtreamSection.SERIES)) {
                if (!acc.typeEnabled(section.typeKey)) continue
                try {
                    prewarmFirstPage(acc, section, epoch)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    // A missing or rebuilding index must never trigger the provider fallback here.
                    if (com.nuvio.tv.BuildConfig.IS_DEBUG_BUILD) {
                        android.util.Log.w("VodPerf", "Skipped prewarm $section: ${failure.javaClass.simpleName}")
                    }
                }
            }
            val iptvHome = com.nuvio.tv.core.contracts.HomeSectionContributorRegistry.all
                .filterIsInstance<com.nuvio.tv.core.iptv.home.IptvHomeSectionContributor>()
                .firstOrNull()
            if (iptvHome != null) {
                try {
                    iptvHome.prewarmLocalSections()
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Best-effort Home prewarm; Home loads normally if skipped.
                }
            }
        }
    }

    private suspend fun prewarmFirstPage(acc: XtreamAccount, section: XtreamSection, epoch: Long) {
        val catKey = "${acc.id}|$section"
        if (categoriesCache.containsKey(catKey) || matchIndex.builtAt(acc.id, section.matchKind) == null) return
        val categories = matchIndex.categoriesFor(acc.id, section.matchKind)
            .map { (id, name) -> XtreamCategory(id, name) }
        val id = categories.firstOrNull { acc.allowsCategory(section.typeKey, it.id, it.name) }?.id ?: return
        val order = effectiveSortOrder(section)
        val key = itemsCacheKey(acc.id, section, order, id)
        if (key in inFlightCategories || key in itemsCache) return
        val page = indexedWindow(acc, section, order, id, offset = 0, prefetch = true)
        if (page.items.isEmpty() || catalogEpoch(acc.id) != epoch || !isCurrent(acc.id, XtreamSection.LIVE) ||
            order != effectiveSortOrder(section) || key in itemsCache || catKey in categoriesCache
        ) return

        categoriesCache[catKey] = categories
        itemsCache[key] = page.items
        hasMoreCache[key] = page.hasMore
        page.totalCount?.let { totalCountCache[totalCountCacheKey(acc.id, section, id)] = it }
        deferredPosters[acc.id to section] = key to page.missingPosters
    }

    private fun loadCategories() {
        prewarmJob?.cancel()
        val acc = _uiState.value.selectedAccount ?: return
        val section = _uiState.value.section
        if (com.nuvio.tv.core.iptv.IptvCatalogFreshness.stale(cacheCheckedAt[acc.id], acc.autoRefreshHours, System.currentTimeMillis())) {
            catalogEpochs[acc.id] = catalogEpoch(acc.id) + 1L
            inFlightCategories.removeAll { it.startsWith("${acc.id}|") }
            categoriesCache.keys.removeAll { it.startsWith("${acc.id}|") }
            itemsCache.keys.removeAll { it.startsWith("${acc.id}|") }
            hasMoreCache.keys.removeAll { it.startsWith("${acc.id}|") }
            totalCountCache.keys.removeAll { it.startsWith("${acc.id}|") }
            deferredPosters.keys.removeAll { it.first == acc.id }
            cacheCheckedAt[acc.id] = System.currentTimeMillis()
        }
        // A file playlist synced from another device has no local copy (file contents don't
        // sync) — say so instead of a misleading empty "Nothing here".
        if (acc.isM3UFile() && !fileStore.exists(acc.id)) {
            _uiState.update {
                it.copy(
                    categories = emptyList(), itemsByCategory = emptyMap(), hasMoreByCategory = emptyMap(), totalCountByCategory = emptyMap(),
                    categoriesLoad = LoadStatus.Failed(timedOut = false),
                    error = context.getString(R.string.iptv_hub_error_file_missing)
                )
            }
            return
        }
        // Disabled content type: hidden section, and its data is never fetched.
        if (!acc.typeEnabled(section.typeKey)) {
            _uiState.update { it.copy(categories = emptyList(), itemsByCategory = emptyMap(), hasMoreByCategory = emptyMap(), totalCountByCategory = emptyMap(), categoriesLoad = LoadStatus.Idle, error = null) }
            return
        }
        // Live TV is the guide (XtreamLiveGuideViewModel), which loads its own category column. Fetching the
        // same list here too was a duplicate panel call per visit whose result nothing on screen read.
        if (section == XtreamSection.LIVE) {
            _uiState.update { it.copy(categoriesLoad = LoadStatus.Idle, error = null) }
            scheduleVodPrewarm(acc)
            return
        }
        val catKey = "${acc.id}|$section"
        val sortOrder = effectiveSortOrder(section)
        // Cache hit: restore categories + their already-loaded items instantly (no spinner, no re-fetch).
        // The cache keeps the UNFILTERED list; category selections filter at display time.
        categoriesCache[catKey]?.let { cached ->
            val visible = cached.filter { acc.allowsCategory(section.typeKey, it.id, it.name) }
            val items = visible.mapNotNull { c ->
                val cacheKey = itemsCacheKey(acc.id, section, sortOrder, c.id)
                itemsCache[cacheKey]?.let { list ->
                    val hydrated = hydrateAndSort(list, sortOrder)
                    if (hydrated != list) itemsCache[cacheKey] = hydrated
                    c.id to hydrated
                }
            }.toMap()
            val hasMore = items.keys.associateWith { catId -> hasMoreCache[itemsCacheKey(acc.id, section, sortOrder, catId)] == true }
            val totalCounts = cachedTotalCounts(acc.id, section, visible.map { it.id })
            _uiState.update {
                it.copy(
                    categories = visible, itemsByCategory = items, hasMoreByCategory = hasMore, totalCountByCategory = totalCounts,
                    rowLoads = items.mapValues { (_, list) -> if (list.isEmpty()) LoadStatus.Empty else LoadStatus.Loaded },
                    categoriesLoad = if (visible.isEmpty()) LoadStatus.Empty else LoadStatus.Loaded, error = null,
                )
            }
            if (items.isNotEmpty()) {
                enqueuePosterRatingsForItems(items.values.flatten())
            }
            return
        }
        _uiState.update { it.copy(categoriesLoad = BoundedLoad.begin(LoadSurface.HUB_CATEGORIES), error = null) }
        val epoch = catalogEpoch(acc.id)
        viewModelScope.launch {
            // Xtream reads its section rows from the local catalog once it's built (P7, item 4) —
            // no per-session category fetch. Index absent (first run): fall through to the live
            // API below (the warm-up is building it for next time).
            if (acc.isXtream()) {
                viewModelScope.launch { resolver.ensureIndexed(acc, section.matchKind) }
                val stored = runCatching {
                    matchIndex.categoriesFor(acc.id, section.matchKind).map { (id, name) -> XtreamCategory(id, name) }
                }.getOrDefault(emptyList())
                if (catalogEpoch(acc.id) != epoch) return@launch
                if (stored.isNotEmpty()) {
                    categoriesCache[catKey] = stored
                    val visible = stored.filter { acc.allowsCategory(section.typeKey, it.id, it.name) }
                    if (isCurrent(acc.id, section)) {
                        _uiState.update { it.copy(categories = visible, categoriesLoad = LoadStatus.Loaded) }
                        healRows()
                    }
                    return@launch
                }
            }
            val client = clientFactory.clientFor(acc)
            // Bounded (BoundedLoad): a provider that never answers — or trickles bytes so no socket timeout
            // ever fires — ends as the error card with Retry. For M3U/Stalker this call IS the playlist
            // import: its progress keeps the deadline open, and if the deadline still passes the import
            // keeps running and IptvImportProgress.completed brings the page back when it lands.
            val outcome = BoundedLoad.run(
                surface = LoadSurface.HUB_CATEGORIES,
                progress = IptvImportProgress.of(acc.id),
                onProgress = { loading -> if (isCurrent(acc.id, section)) _uiState.update { it.copy(categoriesLoad = loading) } },
                isEmpty = { it.isEmpty() },
                cancelOnTimeout = acc.isXtream(),
                report = mapOf("source_type" to acc.sourceType, "section" to section.name.lowercase()),
            ) {
                when (section) {
                    XtreamSection.LIVE -> client.liveCategories(acc)
                    XtreamSection.MOVIES -> client.vodCategories(acc)
                    XtreamSection.SERIES -> client.seriesCategories(acc)
                }.getOrThrow()
            }
            // A slow answer for a section the viewer already left must not paint over the new one.
            if (catalogEpoch(acc.id) != epoch || !isCurrent(acc.id, section)) return@launch
            val cats = outcome.valueOrNull()
            if (cats != null) {
                categoriesCache[catKey] = cats
                val visible = cats.filter { acc.allowsCategory(section.typeKey, it.id, it.name) }
                _uiState.update { it.copy(categories = visible, categoriesLoad = if (visible.isEmpty()) LoadStatus.Empty else LoadStatus.Loaded) }
                healRows()
                return@launch
            }
            // The raw message used to land on screen verbatim: a provider's Cloudflare block
            // read as "HTTP 403", which explains nothing and looks like a portal outage.
            // Classify it, then append the breadcrumb so a photo of the TV is debuggable.
            // The server that actually failed last (Step 0.3b) — with backups that is not always the main one.
            val failedHost = failover.lastFailedServerUrl(acc)
            val failure = IptvLoadFailurePolicy.classify(
                (outcome as? LoadOutcome.Failed)?.error,
                if (failedHost != null) IptvPanelGuard.panelOriginUrlOf(acc, failedHost) else IptvPanelGuard.panelOriginUrlOf(acc),
            )
            val text = when (failure.kind) {
                IptvLoadFailurePolicy.Kind.BLOCKED_BY_PROVIDER ->
                    context.getString(R.string.iptv_hub_error_blocked, failure.status ?: 0)
                IptvLoadFailurePolicy.Kind.REFUSED ->
                    failure.portalText ?: context.getString(R.string.iptv_hub_error_unreachable)
                IptvLoadFailurePolicy.Kind.UNREACHABLE ->
                    context.getString(R.string.iptv_hub_error_unreachable)
            }
            _uiState.update { it.copy(categoriesLoad = outcome.status, error = "$text\n\n${failure.detail}") }
        }
    }

    /** Fetch one category's items — called when its row composes. Never dropped. */
    fun loadCategory(categoryId: String) {
        requestCategory(categoryId, prefetch = false)
    }

    /** A failed row's Retry tile: the one way (besides a landed catalog) a failed row is asked again. */
    fun retryCategory(categoryId: String) {
        _uiState.value.selectedAccount?.let { IptvPanelGuard.resetForAccount(it) }
        requestCategory(categoryId, prefetch = false, explicit = true)
    }

    /**
     * Warm a category the user hasn't scrolled to yet, so its row lands with real posters and names
     * instead of shimmer. Best-effort by design: dropped whenever enough fetches are already
     * outstanding, so flinging through hundreds of categories can never queue unbounded work.
     */
    fun prefetchCategory(categoryId: String) {
        requestCategory(categoryId, prefetch = true)
    }

    private fun requestCategory(categoryId: String, prefetch: Boolean, explicit: Boolean = false) {
        val acc = _uiState.value.selectedAccount ?: return
        val section = _uiState.value.section
        val sortOrder = effectiveSortOrder(section)
        val key = itemsCacheKey(acc.id, section, sortOrder, categoryId)
        // Cache hit: restore items instantly without a network round-trip.
        itemsCache[key]?.let { cached ->
            val hydrated = hydrateAndSort(cached, sortOrder)
            if (hydrated != cached) itemsCache[key] = hydrated
            val existingUi = _uiState.value.itemsByCategory[categoryId]
            if (existingUi == null || existingUi != hydrated) {
                val cachedTotal = totalCountCache[totalCountCacheKey(acc.id, section, categoryId)]
                _uiState.update {
                    it.copy(
                        itemsByCategory = it.itemsByCategory + (categoryId to hydrated),
                        hasMoreByCategory = it.hasMoreByCategory + (categoryId to (hasMoreCache[key] == true)),
                        totalCountByCategory = cachedTotal?.let { count -> it.totalCountByCategory + (categoryId to count) } ?: it.totalCountByCategory,
                        rowLoads = it.rowLoads + (categoryId to if (hydrated.isEmpty()) LoadStatus.Empty else LoadStatus.Loaded),
                    )
                }
            }
            enqueuePosterRatingsForItems(hydrated)
            return
        }
        // A failed row is re-asked only by its Retry or a landed catalog — composing it again (a scroll, a
        // prefetch lookahead) must not turn a dead provider into a request loop.
        if (!explicit && _uiState.value.rowLoads[categoryId] is LoadStatus.Failed) return
        // Claim the fetch: a visible row always gets one, a prefetch only while the pipe has room.
        if (key in inFlightCategories) return
        if (prefetch && inFlightCategories.size >= MAX_OUTSTANDING_CATEGORY_LOADS) return
        inFlightCategories.add(key)
        val epoch = catalogEpoch(acc.id)
        viewModelScope.launch {
            var settled = false
            try {
                categoryLoadGate.withPermit {
                    fetchCategoryItems(acc, section, sortOrder, categoryId, key, prefetch, epoch)
                    settled = true
                }
            } finally {
                if (catalogEpoch(acc.id) == epoch) inFlightCategories.remove(key)
                // Cancelled before it settled: never strand the row as "loading".
                if (!settled && catalogEpoch(acc.id) == epoch && isCurrent(acc.id, section, sortOrder) && _uiState.value.rowLoads[categoryId] is LoadStatus.Loading) {
                    _uiState.update { it.copy(rowLoads = it.rowLoads - categoryId) }
                }
            }
        }
    }

    private val XtreamSection.matchKind: com.nuvio.tv.core.iptv.match.MatchKind
        get() = when (this) {
            XtreamSection.LIVE -> com.nuvio.tv.core.iptv.match.MatchKind.LIVE
            XtreamSection.MOVIES -> com.nuvio.tv.core.iptv.match.MatchKind.MOVIE
            XtreamSection.SERIES -> com.nuvio.tv.core.iptv.match.MatchKind.SERIES
        }

    /**
     * Appends the next window to an already-loaded category (item 5) — called by the row when
     * focus nears its end. Single-flight per key, best-effort.
     */
    fun loadMoreCategory(categoryId: String) {
        val acc = _uiState.value.selectedAccount ?: return
        val section = _uiState.value.section
        val sortOrder = effectiveSortOrder(section)
        if (_uiState.value.hasMoreByCategory[categoryId] != true) return
        val key = itemsCacheKey(acc.id, section, sortOrder, categoryId)
        if (!inFlightCategories.add(key)) return
        val epoch = catalogEpoch(acc.id)
        viewModelScope.launch {
            try {
                val existing = itemsCache[key].orEmpty()
                val offset = existing.size
                // Bounded like the row's first window; a stalled page just ends paging for now.
                val window = BoundedLoad.run(LoadSurface.HUB_ROW) {
                    fetchWindow(acc, section, sortOrder, categoryId, offset)
                }.valueOrNull() ?: return@launch
                // Dedup + no-progress guard. The row triggers loadMore as focus nears its end, so a
                // window that returns rows ALREADY loaded (a stale index, or a tied ORDER BY
                // overlapping its pages) would append dupes, grow the row, re-trigger, and spin
                // forever — the "category rotating on a loop" bug. Only NEW ids extend the row, and
                // a window that adds nothing new ends paging.
                if (catalogEpoch(acc.id) != epoch) return@launch
                val seen = existing.mapTo(HashSet(existing.size)) { it.cardId }
                val fresh = applyCachedPosterRatings(window.items.filter { it.cardId !in seen })
                val merged = sortVodItemsIfNeeded(existing + fresh, sortOrder)
                itemsCache[key] = merged
                val stillMore = window.hasMore && fresh.isNotEmpty()
                hasMoreCache[key] = stillMore
                val countKey = totalCountCacheKey(acc.id, section, categoryId)
                val resolvedTotal = window.totalCount
                    ?: totalCountCache[countKey]
                    ?: if (!stillMore && !window.hasMore) merged.size else null
                if (resolvedTotal != null) totalCountCache[countKey] = resolvedTotal
                if (isCurrent(acc.id, section, sortOrder)) {
                    _uiState.update {
                        it.copy(
                            itemsByCategory = it.itemsByCategory + (categoryId to merged),
                            hasMoreByCategory = it.hasMoreByCategory + (categoryId to stillMore),
                            totalCountByCategory = resolvedTotal?.let { count -> it.totalCountByCategory + (categoryId to count) } ?: it.totalCountByCategory,
                        )
                    }
                    enqueuePosterRatingsForItems(fresh)
                }
            } finally {
                if (catalogEpoch(acc.id) == epoch) inFlightCategories.remove(key)
            }
        }
    }

    /**
     * One window of a category's items, per source (items 4+5):
     *  - Xtream w/ built catalog: local index window; stream URLs rebuilt from creds.
     *  - Xtream first-run (no index yet): the old full network fetch, once, kept to one window.
     *  - M3U + the Stalker live lineup: paged reads over IptvContentDb.
     *  - Stalker VOD/series: the portal's bounded page (70) — the protocol's own window.
     */
    private data class CategoryWindow(
        val items: List<XtreamHubItem>,
        val hasMore: Boolean,
        val totalCount: Int? = null,
        val missingPosters: List<Int> = emptyList(),
    )

    // SQLite only. Defer any network-backed poster enrichment until the tab is opened.
    private suspend fun indexedWindow(
        acc: XtreamAccount,
        section: XtreamSection,
        sortOrder: VodSortOrder,
        categoryId: String,
        offset: Int,
        prefetch: Boolean,
    ): CategoryWindow {
        val client = clientFactory.clientFor(acc) as com.nuvio.tv.core.iptv.XtreamClient
        val measure = com.nuvio.tv.BuildConfig.IS_DEBUG_BUILD && section != XtreamSection.LIVE
        val started = if (measure) System.nanoTime() else 0L
        val initialPageSize = if (
            section != XtreamSection.LIVE &&
            offset == 0 &&
            sortOrder == VodSortOrder.RATING &&
            currentPosterRatingSource.requiresMdbListLookup
        ) {
            RATING_SORT_INITIAL_VOD_PAGE_SIZE
        } else {
            INITIAL_VOD_PAGE_SIZE
        }
        val window = IndexedHubWindow(section, offset, initialPageSize = initialPageSize)
        val rows = matchIndex.itemsFor(acc.id, section.matchKind, categoryId, offset, window.queryLimit, sortOrder)
        val fetched = if (measure) System.nanoTime() else 0L
        val (page, hasMore) = window.split(rows)
        fun mapPage() = page.map { r ->
            when (section) {
                XtreamSection.LIVE -> {
                    val id = XtreamItemRegistry.liveId(acc.id, r.sid)
                    val url = client.buildStreamUrl(acc, "live", r.sid)
                    registry.register(
                        XtreamResolvedItem(
                            id = id, type = ContentType.TV, name = r.name, poster = r.poster,
                            streamUrl = url, kind = com.nuvio.tv.core.iptv.XtreamKind.LIVE,
                            accountId = acc.id, streamId = r.sid
                        )
                    )
                    XtreamHubItem(id, r.name, r.poster, isLive = true, contentId = id, streamUrl = url)
                }
                XtreamSection.MOVIES -> {
                    val id = XtreamItemRegistry.vodId(acc.id, r.sid)
                    registry.register(
                        XtreamResolvedItem(
                            id = id, type = ContentType.MOVIE, name = r.name, poster = r.poster,
                            streamUrl = client.buildStreamUrl(acc, "movie", r.sid, r.ext ?: "mp4"),
                            accountId = acc.id, streamId = r.sid
                        )
                    )
                    XtreamHubItem(
                        id, r.name, r.poster, isLive = false, contentId = id, streamUrl = null,
                        imdbRating = r.rating, year = r.year, addedAt = r.addedAt, tmdbId = r.tmdb,
                    )
                }
                XtreamSection.SERIES -> {
                    val id = XtreamItemRegistry.seriesId(acc.id, r.sid)
                    registry.register(
                        XtreamResolvedItem(
                            id = id, type = ContentType.SERIES, name = r.name, poster = r.poster,
                            streamUrl = "", kind = com.nuvio.tv.core.iptv.XtreamKind.SERIES,
                            accountId = acc.id, streamId = r.sid
                        )
                    )
                    XtreamHubItem(
                        id, r.name, r.poster, isLive = false, contentId = id, streamUrl = null,
                        detailType = "series", imdbRating = r.rating, year = r.year, addedAt = r.addedAt, tmdbId = r.tmdb,
                    )
                }
            }
        }
        val items = if (section == XtreamSection.LIVE) {
            mapPage()
        } else {
            kotlinx.coroutines.withContext(Dispatchers.Default) { mapPage() }
        }
        val countKey = totalCountCacheKey(acc.id, section, categoryId)
        val totalCount = if (section == XtreamSection.LIVE || offset > 0) {
            totalCountCache[countKey]
        } else if (!hasMore) {
            items.size
        } else {
            totalCountCache[countKey] ?: matchIndex.countFor(acc.id, section.matchKind, categoryId)
        }
        val missing = page.filter { it.poster == null }.map { it.sid }
        if (measure) {
            val mapped = System.nanoTime()
            android.util.Log.d(
                "VodPerf",
                "page section=$section offset=$offset count=${items.size} total=$totalCount prefetch=$prefetch " +
                    "readMs=${(fetched - started) / 1_000_000} mapMs=${(mapped - fetched) / 1_000_000}",
            )
        }
        return CategoryWindow(items, hasMore, totalCount, missing)
    }

    private suspend fun fetchWindow(
        acc: XtreamAccount,
        section: XtreamSection,
        sortOrder: VodSortOrder,
        categoryId: String,
        offset: Int,
        prefetch: Boolean = false,
    ): CategoryWindow {
        if (acc.isXtream() && matchIndex.builtAt(acc.id, section.matchKind) != null) {
            val page = indexedWindow(acc, section, sortOrder, categoryId, offset, prefetch)
            if (page.missingPosters.isNotEmpty()) {
                posterEnricher.enqueue(acc, section.matchKind, page.missingPosters, prioritize = !prefetch)
            }
            return page
        }
        if (acc.sourceType == XtreamAccount.SOURCE_STALKER && section == XtreamSection.LIVE) {
            val rows = clientFactory.stalker().liveChannelsPage(acc, categoryId, offset, PAGE_SIZE + 1)
            val page = rows.take(PAGE_SIZE)
            val items = page.map { ch ->
                val id = XtreamItemRegistry.liveId(acc.id, ch.streamId)
                registry.register(
                    XtreamResolvedItem(
                        id = id, type = ContentType.TV, name = ch.name, poster = ch.logo,
                        streamUrl = ch.streamUrl, kind = com.nuvio.tv.core.iptv.XtreamKind.LIVE,
                        accountId = acc.id, streamId = ch.streamId
                    )
                )
                XtreamHubItem(id, ch.name, ch.logo, isLive = true, contentId = id, streamUrl = ch.streamUrl)
            }
            return CategoryWindow(items, rows.size > PAGE_SIZE)
        }
        if (acc.isM3UBacked()) {
            val countKey = totalCountCacheKey(acc.id, section, categoryId)
            return when (section) {
                XtreamSection.LIVE -> contentDb.pageChannels(acc.id, categoryId, offset, PAGE_SIZE + 1).let { rows ->
                    val page = rows.take(PAGE_SIZE)
                    val items = page.map { r ->
                        val id = XtreamItemRegistry.liveId(acc.id, r.sid)
                        registry.register(
                            XtreamResolvedItem(
                                id = id, type = ContentType.TV, name = r.name, poster = r.logo,
                                streamUrl = r.url, kind = com.nuvio.tv.core.iptv.XtreamKind.LIVE,
                                accountId = acc.id, streamId = r.sid
                            )
                        )
                        XtreamHubItem(id, r.name, r.logo, isLive = true, contentId = id, streamUrl = r.url)
                    }
                    CategoryWindow(items, rows.size > PAGE_SIZE)
                }
                XtreamSection.MOVIES -> contentDb.pageVod(acc.id, categoryId, offset, PAGE_SIZE + 1, sortOrder).let { rows ->
                    val page = rows.take(PAGE_SIZE)
                    val hasMore = rows.size > PAGE_SIZE
                    val items = page.map { r ->
                        val id = XtreamItemRegistry.vodId(acc.id, r.sid)
                        registry.register(
                            XtreamResolvedItem(
                                id = id, type = ContentType.MOVIE, name = r.name, poster = r.logo,
                                streamUrl = r.url, accountId = acc.id, streamId = r.sid
                            )
                        )
                        XtreamHubItem(
                            id, r.name, r.logo, isLive = false, contentId = id, streamUrl = null,
                            year = com.nuvio.tv.core.iptv.match.TitleNormalizer.yearOf(r.name),
                        )
                    }.let { sortVodItemsIfNeeded(it, sortOrder) }
                    val totalCount = if (offset > 0) {
                        totalCountCache[countKey]
                    } else if (!hasMore) {
                        items.size
                    } else {
                        totalCountCache[countKey] ?: contentDb.countVod(acc.id, categoryId)
                    }
                    CategoryWindow(items, hasMore, totalCount)
                }
                XtreamSection.SERIES -> contentDb.pageSeries(acc.id, categoryId, offset, PAGE_SIZE + 1, sortOrder).let { rows ->
                    val page = rows.take(PAGE_SIZE)
                    val hasMore = rows.size > PAGE_SIZE
                    val items = page.map { r ->
                        val id = XtreamItemRegistry.seriesId(acc.id, r.sid)
                        registry.register(
                            XtreamResolvedItem(
                                id = id, type = ContentType.SERIES, name = r.name, poster = r.logo,
                                streamUrl = "", kind = com.nuvio.tv.core.iptv.XtreamKind.SERIES,
                                accountId = acc.id, streamId = r.sid
                            )
                        )
                        XtreamHubItem(
                            id, r.name, r.logo, isLive = false, contentId = id, streamUrl = null,
                            detailType = "series",
                            year = com.nuvio.tv.core.iptv.match.TitleNormalizer.yearOf(r.name),
                        )
                    }.let { sortVodItemsIfNeeded(it, sortOrder) }
                    val totalCount = if (offset > 0) {
                        totalCountCache[countKey]
                    } else if (!hasMore) {
                        items.size
                    } else {
                        totalCountCache[countKey] ?: contentDb.countSeries(acc.id, categoryId)
                    }
                    CategoryWindow(items, hasMore, totalCount)
                }
            }
        }
        // Fallbacks (Xtream before its index exists; Stalker VOD/series): the old full fetch,
        // once — bounded to one window for Xtream, see fetchCategoryItemsLegacy.
        if (offset > 0) return CategoryWindow(emptyList(), false)
        return CategoryWindow(fetchCategoryItemsLegacy(acc, section, sortOrder, categoryId), false)
    }

    /**
     * Repaints one lazily-enriched poster on every loaded copy of its row. The index row is
     * already written; this touches the in-memory copies: registry (detail/play path), the
     * LRU cache (rows on the backstack), and the visible state.
     */
    private fun applyPosterUpdate(u: com.nuvio.tv.core.iptv.match.PosterEnricher.PosterUpdate) {
        val section = when (u.kind) {
            com.nuvio.tv.core.iptv.match.MatchKind.MOVIE -> XtreamSection.MOVIES
            com.nuvio.tv.core.iptv.match.MatchKind.SERIES -> XtreamSection.SERIES
            com.nuvio.tv.core.iptv.match.MatchKind.LIVE -> return
        }
        val cardId = when (section) {
            XtreamSection.MOVIES -> XtreamItemRegistry.vodId(u.accountId, u.sid)
            else -> XtreamItemRegistry.seriesId(u.accountId, u.sid)
        }
        registry.get(cardId)?.let { registry.register(it.copy(poster = u.poster)) }
        // entry.setValue only — a get() on this access-ordered LRU inside iteration would
        // structurally reorder it mid-loop.
        val prefix = "${u.accountId}|$section|"
        for (entry in itemsCache.entries) {
            if (!entry.key.startsWith(prefix)) continue
            val list = entry.value
            if (list.none { it.cardId == cardId && it.poster == null }) continue
            entry.setValue(list.map { if (it.cardId == cardId) it.copy(poster = u.poster) else it })
        }
        val st = _uiState.value
        val hasCategoryHit = st.itemsByCategory.values.any { l -> l.any { it.cardId == cardId && it.poster == null } }
        val hasSearchHit = st.vodSearchResults.any { it.cardId == cardId && it.poster == null }
        if (st.selectedAccountId == u.accountId && st.section == section && (hasCategoryHit || hasSearchHit)) {
            _uiState.update { s ->
                s.copy(
                    itemsByCategory = if (!hasCategoryHit) s.itemsByCategory else s.itemsByCategory.mapValues { (_, list) ->
                        if (list.none { it.cardId == cardId }) list
                        else list.map { if (it.cardId == cardId) it.copy(poster = u.poster) else it }
                    },
                    vodSearchResults = if (!hasSearchHit) s.vodSearchResults else s.vodSearchResults.map {
                        if (it.cardId == cardId) it.copy(poster = u.poster) else it
                    },
                )
            }
        }
    }

    private suspend fun fetchCategoryItems(
        acc: XtreamAccount,
        section: XtreamSection,
        sortOrder: VodSortOrder,
        categoryId: String,
        key: String,
        prefetch: Boolean = false,
        epoch: Long,
    ) {
        if (catalogEpoch(acc.id) != epoch) return
        // The row's deadline starts with its permit: rows queued behind the slots wait on us, not the provider.
        if (isCurrent(acc.id, section, sortOrder)) {
            _uiState.update { it.copy(rowLoads = it.rowLoads + (categoryId to BoundedLoad.begin(LoadSurface.HUB_ROW))) }
        }
        val outcome = BoundedLoad.run(
            surface = LoadSurface.HUB_ROW,
            isEmpty = { it.items.isEmpty() },
            report = mapOf("source_type" to acc.sourceType, "section" to section.name.lowercase()),
        ) { fetchWindow(acc, section, sortOrder, categoryId, offset = 0, prefetch = prefetch) }
        if (catalogEpoch(acc.id) != epoch) return
        val window = outcome.valueOrNull()
        if (window == null) {
            // Failed or timed out: the row STAYS, with its Retry tile. Not cached — the next Retry asks again.
            if (isCurrent(acc.id, section, sortOrder)) {
                _uiState.update { it.copy(rowLoads = it.rowLoads + (categoryId to outcome.status)) }
            }
            return
        }
        val (rawItems, hasMore, totalCount) = window
        val items = hydrateAndSort(rawItems, sortOrder)
        itemsCache[key] = items
        hasMoreCache[key] = hasMore
        if (totalCount != null) {
            totalCountCache[totalCountCacheKey(acc.id, section, categoryId)] = totalCount
        }
        // Publish only while this account/section/sort is still on screen: a prefetch that lands after
        // a switch would otherwise inject its items under a category id the new section may reuse.
        // Nothing is lost — the cache above serves them the moment the user comes back.
        if (isCurrent(acc.id, section, sortOrder)) {
            _uiState.update {
                it.copy(
                    itemsByCategory = it.itemsByCategory + (categoryId to items),
                    hasMoreByCategory = it.hasMoreByCategory + (categoryId to hasMore),
                    totalCountByCategory = totalCount?.let { count -> it.totalCountByCategory + (categoryId to count) } ?: it.totalCountByCategory,
                    rowLoads = it.rowLoads + (categoryId to outcome.status),
                )
            }
            if (!prefetch) {
                enqueuePosterRatingsForItems(items)
            }
        }
    }

    private suspend fun fetchCategoryItemsLegacy(
        acc: XtreamAccount,
        section: XtreamSection,
        sortOrder: VodSortOrder,
        categoryId: String,
    ): List<XtreamHubItem> {
        // Xtream lands here only while its index is still building: keep just the first window —
        // registering an entire 10k-item category (rows + registry + UI state) was a first-launch
        // heap spike, and the index takes over with real paging once categories reload. Stalker
        // VOD/series have no index to heal from, so they stay uncapped.
        fun <T> List<T>.bounded(): List<T> = if (acc.isXtream()) take(PAGE_SIZE) else this
        val client = clientFactory.clientFor(acc)
        val items: List<XtreamHubItem> = when (section) {
            XtreamSection.LIVE -> client.liveChannels(acc, categoryId).getOrThrow().bounded().map { ch ->
                val id = XtreamItemRegistry.liveId(acc.id, ch.streamId)
                registry.register(
                    XtreamResolvedItem(
                        id = id, type = ContentType.TV, name = ch.name, poster = ch.logo,
                        streamUrl = ch.streamUrl, kind = com.nuvio.tv.core.iptv.XtreamKind.LIVE,
                        accountId = acc.id, streamId = ch.streamId
                    )
                )
                XtreamHubItem(id, ch.name, ch.logo, isLive = true, contentId = id, streamUrl = ch.streamUrl)
            }
            XtreamSection.MOVIES -> {
                fun parseRating(raw: String?): Float? =
                    raw?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f && it <= 10f }
                val raw = client.vodMovies(acc, categoryId).getOrThrow()
                val ordered = when (sortOrder) {
                    VodSortOrder.PLAYLIST_ORDER -> raw
                    VodSortOrder.RECENTLY_ADDED -> raw.sortedWith(
                        compareBy<com.nuvio.tv.core.iptv.XtreamMovie> { if ((it.addedAt ?: 0L) > 0L) 0 else 1 }
                            .thenByDescending { it.addedAt ?: 0L }
                    )
                    VodSortOrder.RATING -> raw.sortedWith(
                        compareBy<com.nuvio.tv.core.iptv.XtreamMovie> { if ((parseRating(it.rating) ?: 0f) > 0f) 0 else 1 }
                            .thenByDescending { parseRating(it.rating) ?: 0f }
                    )
                    VodSortOrder.RELEASE_YEAR -> raw.sortedWith(
                        compareBy<com.nuvio.tv.core.iptv.XtreamMovie> { if ((it.year ?: 0) > 0) 0 else 1 }
                            .thenByDescending { it.year ?: 0 }
                            .thenBy { if ((parseRating(it.rating) ?: 0f) > 0f) 0 else 1 }
                            .thenByDescending { parseRating(it.rating) ?: 0f }
                    )
                }.bounded()
                ordered.map { m ->
                    val id = XtreamItemRegistry.vodId(acc.id, m.streamId)
                    val rating = parseRating(m.rating)
                    registry.register(
                        XtreamResolvedItem(
                            id = id, type = ContentType.MOVIE, name = m.name, poster = m.poster,
                            imdbRating = rating, streamUrl = m.streamUrl,
                            accountId = acc.id, streamId = m.streamId
                        )
                    )
                    XtreamHubItem(
                        id, m.name, m.poster, isLive = false, contentId = id, streamUrl = null,
                        imdbRating = rating, year = m.year, addedAt = m.addedAt, tmdbId = m.tmdb,
                    )
                }
            }
            XtreamSection.SERIES -> {
                fun parseRating(raw: String?): Float? =
                    raw?.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f && it <= 10f }
                val raw = client.series(acc, categoryId).getOrThrow()
                val ordered = when (sortOrder) {
                    VodSortOrder.PLAYLIST_ORDER -> raw
                    VodSortOrder.RECENTLY_ADDED -> raw.sortedWith(
                        compareBy<com.nuvio.tv.core.iptv.XtreamSeriesItem> { if ((it.addedAt ?: 0L) > 0L) 0 else 1 }
                            .thenByDescending { it.addedAt ?: 0L }
                    )
                    VodSortOrder.RATING -> raw.sortedWith(
                        compareBy<com.nuvio.tv.core.iptv.XtreamSeriesItem> { if ((parseRating(it.rating) ?: 0f) > 0f) 0 else 1 }
                            .thenByDescending { parseRating(it.rating) ?: 0f }
                    )
                    VodSortOrder.RELEASE_YEAR -> raw.sortedWith(
                        compareBy<com.nuvio.tv.core.iptv.XtreamSeriesItem> { if ((it.year ?: 0) > 0) 0 else 1 }
                            .thenByDescending { it.year ?: 0 }
                            .thenBy { if ((parseRating(it.rating) ?: 0f) > 0f) 0 else 1 }
                            .thenByDescending { parseRating(it.rating) ?: 0f }
                    )
                }.bounded()
                ordered.map { s ->
                    val id = XtreamItemRegistry.seriesId(acc.id, s.seriesId)
                    val rating = parseRating(s.rating)
                    registry.register(
                        XtreamResolvedItem(
                            id = id, type = ContentType.SERIES, name = s.name, poster = s.poster,
                            description = s.plot, imdbRating = rating,
                            streamUrl = "", kind = com.nuvio.tv.core.iptv.XtreamKind.SERIES,
                            accountId = acc.id, streamId = s.seriesId
                        )
                    )
                    XtreamHubItem(
                        id, s.name, s.poster, isLive = false, contentId = id, streamUrl = null,
                        detailType = "series", imdbRating = rating, year = s.year, addedAt = s.addedAt, tmdbId = s.tmdb,
                    )
                }
            }
        }
        return items
    }

    private fun hydrateAndSort(
        items: List<XtreamHubItem>,
        sortOrder: VodSortOrder,
        ratingSource: PosterRatingSource = currentPosterRatingSource,
    ): List<XtreamHubItem> =
        sortVodItemsIfNeeded(applyCachedPosterRatings(items), sortOrder, ratingSource)

    private fun sortVodItemsIfNeeded(
        items: List<XtreamHubItem>,
        sortOrder: VodSortOrder,
        ratingSource: PosterRatingSource = currentPosterRatingSource,
    ): List<XtreamHubItem> =
        if (sortOrder == VodSortOrder.RELEASE_YEAR || sortOrder == VodSortOrder.RATING) {
            sortVodItems(items, sortOrder, ratingSource)
        } else {
            items
        }

    private fun sortVodItems(
        items: List<XtreamHubItem>,
        sortOrder: VodSortOrder,
        ratingSource: PosterRatingSource = currentPosterRatingSource,
    ): List<XtreamHubItem> = sortXtreamVodItems(items, sortOrder, ratingSource)

    private fun sortOrderFromItemsCacheKey(key: String): VodSortOrder? {
        val marker = when {
            key.contains("|${XtreamSection.MOVIES.name}|") -> "|${XtreamSection.MOVIES.name}|"
            key.contains("|${XtreamSection.SERIES.name}|") -> "|${XtreamSection.SERIES.name}|"
            else -> return null
        }
        val sortName = key.substringAfterLast(marker).substringBefore('|')
        return runCatching { VodSortOrder.valueOf(sortName) }.getOrNull()
    }

    private fun reSortCachedRatingLists(source: PosterRatingSource) {
        for (entry in itemsCache.entries) {
            val cacheOrder = sortOrderFromItemsCacheKey(entry.key) ?: continue
            if (cacheOrder != VodSortOrder.RATING && cacheOrder != VodSortOrder.RELEASE_YEAR) continue
            val sorted = sortVodItems(entry.value, cacheOrder, source)
            if (sorted != entry.value) entry.setValue(sorted)
        }
    }

    /** Mark a channel as just-watched so it shows in Recent Channels and stays replayable. */
    fun recordPlayed(item: XtreamHubItem) {
        val ref = item.toLiveRef() ?: return
        viewModelScope.launch { liveStore.recordPlayed(ref) }
    }

    /** Add/remove a live channel from the platform Library (same store as movies). */
    fun toggleFavorite(item: XtreamHubItem) {
        val ref = item.toLiveRef() ?: return
        val adding = item.cardId !in favoriteLiveIds.value
        viewModelScope.launch {
            libraryRepository.toggleDefault(
                LibraryEntryInput(
                    itemId = item.cardId,
                    itemType = "tv",
                    title = item.name,
                    poster = item.poster,
                    posterShape = PosterShape.LANDSCAPE,
                    logo = item.poster
                )
            )
            // Persist the stream url so the Library click can replay it later.
            if (adding) liveStore.remember(ref)
        }
    }

    private fun XtreamHubItem.toLiveRef(): LiveChannelRef? {
        val url = streamUrl ?: return null
        return LiveChannelRef(id = cardId, name = name, logo = poster, streamUrl = url)
    }

    private fun LiveChannelRef.toHubItem(): XtreamHubItem =
        XtreamHubItem(id, name, logo, isLive = true, contentId = id, streamUrl = streamUrl)

    private fun shouldFetchPosterRatings(): Boolean =
        currentPosterRatingSource.requiresMdbListLookup &&
            (_uiState.value.showImdbRatings || _uiState.value.vodSortOrder == VodSortOrder.RATING) &&
            mdbListRepository.isAvailable(currentMdbListSettings)

    private fun posterRatingCacheKey(item: XtreamHubItem): String? {
        if (item.isLive) return null
        val tmdb = item.tmdbId?.takeIf { it > 0 } ?: return null
        val type = if (item.detailType.equals("series", ignoreCase = true)) "show" else "movie"
        return "$type:$tmdb"
    }

    private fun applyCachedPosterRatings(items: List<XtreamHubItem>): List<XtreamHubItem> {
        if (items.isEmpty() || posterRatingCache.isEmpty()) return items
        var changed = false
        val updated = items.map { item ->
            val key = posterRatingCacheKey(item) ?: return@map item
            val cached = posterRatingCache[key] ?: return@map item
            val nextImdb = cached.first ?: item.posterImdbRating
            val nextTmdb = cached.second ?: item.posterTmdbRating
            if (nextImdb != item.posterImdbRating || nextTmdb != item.posterTmdbRating) {
                changed = true
                item.copy(posterImdbRating = nextImdb, posterTmdbRating = nextTmdb)
            } else {
                item
            }
        }
        return if (changed) updated else items
    }

    private fun enqueuePosterRatingsForVisibleState() {
        val state = _uiState.value
        val items = buildList {
            state.itemsByCategory.values.forEach { addAll(it) }
            addAll(state.vodSearchResults)
        }
        if (items.isNotEmpty()) {
            enqueuePosterRatingsForItems(items)
        }
    }

    private fun enqueuePosterRatingsForItems(items: List<XtreamHubItem>) {
        if (items.isEmpty() || !shouldFetchPosterRatings()) return

        data class Lookup(val key: String, val tmdbId: Int, val detailType: String)
        val lookups = mutableListOf<Lookup>()
        val seenKeys = HashSet<String>()
        for (item in items) {
            if (item.hasResolvedPosterSourceRatings()) continue
            val key = posterRatingCacheKey(item) ?: continue
            if (!seenKeys.add(key)) continue
            if (posterRatingCache.containsKey(key) || key in posterRatingNegativeKeys) continue
            if (!posterRatingInFlightKeys.add(key)) continue
            lookups += Lookup(key, requireNotNull(item.tmdbId), item.detailType)
        }
        if (lookups.isEmpty()) return

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val results: List<Pair<String, Pair<Float?, Float?>?>> = coroutineScope {
                    lookups.map { lookup ->
                        async(Dispatchers.IO) {
                            val ratings = try {
                                mdbListRepository.getPosterRatingsForTmdb(lookup.tmdbId, lookup.detailType)
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                null
                            }
                            val pair = ratings?.let {
                                val imdb = PosterRatingSource.normalizeImdbScore(it.imdb)
                                val tmdb = PosterRatingSource.normalizeTmdbScore(it.tmdb)
                                if (imdb != null || tmdb != null) imdb to tmdb else null
                            }
                            lookup.key to pair
                        }
                    }.awaitAll()
                }

                val resolved = HashMap<String, Pair<Float?, Float?>>()
                for ((key, pair) in results) {
                    if (pair != null) {
                        posterRatingCache[key] = pair
                        resolved[key] = pair
                    } else {
                        posterRatingNegativeKeys.add(key)
                    }
                }
                if (resolved.isNotEmpty()) {
                    applyPosterRatingsBatch(resolved)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
            } finally {
                lookups.forEach { posterRatingInFlightKeys.remove(it.key) }
            }
        }
    }

    private fun applyPosterRatingsBatch(resolved: Map<String, Pair<Float?, Float?>>) {
        val ratingSource = currentPosterRatingSource
        fun patchAndSortList(list: List<XtreamHubItem>, sortOrder: VodSortOrder?): List<XtreamHubItem> {
            var changed = false
            val patched = list.map { item ->
                val key = posterRatingCacheKey(item) ?: return@map item
                val pair = resolved[key] ?: return@map item
                val nextImdb = pair.first ?: item.posterImdbRating
                val nextTmdb = pair.second ?: item.posterTmdbRating
                if (nextImdb != item.posterImdbRating || nextTmdb != item.posterTmdbRating) {
                    changed = true
                    item.copy(posterImdbRating = nextImdb, posterTmdbRating = nextTmdb)
                } else {
                    item
                }
            }
            if (!changed) return list
            return if (sortOrder == VodSortOrder.RATING || sortOrder == VodSortOrder.RELEASE_YEAR) {
                sortXtreamVodItems(patched, sortOrder, ratingSource)
            } else {
                patched
            }
        }

        for (entry in itemsCache.entries) {
            val cacheOrder = sortOrderFromItemsCacheKey(entry.key)
            val patched = patchAndSortList(entry.value, cacheOrder)
            if (patched !== entry.value) entry.setValue(patched)
        }

        _uiState.update { state ->
            val activeSortOrder = if (state.section == XtreamSection.LIVE) null else state.vodSortOrder
            var changed = false
            val updatedCategories = state.itemsByCategory.mapValues { (_, list) ->
                val patched = patchAndSortList(list, activeSortOrder)
                if (patched !== list) changed = true
                patched
            }
            val updatedSearch = patchAndSortList(state.vodSearchResults, activeSortOrder)
            if (updatedSearch !== state.vodSearchResults) changed = true
            if (changed) {
                state.copy(
                    itemsByCategory = updatedCategories,
                    vodSearchResults = updatedSearch,
                )
            } else {
                state
            }
        }
    }

    /** Bundle for the single combined layout-preference collector. */
    private data class CardPrefs(
        val widthDp: Int,
        val heightDp: Int,
        val cornerRadiusDp: Int,
        val labelsEnabled: Boolean
    )

    companion object {
        const val ARG_FIXED_SECTION = "fixedSection"
        const val VOD_SEARCH_CATEGORY_ID = "__vod_search"
        private const val VOD_SEARCH_LIMIT = 200
        private const val VOD_SEARCH_INDEX_WAIT_MS = 12_000L
    }
}
