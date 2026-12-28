package com.nuvio.tv.ui.screens.home

import androidx.lifecycle.viewModelScope
import com.nuvio.tv.domain.model.HomeLayout
import com.nuvio.tv.domain.model.MDBListRatings
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.MetaPreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val ROW_FOCUS_DEBOUNCE_MS = 250L

internal fun HomeViewModel.onFocusedRowChangedForMdbBatch(rowKey: String?) {
    if (rowKey == null) return
    lastFocusedMdbBatchRowKey = rowKey
    if (!isMdbBatchPrefetchEnabled()) return

    val isFirst = !mdbBatchHasFired
    mdbBatchRowFocusJob?.cancel()
    mdbBatchRowFocusJob = viewModelScope.launch(Dispatchers.IO) {
        if (!isFirst) delay(ROW_FOCUS_DEBOUNCE_MS)
        mdbBatchHasFired = true
        batchFetchRatingsForRowAndNext(rowKey)
    }
}

internal fun HomeViewModel.onCatalogRowItemsChanged(rowKey: String) {
    if (!isMdbBatchPrefetchEnabled()) return

    viewModelScope.launch(Dispatchers.IO) {
        val row = readCatalogRow(rowKey) ?: return@launch
        val newItems = row.items.filter { needsMdbBatchFetch(it) }
        if (newItems.isEmpty()) return@launch
        batchFetchRatingsForItems(newItems)
    }
}

internal fun HomeViewModel.prefetchPosterRatingsForLoadedRows() {
    if (!isMdbBatchPrefetchEnabled()) return

    val state = _uiState.value
    if (state.homeLayout == HomeLayout.MODERN) {
        val focusedRow = lastFocusedMdbBatchRowKey
            ?: _modernHomePresentation.value.rows.list
                .firstOrNull {
                    it.key != MODERN_CONTINUE_WATCHING_ROW_KEY &&
                        it.key != MODERN_UPCOMING_ROW_KEY
                }?.key
        if (focusedRow != null) {
            onFocusedRowChangedForMdbBatch(focusedRow)
            return
        }
    }

    val itemsToFetch = state.catalogRows
        .asSequence()
        .flatMap { it.items.asSequence() }
        .filter { needsMdbBatchFetch(it) }
        .distinctBy { it.id }
        .toList()
    if (itemsToFetch.isEmpty()) return

    viewModelScope.launch(Dispatchers.IO) {
        batchFetchRatingsForItems(itemsToFetch)
    }
}

private suspend fun HomeViewModel.batchFetchRatingsForRowAndNext(focusedRowKey: String) {
    if (focusedRowKey == MODERN_CONTINUE_WATCHING_ROW_KEY ||
        focusedRowKey == MODERN_UPCOMING_ROW_KEY
    ) return

    val allRows = _modernHomePresentation.value.rows.list
    val focusedIdx = allRows.indexOfFirst { it.key == focusedRowKey }
    if (focusedIdx < 0) return

    val targetRowKeys = mutableListOf(focusedRowKey)
    for (i in (focusedIdx + 1) until allRows.size) {
        val nextRow = allRows[i]
        if (nextRow.key != MODERN_CONTINUE_WATCHING_ROW_KEY &&
            nextRow.key != MODERN_UPCOMING_ROW_KEY
        ) {
            targetRowKeys.add(nextRow.key)
            break
        }
    }

    val itemsToFetch = mutableListOf<MetaPreview>()
    val seenIds = HashSet<String>()
    for (rk in targetRowKeys) {
        val carouselRow = allRows.firstOrNull { it.key == rk } ?: continue
        for (carouselItem in carouselRow.items.list) {
            val meta = carouselItem.metaPreview ?: continue
            if (!seenIds.add(meta.id)) continue
            val current = findCatalogItemById(meta.id) ?: meta
            if (!needsMdbBatchFetch(current)) continue
            itemsToFetch.add(current)
        }
    }

    if (itemsToFetch.isEmpty()) return
    batchFetchRatingsForItems(itemsToFetch)
}

private suspend fun HomeViewModel.batchFetchRatingsForItems(items: List<MetaPreview>) {
    if (items.isEmpty()) return

    try {
        val fetched: List<Pair<String, MDBListRatings?>> = coroutineScope {
            items.map { item ->
                async(Dispatchers.IO) {
                    val result = try {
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
                    item.id to result
                }
            }.awaitAll()
        }

        val resolved = LinkedHashMap<String, MDBListRatings>(fetched.size)
        for ((itemId, ratings) in fetched) {
            if (ratings != null) {
                resolved[itemId] = ratings
            } else {
                mdbBatchNegativeIds.add(itemId)
            }
        }
        if (resolved.isNotEmpty()) {
            applyBatchCatalogItemMdbListRatings(resolved)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) { }
}

internal fun HomeViewModel.isMdbBatchPrefetchEnabled(): Boolean {
    val settings = currentMdbListSettings
    if (!mdbListRepository.isAvailable(settings)) return false
    return settings.showOnHero ||
        (currentPosterRatingSource.requiresMdbListLookup && _uiState.value.homeImdbRatingsVisibility.showRatings)
}

private fun HomeViewModel.needsMdbBatchFetch(item: MetaPreview): Boolean {
    if (item.id in mdbBatchNegativeIds) return false
    val needsHero = currentMdbListSettings.showOnHero && item.mdbListRatings == null
    val needsPoster = currentPosterRatingSource.requiresMdbListLookup &&
        _uiState.value.homeImdbRatingsVisibility.showRatings &&
        !item.hasResolvedPosterSourceRatings()
    return needsHero || needsPoster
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
