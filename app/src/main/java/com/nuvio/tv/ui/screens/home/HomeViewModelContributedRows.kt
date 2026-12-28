package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.core.contracts.ContributedHomeRow
import com.nuvio.tv.core.contracts.ContributedRows
import com.nuvio.tv.core.contracts.HomeSectionContributorRegistry
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Rows OTHER sources contribute to Home (a media server's own Continue Watching / Next Up / Recently added / a
 * library) - media-servers design 5.4, owner decisions 2026-10-06: they are off until the viewer turns them on in
 * the server's settings, they join the same order / hide preferences as add-on rows (keyed by the stable
 * [ContributedRows.homeKey]), and they never feed the hero.
 *
 * They are plain [CatalogRow]s in the same state the add-on rows live in, so ordering, hiding, focus and the
 * modern/classic/grid layouts need nothing special. The contributor gates its own fetches (TTL, backoff,
 * lifecycle): this file never polls, it asks when Home loads, when Home comes back (refreshHomeCatalogsIfStale)
 * and when a contributor says its configuration changed.
 */
internal fun HomeViewModel.contributedRowKeys(): List<String> =
    HomeSectionContributorRegistry.declaredRows().map { ContributedRows.homeKey(it.key, it.rawType) }

/** A contributor's configuration changed (a server added / edited / signed in): ask again. */
internal fun HomeViewModel.observeContributedRowsPipeline() {
    viewModelScope.launch {
        var isInitialEmission = true
        HomeSectionContributorRegistry.changes().collectLatest {
            val force = !isInitialEmission
            isInitialEmission = false
            refreshContributedRowsPipeline(force = force)
        }
    }
}

internal suspend fun HomeViewModel.refreshContributedRowsPipeline(force: Boolean) {
    if (HomeSectionContributorRegistry.isEmpty) return
    val rows = try {
        HomeSectionContributorRegistry.collectSections(force)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        return
    }
    val catalogRows = rows.map { it.toCatalogRow() }
    val newKeys = catalogRows.map { it.legacyKeyForHome() }.toSet()
    val enrichedById = _enrichedPreviews.value
    var changed = false
    val updatedRowKeys = mutableListOf<String>()
    synchronized(catalogStateLock) {
        val stale = catalogsMap.keys.filter { ContributedRows.isContributedHomeKey(it) && it !in newKeys }
        stale.forEach { key -> removeCatalogRowLocked(key); truncatedRowCache.remove(key); changed = true }
        catalogRows.forEach { row ->
            val key = row.legacyKeyForHome()
            val existing = catalogsMap[key]
            val mergedRow = mergeContributedRowPreservingEnrichment(existing, row, enrichedById)
            if (existing != mergedRow) {
                replaceCatalogRow(key, mergedRow)
                truncatedRowCache.remove(key)
                updatedRowKeys += key
                changed = true
            }
        }
        // Keep contributed rows in their saved homeCatalogOrderKeys position even when they land after cold start.
    }
    val beforeOrder = synchronized(catalogStateLock) { catalogOrder.toList() }
    rebuildCatalogOrder(addonsCache)
    val afterOrder = synchronized(catalogStateLock) { catalogOrder.toList() }
    if (beforeOrder != afterOrder) changed = true
    if (changed) {
        scheduleUpdateCatalogRows()
        updatedRowKeys.forEach { onCatalogRowItemsChanged(it) }
    }
}

internal fun mergeContributedRowPreservingEnrichment(
    existing: CatalogRow?,
    incoming: CatalogRow,
    enrichedById: Map<String, MetaPreview> = emptyMap()
): CatalogRow {
    if (existing == null && enrichedById.isEmpty()) return incoming
    val existingById = existing?.items?.associateBy { it.id }.orEmpty()
    if (existingById.isEmpty() && enrichedById.isEmpty()) return incoming
    var anyMerged = false
    val mergedItems = incoming.items.map { newItem ->
        val prev = existingById[newItem.id] ?: enrichedById[newItem.id]
        if (prev == null) {
            newItem
        } else {
            val merged = newItem.copy(
                name = newItem.name.ifBlank { prev.name },
                poster = newItem.poster ?: prev.poster,
                background = newItem.background ?: prev.background,
                logo = newItem.logo ?: prev.logo,
                description = prev.description?.takeIf { it.isNotBlank() } ?: newItem.description,
                releaseInfo = newItem.releaseInfo ?: prev.releaseInfo,
                imdbRating = newItem.imdbRating ?: prev.imdbRating,
                genres = if (newItem.genres.isNotEmpty()) newItem.genres else prev.genres,
                runtime = newItem.runtime ?: prev.runtime,
                status = newItem.status ?: prev.status,
                ageRating = newItem.ageRating ?: prev.ageRating,
                language = newItem.language ?: prev.language,
                country = newItem.country ?: prev.country,
                imdbId = newItem.imdbId ?: prev.imdbId,
                tmdbId = newItem.tmdbId ?: prev.tmdbId,
                seasonCount = newItem.seasonCount ?: prev.seasonCount,
                trailerYtIds = if (newItem.trailerYtIds.isNotEmpty()) newItem.trailerYtIds else prev.trailerYtIds,
                mdbListRatings = newItem.mdbListRatings ?: prev.mdbListRatings,
                mdbListRatingOrder = if (newItem.mdbListRatingOrder.isNotEmpty()) newItem.mdbListRatingOrder else prev.mdbListRatingOrder,
                posterImdbRating = newItem.posterImdbRating ?: prev.posterImdbRating,
                posterTmdbRating = newItem.posterTmdbRating ?: prev.posterTmdbRating,
            )
            if (merged != newItem) anyMerged = true
            merged
        }
    }
    return if (anyMerged) incoming.copy(items = mergedItems) else incoming
}

private fun CatalogRow.legacyKeyForHome(): String = com.nuvio.tv.domain.model.catalogRowLegacyKey(addonId, apiType, catalogId)

/** A contributed row as the catalog row Home already knows how to render. */
internal fun ContributedHomeRow.toCatalogRow(): CatalogRow = CatalogRow(
    addonId = ContributedRows.ADDON_ID,
    addonName = subtitle,
    addonBaseUrl = "",
    catalogId = key,
    catalogName = title,
    type = ContentType.fromString(rawType.ifBlank { ContributedRows.TYPE }),
    rawType = rawType.ifBlank { ContributedRows.TYPE },
    items = items,
    isLoading = false,
    hasMore = hasMore,
    loadFailed = loadFailed,
)
