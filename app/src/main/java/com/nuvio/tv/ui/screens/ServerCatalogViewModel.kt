package com.nuvio.tv.ui.screens

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.data.local.MDBListSettingsDataStore
import com.nuvio.tv.data.mediaserver.ServerCatalog
import com.nuvio.tv.data.mediaserver.ServerItemRef
import com.nuvio.tv.data.repository.MDBListRepository
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.MDBListSettings
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterRatingSource
import com.nuvio.tv.domain.model.mergeCatalogPage
import com.nuvio.tv.domain.model.nextCatalogSkip
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class ServerCatalogViewModel internal constructor(
    savedStateHandle: SavedStateHandle,
    private val serverCatalog: ServerCatalog,
    private val profileManager: com.nuvio.tv.core.profile.ProfileManager,
    private val mdbListRepository: MDBListRepository,
    private val mdbListSettingsDataStore: MDBListSettingsDataStore,
    private val layoutPreferenceDataStore: LayoutPreferenceDataStore,
    private val ioDispatcher: CoroutineDispatcher
) : ViewModel() {
    @Inject
    constructor(
        savedStateHandle: SavedStateHandle,
        serverCatalog: ServerCatalog,
        profileManager: com.nuvio.tv.core.profile.ProfileManager,
        mdbListRepository: MDBListRepository,
        mdbListSettingsDataStore: MDBListSettingsDataStore,
        layoutPreferenceDataStore: LayoutPreferenceDataStore
    ) : this(
        savedStateHandle = savedStateHandle,
        serverCatalog = serverCatalog,
        profileManager = profileManager,
        mdbListRepository = mdbListRepository,
        mdbListSettingsDataStore = mdbListSettingsDataStore,
        layoutPreferenceDataStore = layoutPreferenceDataStore,
        ioDispatcher = Dispatchers.IO
    )

    private val collection = ServerItemRef.parse(savedStateHandle.get<String>("itemId"))
    private val connectionId = savedStateHandle.get<String>("addonId")?.let(ServerCatalog::connectionIdFromAddonId)
    private val catalogId = savedStateHandle.get<String>("catalogId")
    private val contributed = savedStateHandle.get<String>("addonId") == com.nuvio.tv.core.contracts.ContributedRows.ADDON_ID
    private val profileId = profileManager.activeProfileId.value
    private var contributedRow: com.nuvio.tv.core.contracts.ContributedHomeRow? = null
    private val _row = MutableStateFlow<CatalogRow?>(null)
    private val _failed = MutableStateFlow(false)
    val row: StateFlow<CatalogRow?> = _row.asStateFlow()
    val failed: StateFlow<Boolean> = _failed.asStateFlow()

    @Volatile private var currentPosterRatingSource: PosterRatingSource = PosterRatingSource.CATALOG
    @Volatile private var showPosterRatings: Boolean = true
    @Volatile private var currentMdbListSettings: MDBListSettings = MDBListSettings()
    private val posterRatingCache = ConcurrentHashMap<String, Pair<Float?, Float?>>()
    private val posterRatingNegativeIds = ConcurrentHashMap.newKeySet<String>()
    private val posterRatingInFlightIds = ConcurrentHashMap.newKeySet<String>()

    init {
        observePosterRatingPreferences()
        retry()
    }

    private fun observePosterRatingPreferences() {
        viewModelScope.launch {
            combine(
                layoutPreferenceDataStore.posterRatingSource.distinctUntilChanged(),
                layoutPreferenceDataStore.homeImdbRatingsVisibility.distinctUntilChanged(),
                mdbListSettingsDataStore.settings.distinctUntilChanged()
            ) { source, visibility, mdbSettings ->
                Triple(source, visibility.showRatings, mdbSettings)
            }.collect { (source, showRatings, mdbSettings) ->
                val changed = currentPosterRatingSource != source ||
                    showPosterRatings != showRatings ||
                    currentMdbListSettings != mdbSettings
                currentPosterRatingSource = source
                showPosterRatings = showRatings
                currentMdbListSettings = mdbSettings
                if (changed) {
                    posterRatingNegativeIds.clear()
                }
                val currentItems = _row.value?.items.orEmpty()
                if (currentItems.isNotEmpty() && shouldFetchPosterRatings()) {
                    enqueuePosterRatingsForItems(currentItems)
                }
            }
        }
    }

    fun retry() {
        if (_row.value != null) { loadMore(); return }
        _failed.value = false
        viewModelScope.launch {
            val loaded = loadOrNull {
                when {
                    contributed -> {
                        val source = catalogId?.let { com.nuvio.tv.core.contracts.HomeSectionContributorRegistry.row(it) }
                        contributedRow = source
                        source?.takeUnless { it.loadFailed }?.let {
                            CatalogRow(
                                addonId = com.nuvio.tv.core.contracts.ContributedRows.ADDON_ID,
                                addonName = it.subtitle, addonBaseUrl = "", catalogId = it.key, catalogName = it.title,
                                type = com.nuvio.tv.domain.model.ContentType.fromString(it.rawType),
                                rawType = it.rawType, items = it.items, hasMore = it.hasMore,
                                supportsSkip = true, nextSkip = it.items.size
                            )
                        }
                    }
                    collection != null -> serverCatalog.collectionRow(collection)
                    connectionId != null && catalogId != null -> serverCatalog.row(connectionId, catalogId)
                    else -> null
                }
            }?.let { row -> row.copy(items = applyCachedPosterRatings(row.items)) }
            _row.value = if (profileManager.activeProfileId.value == profileId) loaded else null
            _failed.value = _row.value == null
            _row.value?.items?.let(::enqueuePosterRatingsForItems)
        }
    }

    fun loadMore() {
        if (profileManager.activeProfileId.value != profileId) {
            _row.value = null
            _failed.value = true
            return
        }
        val current = _row.value ?: return
        if (current.isLoading || !current.hasMore) return
        _failed.value = false
        _row.value = current.copy(isLoading = true)
        viewModelScope.launch {
            val page = loadOrNull {
                val source = contributedRow
                if (source == null) serverCatalog.page(current, current.nextCatalogSkip())
                else com.nuvio.tv.core.contracts.HomeSectionContributorRegistry.loadSourcePage(
                    source.sourceKey, source.listId, current.nextSkip
                )?.let {
                    current.copy(items = it.items, hasMore = it.nextSkip != null,
                        nextSkip = it.nextSkip ?: current.nextSkip + it.items.size)
                }
            }?.let { loadedPage -> loadedPage.copy(items = applyCachedPosterRatings(loadedPage.items)) }
            if (profileManager.activeProfileId.value != profileId) {
                _row.value = null
                _failed.value = true
                return@launch
            }
            _failed.value = page == null
            _row.update { row ->
                row ?: return@update null
                page?.let(row::mergeCatalogPage)?.copy(isLoading = false) ?: row.copy(isLoading = false)
            }
            page?.items?.let(::enqueuePosterRatingsForItems)
        }
    }

    private fun shouldFetchPosterRatings(): Boolean =
        currentPosterRatingSource.requiresMdbListLookup &&
            showPosterRatings &&
            mdbListRepository.isAvailable(currentMdbListSettings)

    private fun applyCachedPosterRatings(items: List<MetaPreview>): List<MetaPreview> {
        if (items.isEmpty() || posterRatingCache.isEmpty()) return items
        var changed = false
        val updated = items.map { item ->
            val cached = posterRatingCache[item.id] ?: return@map item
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

    private fun enqueuePosterRatingsForItems(items: List<MetaPreview>) {
        if (items.isEmpty() || !shouldFetchPosterRatings()) return
        val toFetch = mutableListOf<MetaPreview>()
        val seenIds = HashSet<String>()
        for (item in items) {
            if (item.hasResolvedPosterSourceRatings()) continue
            if (!seenIds.add(item.id)) continue
            if (posterRatingCache.containsKey(item.id) || item.id in posterRatingNegativeIds) continue
            if (!posterRatingInFlightIds.add(item.id)) continue
            toFetch += item
        }
        if (toFetch.isEmpty()) return

        viewModelScope.launch(ioDispatcher) {
            try {
                val results: List<Pair<String, Pair<Float?, Float?>?>> = coroutineScope {
                    toFetch.map { item ->
                        async(ioDispatcher) {
                            val ratings = try {
                                mdbListRepository.getPosterRatingsForMeta(
                                    meta = item.toMdbMeta(),
                                    fallbackItemId = item.id,
                                    fallbackItemType = item.apiType
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                null
                            }
                            val pair = ratings?.let {
                                val imdb = PosterRatingSource.normalizeImdbScore(it.imdb)
                                val tmdb = PosterRatingSource.normalizeTmdbScore(it.tmdb)
                                if (imdb != null || tmdb != null) imdb to tmdb else null
                            }
                            item.id to pair
                        }
                    }.awaitAll()
                }

                val resolved = HashMap<String, Pair<Float?, Float?>>()
                for ((itemId, pair) in results) {
                    if (pair != null) {
                        posterRatingCache[itemId] = pair
                        resolved[itemId] = pair
                    } else {
                        posterRatingNegativeIds.add(itemId)
                    }
                }
                if (resolved.isNotEmpty() && profileManager.activeProfileId.value == profileId) {
                    _row.update { currentRow ->
                        currentRow ?: return@update null
                        var changed = false
                        val updatedItems = currentRow.items.map { item ->
                            val pair = resolved[item.id] ?: return@map item
                            val nextImdb = pair.first ?: item.posterImdbRating
                            val nextTmdb = pair.second ?: item.posterTmdbRating
                            if (nextImdb != item.posterImdbRating || nextTmdb != item.posterTmdbRating) {
                                changed = true
                                item.copy(posterImdbRating = nextImdb, posterTmdbRating = nextTmdb)
                            } else {
                                item
                            }
                        }
                        if (changed) currentRow.copy(items = updatedItems) else currentRow
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            } finally {
                toFetch.forEach { posterRatingInFlightIds.remove(it.id) }
            }
        }
    }

    private fun MetaPreview.toMdbMeta(): Meta = Meta(
        id = id,
        type = type,
        name = name,
        poster = poster,
        posterShape = posterShape,
        background = background,
        logo = logo,
        description = description,
        releaseInfo = releaseInfo,
        imdbRating = imdbRating,
        genres = genres,
        runtime = runtime,
        director = director,
        cast = emptyList(),
        videos = emptyList(),
        country = country,
        awards = null,
        language = language,
        links = links,
        imdbId = imdbId,
        tmdbId = tmdbId
    )

    private suspend fun loadOrNull(block: suspend () -> CatalogRow?): CatalogRow? =
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
}
