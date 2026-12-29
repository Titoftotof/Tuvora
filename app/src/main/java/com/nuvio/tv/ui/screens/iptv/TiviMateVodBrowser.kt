package com.nuvio.tv.ui.screens.iptv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tv
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.compose.rememberAsyncImagePainter
import coil3.memory.MemoryCache
import coil3.network.HttpException
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nuvio.tv.R
import com.nuvio.tv.core.image.CustomPosterFallbackInterceptor
import com.nuvio.tv.core.iptv.LoadStatus
import com.nuvio.tv.core.iptv.XtreamCategory
import com.nuvio.tv.core.iptv.match.VodSortOrder
import com.nuvio.tv.ui.components.EmptyScreenState
import com.nuvio.tv.ui.components.ErrorState
import com.nuvio.tv.ui.components.FocusScrollingText
import com.nuvio.tv.ui.components.ImdbRatingSourceLabel
import com.nuvio.tv.ui.components.MDBListRatingsRow
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.components.posterRatingAccentColor
import com.nuvio.tv.ui.screens.settings.SettingsActionRow
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.contentTextDirection
import com.nuvio.tv.ui.util.localizedGenreLabel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first

/**
 * TiviMate-inspired Movies & Series browser:
 *  - Left category column (collapses instantaneously when moving RIGHT into the poster grid,
 *    re-expands on LEFT from column 0 or BACK, and LEFT from categories opens the main sidebar).
 *  - Compact top metadata header (focused title, rating badge, Playlist • Category breadcrumb,
 *    exact "index / total" counter).
 *  - High-speed 5-column (categories open) / 7-column (full-width) poster grid using lean,
 *    size-bounded Coil cards for 60fps browsing on constrained Android TV / Fire TV hardware.
 */
@Composable
internal fun TiviMateVodBrowser(
    uiState: XtreamHubUiState,
    heroPreviewFlow: StateFlow<VodHeroPreview?> = remember { MutableStateFlow(null) },
    accountName: String,
    showAccountHeader: Boolean,
    onOpenAccountPicker: () -> Unit,
    onSelectSortOrder: (VodSortOrder) -> Unit = {},
    onSearchVod: (String) -> Unit = {},
    onClearVodSearch: () -> Unit = {},
    onActivate: (XtreamHubItem) -> Unit,
    onFocusVodItem: (XtreamHubItem?, Boolean) -> Unit = { _, _ -> },
    onRetry: () -> Unit,
    onLoadCategory: (String) -> Unit,
    onRetryCategory: (String) -> Unit,
    onPrefetchCategory: (String) -> Unit,
    onLoadMoreCategory: (String) -> Unit,
    returnCardId: String?,
    restoreReturnCard: Boolean = returnCardId != null,
    onReturnFocusHandled: () -> Unit,
    topUpFocusRequester: FocusRequester? = null,
    autoFocusCategories: Boolean = true,
    categoryListFocusRequester: FocusRequester? = null,
    showInlineSortChip: Boolean = true,
    externalSortFocusRequester: FocusRequester? = null,
    externalSearchFocusRequester: FocusRequester? = null,
    searchTriggerToken: Int = 0,
    suppressFocusSideEffects: Boolean = false,
    sidebarRestoreToken: Int = 0,
    onSidebarRestoreHandled: () -> Unit = {},
) {
    val pageStatus = rememberEffectiveLoadStatus(uiState.categoriesLoad)
    when {
        uiState.error != null -> ErrorState(message = uiState.error, onRetry = onRetry)
        pageStatus is LoadStatus.Failed && uiState.categories.isEmpty() ->
            ErrorState(message = stringResource(R.string.iptv_hub_error_timeout), onRetry = onRetry)
        pageStatus is LoadStatus.Loading && uiState.categories.isEmpty() -> VodBrowserSkeleton()
        uiState.categories.isEmpty() -> EmptyScreenState(
            title = stringResource(R.string.iptv_hub_empty_title),
            subtitle = stringResource(R.string.iptv_hub_empty_subtitle),
        )
        else -> {
            TiviMateVodBrowserContent(
                uiState = uiState,
                heroPreviewFlow = heroPreviewFlow,
                accountName = accountName,
                showAccountHeader = showAccountHeader,
                onOpenAccountPicker = onOpenAccountPicker,
                onSelectSortOrder = onSelectSortOrder,
                onSearchVod = onSearchVod,
                onClearVodSearch = onClearVodSearch,
                onActivate = onActivate,
                onFocusVodItem = onFocusVodItem,
                onLoadCategory = onLoadCategory,
                onRetryCategory = onRetryCategory,
                onPrefetchCategory = onPrefetchCategory,
                onLoadMoreCategory = onLoadMoreCategory,
                returnCardId = returnCardId,
                restoreReturnCard = restoreReturnCard,
                onReturnFocusHandled = onReturnFocusHandled,
                topUpFocusRequester = topUpFocusRequester,
                autoFocusCategories = autoFocusCategories,
                categoryListFocusRequester = categoryListFocusRequester,
                showInlineSortChip = showInlineSortChip,
                externalSortFocusRequester = externalSortFocusRequester,
                externalSearchFocusRequester = externalSearchFocusRequester,
                searchTriggerToken = searchTriggerToken,
                suppressFocusSideEffects = suppressFocusSideEffects,
                sidebarRestoreToken = sidebarRestoreToken,
                onSidebarRestoreHandled = onSidebarRestoreHandled,
            )
        }
    }
}

@Composable
private fun TiviMateVodBrowserContent(
    uiState: XtreamHubUiState,
    heroPreviewFlow: StateFlow<VodHeroPreview?>,
    accountName: String,
    showAccountHeader: Boolean,
    onOpenAccountPicker: () -> Unit,
    onSelectSortOrder: (VodSortOrder) -> Unit,
    onSearchVod: (String) -> Unit,
    onClearVodSearch: () -> Unit,
    onActivate: (XtreamHubItem) -> Unit,
    onFocusVodItem: (XtreamHubItem?, Boolean) -> Unit,
    onLoadCategory: (String) -> Unit,
    onRetryCategory: (String) -> Unit,
    onPrefetchCategory: (String) -> Unit,
    onLoadMoreCategory: (String) -> Unit,
    returnCardId: String?,
    restoreReturnCard: Boolean,
    onReturnFocusHandled: () -> Unit,
    topUpFocusRequester: FocusRequester?,
    autoFocusCategories: Boolean,
    categoryListFocusRequester: FocusRequester?,
    showInlineSortChip: Boolean,
    externalSortFocusRequester: FocusRequester?,
    externalSearchFocusRequester: FocusRequester?,
    searchTriggerToken: Int,
    suppressFocusSideEffects: Boolean,
    sidebarRestoreToken: Int,
    onSidebarRestoreHandled: () -> Unit,
) {
    val searchCategoryId = XtreamHubViewModel.VOD_SEARCH_CATEGORY_ID
    val isSeriesSection = uiState.section == XtreamSection.SERIES
    val searchRowLabel = if (uiState.vodSearchQuery.isNotBlank()) {
        stringResource(R.string.iptv_guide_search_query, uiState.vodSearchQuery)
    } else {
        stringResource(if (isSeriesSection) R.string.iptv_vod_search_series else R.string.iptv_vod_search_movies)
    }
    val realCategories = uiState.categories
    val categories = realCategories
    val scopeAccountKey = uiState.vodSelectionKey
    val accountNamesById = remember(uiState.accounts) {
        uiState.accounts.associate { acc ->
            acc.id to com.nuvio.tv.core.iptv.PlaylistDisplayPolicy.displayName(acc.name)
        }
    }
    var selectedCategoryId by rememberSaveable(scopeAccountKey, uiState.section) {
        mutableStateOf(realCategories.firstOrNull()?.id)
    }
    LaunchedEffect(realCategories) {
        if (selectedCategoryId == null ||
            (selectedCategoryId != searchCategoryId && realCategories.none { it.id == selectedCategoryId })
        ) {
            selectedCategoryId = realCategories.firstOrNull()?.id
        }
    }

    val activeCategoryId = selectedCategoryId ?: realCategories.firstOrNull()?.id
    val isSearchSelected = activeCategoryId == searchCategoryId
    val activeCategory = remember(categories, activeCategoryId) {
        categories.firstOrNull { it.id == activeCategoryId }
    }
    val activeCategoryName = if (isSearchSelected) searchRowLabel else activeCategory?.name.orEmpty()
    val activeOwnerAccountId = remember(uiState.isMultiPlaylistVod, activeCategoryId, uiState.categoryAccountIds) {
        if (!uiState.isMultiPlaylistVod || activeCategoryId == null || activeCategoryId == searchCategoryId) {
            null
        } else {
            uiState.categoryAccountIds[activeCategoryId]
        }
    }
    val activeOwnerAccountName = activeOwnerAccountId?.let { accountNamesById[it] }

    val groupedPlaylists = remember(
        uiState.isMultiPlaylistVod,
        uiState.activeVodAccounts,
        realCategories,
        uiState.categoryAccountIds,
    ) {
        if (!uiState.isMultiPlaylistVod) {
            emptyList()
        } else {
            val byAcc = realCategories.groupBy { uiState.categoryAccountIds[it.id] }
            uiState.activeVodAccounts.mapNotNull { acc ->
                val cats = byAcc[acc.id].orEmpty()
                if (cats.isEmpty()) null else acc to cats
            }
        }
    }
    var expandedAccountIds by remember(scopeAccountKey, uiState.section) {
        mutableStateOf<Set<String>>(emptySet())
    }
    var initializedExpansion by remember(scopeAccountKey, uiState.section) {
        mutableStateOf(false)
    }
    val defaultExpandedIds = remember(groupedPlaylists, realCategories.size) {
        if (groupedPlaylists.isEmpty()) {
            emptySet()
        } else if (realCategories.size <= 24) {
            groupedPlaylists.map { it.first.id }.toSet()
        } else {
            setOf(groupedPlaylists.first().first.id)
        }
    }
    LaunchedEffect(groupedPlaylists, uiState.isMultiPlaylistVod) {
        if (!uiState.isMultiPlaylistVod) {
            expandedAccountIds = emptySet()
            initializedExpansion = false
        } else if (groupedPlaylists.isNotEmpty() && !initializedExpansion) {
            initializedExpansion = true
            expandedAccountIds = defaultExpandedIds
        }
    }
    val effectiveExpandedIds = if (!uiState.isMultiPlaylistVod) {
        emptySet()
    } else if (!initializedExpansion) {
        defaultExpandedIds
    } else {
        expandedAccountIds
    }
    val sidebarEntries: List<VodSidebarEntry> = remember(
        uiState.isMultiPlaylistVod,
        groupedPlaylists,
        effectiveExpandedIds,
        realCategories,
        accountNamesById,
    ) {
        if (!uiState.isMultiPlaylistVod) {
            realCategories.map { VodSidebarEntry.CategoryItem(it, accountId = null, indented = false) }
        } else {
            buildList<VodSidebarEntry> {
                for ((acc, cats) in groupedPlaylists) {
                    val expanded = acc.id in effectiveExpandedIds
                    add(
                        VodSidebarEntry.PlaylistHeader(
                            accountId = acc.id,
                            name = accountNamesById[acc.id] ?: acc.name,
                            categoryCount = cats.size,
                            expanded = expanded,
                        )
                    )
                    if (expanded) {
                        cats.forEach { cat ->
                            add(VodSidebarEntry.CategoryItem(cat, accountId = acc.id, indented = true))
                        }
                    }
                }
            }
        }
    }
    val activeSidebarIndex = remember(sidebarEntries, activeCategoryId, activeOwnerAccountId) {
        val catIdx = sidebarEntries.indexOfFirst { it is VodSidebarEntry.CategoryItem && it.category.id == activeCategoryId }
        if (catIdx >= 0) {
            catIdx
        } else {
            sidebarEntries.indexOfFirst {
                it is VodSidebarEntry.PlaylistHeader && it.accountId == activeOwnerAccountId
            }.coerceAtLeast(0)
        }
    }

    // Load the active category immediately on initial entry or cache hit; use a tiny 90ms debounce
    // only while scrolling across categories, and defer prefetch so the visible posters win the pipe.
    LaunchedEffect(
        scopeAccountKey,
        uiState.section,
        uiState.vodSortOrder,
        activeCategoryId,
        uiState.catalogueGeneration,
    ) {
        val id = activeCategoryId ?: return@LaunchedEffect
        if (id == searchCategoryId) return@LaunchedEffect
        val alreadyLoaded = uiState.itemsByCategory.containsKey(id)
        val isInitialLoad = uiState.itemsByCategory.isEmpty()
        if (!alreadyLoaded && !isInitialLoad) delay(90L)
        onLoadCategory(id)
        delay(250L)
        val realIdx = realCategories.indexOfFirst { it.id == id }
        if (realIdx >= 0) {
            for (offset in 1..VOD_PREFETCH_LOOKAHEAD) {
                val next = realCategories.getOrNull(realIdx + offset) ?: break
                onPrefetchCategory(next.id)
            }
        }
    }

    val rawItems = if (isSearchSelected) {
        uiState.vodSearchResults
    } else {
        activeCategoryId?.let { uiState.itemsByCategory[it] }.orEmpty()
    }
    val items = remember(rawItems) { rawItems.distinctBy { it.cardId } }
    // Start at category selection, including the debounce. Count the first non-empty draw
    // once, even when poster enrichment or pagination changes the list afterwards.
    val gridTiming = if (com.nuvio.tv.BuildConfig.IS_DEBUG_BUILD && !isSearchSelected && activeCategoryId != null) {
        remember(scopeAccountKey, uiState.section, activeCategoryId, uiState.vodSortOrder, uiState.catalogueGeneration) {
            val started = System.nanoTime()
            val section = uiState.section
            val cached = rawItems.isNotEmpty()
            var reported = false
            Modifier.drawWithContent {
                drawContent()
                if (!reported) {
                    reported = true
                    val elapsed = (System.nanoTime() - started) / 1_000_000
                    android.util.Log.d("VodPerf", "grid section=$section cached=$cached drawMs=$elapsed")
                }
            }
        }
    } else Modifier
    val hasMore = !isSearchSelected && activeCategoryId?.let { uiState.hasMoreByCategory[it] == true } == true
    val knownTotalCount = if (isSearchSelected) items.size else activeCategoryId?.let { uiState.totalCountByCategory[it] }
    val searchLoadStatus = rememberEffectiveLoadStatus(uiState.vodSearchLoad)
    val loaded = if (isSearchSelected) {
        uiState.vodSearchQuery.isBlank() ||
            searchLoadStatus is LoadStatus.Loaded ||
            searchLoadStatus is LoadStatus.Empty
    } else {
        activeCategoryId != null && uiState.itemsByCategory.containsKey(activeCategoryId)
    }
    val rowStatus = if (isSearchSelected) {
        searchLoadStatus
    } else {
        rememberEffectiveLoadStatus(
            activeCategoryId?.let { uiState.rowLoads[it] } ?: LoadStatus.Idle,
        )
    }

    // Single stable state instances (not keyed on section/account) so remembered focus lambdas
    // like exitGridToCategories / enterGrid never mutate a stale MutableState after switching tabs.
    var inGrid by remember { mutableStateOf(returnCardId != null) }
    var showSortDialog by remember { mutableStateOf(false) }
    var showSearchDialog by remember { mutableStateOf(false) }
    var pendingCategoryFocus by remember { mutableStateOf(autoFocusCategories && returnCardId == null) }
    var pendingGridFocus by remember { mutableStateOf(false) }
    var pendingSortButtonFocus by remember { mutableStateOf(false) }
    var pendingSearchButtonFocus by remember { mutableStateOf(false) }
    var lastHandledSearchTriggerToken by remember { mutableIntStateOf(searchTriggerToken) }
    LaunchedEffect(searchTriggerToken) {
        if (searchTriggerToken == lastHandledSearchTriggerToken) return@LaunchedEffect
        lastHandledSearchTriggerToken = searchTriggerToken
        showSearchDialog = true
    }
    var lastScopeKey by remember { mutableStateOf(scopeAccountKey to uiState.section) }
    LaunchedEffect(scopeAccountKey, uiState.section) {
        val scopeKey = scopeAccountKey to uiState.section
        if (lastScopeKey != scopeKey) {
            lastScopeKey = scopeKey
            if (returnCardId == null) {
                inGrid = false
                pendingGridFocus = false
                pendingCategoryFocus = autoFocusCategories
            }
        }
    }
    // Ensure the playlist owning the active category is expanded whenever focus returns to the sidebar.
    LaunchedEffect(activeOwnerAccountId, inGrid, pendingCategoryFocus) {
        if (!inGrid && activeOwnerAccountId != null && activeOwnerAccountId !in effectiveExpandedIds) {
            initializedExpansion = true
            expandedAccountIds = effectiveExpandedIds + activeOwnerAccountId
        }
    }
    // Held as IntState without reading `.intValue` in this scope so D-pad focus moves inside the
    // grid NEVER recompose TiviMateVodBrowserContent, the category sidebar, or LazyVerticalGrid.
    val focusedItemIndexState = remember(scopeAccountKey, uiState.section, activeCategoryId, uiState.vodSortOrder) {
        mutableIntStateOf(0)
    }
    val focusedCardState = rememberSaveable(scopeAccountKey, uiState.section) {
        mutableStateOf<String?>(null)
    }
    var focusedCardId by focusedCardState
    var lastGridCategoryKey by rememberSaveable(scopeAccountKey, uiState.section) {
        mutableStateOf<String?>(null)
    }

    val categoryListState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val categoryFocusRequesters = remember(scopeAccountKey, uiState.section) {
        mutableMapOf<String, FocusRequester>()
    }
    val gridContainerFocus = remember { FocusRequester() }
    val firstGridItemFocus = remember { FocusRequester() }
    val focusedCardFocus = remember { FocusRequester() }
    val returnCardFocus = remember { FocusRequester() }
    val searchButtonFocus = remember { FocusRequester() }
    val sortButtonFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }

    LaunchedEffect(activeCategoryId, uiState.vodSortOrder) {
        val key = activeCategoryId?.let { "$it|${uiState.vodSortOrder.name}" } ?: return@LaunchedEffect
        val changed = lastGridCategoryKey != null && lastGridCategoryKey != key
        lastGridCategoryKey = key
        if (changed && returnCardId == null) {
            gridState.scrollToItem(0)
            focusedItemIndexState.intValue = 0
            focusedCardId = null
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val latestOnReturnFocusHandled by rememberUpdatedState(onReturnFocusHandled)
    val latestOnSidebarRestoreHandled by rememberUpdatedState(onSidebarRestoreHandled)
    val returnIndex = remember(items, returnCardId) {
        if (returnCardId == null) -1 else items.indexOfFirst { it.cardId == returnCardId }
    }
    LaunchedEffect(returnCardId, restoreReturnCard, returnIndex, loaded, rowStatus, lifecycle) {
        if (returnCardId == null || !restoreReturnCard || (!loaded && rowStatus !is LoadStatus.Failed)) {
            return@LaunchedEffect
        }
        lifecycle.currentStateFlow.first { it == Lifecycle.State.RESUMED }
        pendingCategoryFocus = false
        pendingGridFocus = false
        inGrid = true
        if (returnIndex >= 0) {
            focusedItemIndexState.intValue = returnIndex
            focusedCardId = returnCardId
        }
        // Let LazyVerticalGrid lay out its restored scroll position before deciding whether to scroll.
        withFrameNanos { }
        if (returnIndex >= 0 && gridState.layoutInfo.visibleItemsInfo.none { it.key == returnCardId }) {
            gridState.scrollToItem(returnIndex)
        }
        val requester = when {
            returnIndex > 0 -> returnCardFocus
            items.isNotEmpty() -> firstGridItemFocus
            rowStatus is LoadStatus.Failed -> retryFocus
            else -> null
        }
        if (requester != null) {
            repeat(15) {
                withFrameNanos { }
                if (requester.requestFocusOrFalse()) {
                    latestOnReturnFocusHandled()
                    return@LaunchedEffect
                }
            }
        }
        latestOnReturnFocusHandled()
    }

    var lastHandledSidebarRestoreToken by remember { mutableIntStateOf(sidebarRestoreToken) }
    LaunchedEffect(sidebarRestoreToken) {
        if (sidebarRestoreToken == lastHandledSidebarRestoreToken) return@LaunchedEffect
        lastHandledSidebarRestoreToken = sidebarRestoreToken
        if (inGrid) {
            pendingGridFocus = true
        } else {
            pendingCategoryFocus = true
        }
    }

    LaunchedEffect(pendingSortButtonFocus, showSortDialog) {
        if (!pendingSortButtonFocus || showSortDialog) return@LaunchedEffect
        withFrameNanos { }
        if (sortButtonFocus.requestFocusOrFalse()) {
            pendingSortButtonFocus = false
        }
    }

    LaunchedEffect(pendingSearchButtonFocus, showSearchDialog) {
        if (!pendingSearchButtonFocus || showSearchDialog) return@LaunchedEffect
        withFrameNanos { }
        val target = if (showInlineSortChip) searchButtonFocus else externalSearchFocusRequester
        if (target?.requestFocusOrFalse() == true) {
            pendingSearchButtonFocus = false
        } else {
            pendingSearchButtonFocus = false
            pendingCategoryFocus = true
        }
    }

    LaunchedEffect(pendingCategoryFocus, inGrid, activeCategoryId, sidebarEntries.size, sidebarRestoreToken) {
        if (!pendingCategoryFocus || inGrid || sidebarEntries.isEmpty()) return@LaunchedEffect
        val targetIndex = activeSidebarIndex.coerceIn(0, sidebarEntries.lastIndex)
        withFrameNanos { }
        if (categoryListState.layoutInfo.visibleItemsInfo.none { it.index == targetIndex }) {
            categoryListState.scrollToItem(targetIndex)
        }
        val firstKey = sidebarEntries.firstOrNull()?.key
        for (attempt in 0 until 12) {
            withFrameNanos { }
            val primaryTarget = activeCategoryId?.let { categoryFocusRequesters[it] }
            val fallbackTarget = firstKey?.let { categoryFocusRequesters[it] }
            val landed = (primaryTarget != null && primaryTarget.requestFocusOrFalse()) ||
                (fallbackTarget != null && fallbackTarget.requestFocusOrFalse())
            if (landed) break
        }
        pendingCategoryFocus = false
        latestOnSidebarRestoreHandled()
    }

    fun requestActiveGridCardFocus(): Boolean {
        val targetCardId = focusedCardId
        val targetIndex = targetCardId?.let { id -> items.indexOfFirst { it.cardId == id } } ?: -1
        return when {
            targetIndex > 0 && focusedCardFocus.requestFocusOrFalse() -> true
            items.isNotEmpty() -> firstGridItemFocus.requestFocusOrFalse() || gridContainerFocus.requestFocusOrFalse()
            rowStatus is LoadStatus.Failed -> retryFocus.requestFocusOrFalse()
            else -> false
        }
    }

    LaunchedEffect(pendingGridFocus, inGrid, items.size, loaded, rowStatus, sidebarRestoreToken) {
        if (!pendingGridFocus) return@LaunchedEffect
        if (!loaded && rowStatus !is LoadStatus.Failed) return@LaunchedEffect
        val targetCardId = focusedCardId
        val targetIndex = targetCardId?.let { id -> items.indexOfFirst { it.cardId == id } } ?: -1
        withFrameNanos { }
        if (targetIndex >= 0 && gridState.layoutInfo.visibleItemsInfo.none { it.key == targetCardId }) {
            gridState.scrollToItem(targetIndex)
        } else if (targetIndex < 0 && items.isNotEmpty() && gridState.layoutInfo.visibleItemsInfo.none { it.index == 0 }) {
            gridState.scrollToItem(0)
        }
        var landed = false
        for (attempt in 0 until 12) {
            withFrameNanos { }
            landed = requestActiveGridCardFocus()
            if (landed) break
        }
        if (landed && !inGrid) {
            inGrid = true
        }
        pendingGridFocus = false
        latestOnSidebarRestoreHandled()
    }

    val latestIsSearchSelected by rememberUpdatedState(isSearchSelected)
    val latestFirstRealCategoryId by rememberUpdatedState(realCategories.firstOrNull()?.id)
    val latestOnClearVodSearch by rememberUpdatedState(onClearVodSearch)
    val exitGridToCategories = remember {
        {
            pendingGridFocus = false
            inGrid = false
            if (latestIsSearchSelected) {
                selectedCategoryId = latestFirstRealCategoryId
                latestOnClearVodSearch()
            }
            pendingCategoryFocus = true
        }
    }

    val latestLoaded by rememberUpdatedState(loaded)
    val latestRowStatus by rememberUpdatedState(rowStatus)
    val latestRequestActiveGridCardFocus by rememberUpdatedState(::requestActiveGridCardFocus)
    val enterGrid = remember {
        {
            pendingCategoryFocus = false
            if (latestLoaded || latestRowStatus is LoadStatus.Failed) {
                // Move focus into the grid BEFORE collapsing the category column: removing a
                // currently-focused VodCategoryRow from composition causes Compose to bounce focus
                // back up to the first focusable node in the window (the top "Live TV" tab).
                if (latestRequestActiveGridCardFocus()) {
                    inGrid = true
                    pendingGridFocus = false
                } else {
                    pendingGridFocus = true
                }
            } else {
                pendingGridFocus = true
            }
        }
    }

    BackHandler(enabled = inGrid) { exitGridToCategories() }

    val latestOnFocusVodItem by rememberUpdatedState(onFocusVodItem)
    LaunchedEffect(items, inGrid, scopeAccountKey, uiState.section) {
        snapshotFlow {
            items.getOrNull(focusedItemIndexState.intValue) ?: items.firstOrNull()
        }
            .distinctUntilChangedBy { it?.cardId }
            .collect { item ->
                latestOnFocusVodItem(item, inGrid)
            }
    }

    val columns = if (inGrid) VOD_GRID_COLS_FULL else VOD_GRID_COLS_SPLIT
    val heroHeight = if (showAccountHeader) 224.dp else 208.dp

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(TiviMateStyle.Background),
    ) {
        // Left Category Column — TiviMate-style, instant collapse to 0dp when browsing the grid.
        if (!inGrid) {
            Column(
                modifier = Modifier
                    .width(VOD_CATEGORY_COL_WIDTH)
                    .fillMaxHeight()
                    .background(TiviMateStyle.PanelBackground),
            ) {
                if (showAccountHeader) {
                    VodPlaylistHeader(
                        accountName = accountName,
                        section = uiState.section,
                        onClick = onOpenAccountPicker,
                    )
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(TiviMateStyle.Divider),
                    )
                }
                val activeCategoryFocus = activeCategoryId?.let {
                    categoryFocusRequesters.getOrPut(it) { FocusRequester() }
                } ?: FocusRequester.Default
                LazyColumn(
                    state = categoryListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(categoryListFocusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
                        .focusRestorer(activeCategoryFocus),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    itemsIndexed(sidebarEntries, key = { _, entry -> entry.key }) { index, entry ->
                        val requester = remember(entry.key) {
                            categoryFocusRequesters.getOrPut(entry.key) { FocusRequester() }
                        }
                        when (entry) {
                            is VodSidebarEntry.PlaylistHeader -> {
                                val toggleExpand = {
                                    val base = effectiveExpandedIds
                                    initializedExpansion = true
                                    expandedAccountIds = if (entry.accountId in base) {
                                        base - entry.accountId
                                    } else {
                                        base + entry.accountId
                                    }
                                }
                                VodPlaylistSectionHeader(
                                    name = entry.name,
                                    categoryCount = entry.categoryCount,
                                    expanded = entry.expanded,
                                    hasSelectedChild = entry.accountId == activeOwnerAccountId,
                                    focusRequester = requester,
                                    upFocusRequester = if (index == 0 && !showAccountHeader) topUpFocusRequester else null,
                                    topSpacing = index > 0,
                                    onToggle = toggleExpand,
                                    onMoveRight = {
                                        if (!entry.expanded) {
                                            toggleExpand()
                                        } else {
                                            enterGrid()
                                        }
                                    },
                                )
                            }
                            is VodSidebarEntry.CategoryItem -> {
                                val category = entry.category
                                VodCategoryRow(
                                    label = category.name,
                                    selected = category.id == activeCategoryId,
                                    focusRequester = requester,
                                    upFocusRequester = if (index == 0 && !showAccountHeader) topUpFocusRequester else null,
                                    leadingIcon = null,
                                    indented = entry.indented,
                                    onFocused = {
                                        if (returnCardId == null &&
                                            !suppressFocusSideEffects &&
                                            (!pendingCategoryFocus || category.id == activeCategoryId)
                                        ) {
                                            if (selectedCategoryId == searchCategoryId) {
                                                onClearVodSearch()
                                            }
                                            if (selectedCategoryId != category.id) {
                                                pendingGridFocus = false
                                            }
                                            selectedCategoryId = category.id
                                        }
                                    },
                                    onClick = null,
                                    onEnterGrid = {
                                        val switchingCategory = selectedCategoryId != category.id
                                        if (selectedCategoryId == searchCategoryId) {
                                            onClearVodSearch()
                                        }
                                        selectedCategoryId = category.id
                                        if (switchingCategory) {
                                            pendingCategoryFocus = false
                                            pendingGridFocus = true
                                        } else {
                                            enterGrid()
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
            Box(
                Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(TiviMateStyle.Divider),
            )
        }

        // Right Content Area: Home-screen-style Hero Banner (backdrop, logo, meta, ratings, synopsis)
        // + compact category strip + dense fast poster grid.
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        ) {
            VodHeroBanner(
                items = items,
                focusedIndexState = focusedItemIndexState,
                heroPreviewFlow = heroPreviewFlow,
                isSeriesSection = isSeriesSection,
                categoryName = activeCategoryName,
                showImdbRatings = uiState.showImdbRatings,
                mdbListShowOnHero = uiState.mdbListShowOnHero,
                mdbListRatingOrder = uiState.mdbListRatingOrder,
                sortOrder = uiState.vodSortOrder,
                searchQuery = uiState.vodSearchQuery,
                showInlineActions = showInlineSortChip,
                allowDescriptionScroll = !showSearchDialog && !showSortDialog && !suppressFocusSideEffects,
                searchButtonFocusRequester = searchButtonFocus,
                sortButtonFocusRequester = sortButtonFocus,
                topUpFocusRequester = topUpFocusRequester,
                onOpenSearch = { showSearchDialog = true },
                onOpenSortPicker = { showSortDialog = true },
                onActionMoveDown = enterGrid,
                onActionMoveLeft = exitGridToCategories,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(heroHeight),
            )

            VodCategoryStrip(
                accountName = activeOwnerAccountName ?: accountName,
                categoryName = activeCategoryName,
                items = items,
                isSearchSelected = isSearchSelected,
                accountNamesById = accountNamesById,
                focusedIndexState = focusedItemIndexState,
                loadedCount = items.size,
                knownTotalCount = knownTotalCount,
                hasMore = hasMore,
                inGrid = inGrid,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(top = 2.dp, bottom = 6.dp),
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
            ) {
                when {
                    !loaded && rowStatus is LoadStatus.Failed -> {
                        VodFailedCategoryBox(
                            focusRequester = retryFocus,
                            onRetry = {
                                if (isSearchSelected && uiState.vodSearchQuery.isNotBlank()) {
                                    onSearchVod(uiState.vodSearchQuery)
                                } else {
                                    activeCategoryId?.let(onRetryCategory)
                                }
                            },
                            onLeft = exitGridToCategories,
                        )
                    }
                    !loaded -> {
                        VodGridSkeleton(columns = columns)
                    }
                    items.isEmpty() -> {
                        EmptyScreenState(
                            title = if (isSearchSelected) {
                                if (uiState.vodSearchQuery.isBlank()) {
                                    stringResource(if (isSeriesSection) R.string.iptv_vod_search_series else R.string.iptv_vod_search_movies)
                                } else {
                                    stringResource(R.string.iptv_vod_search_no_match, uiState.vodSearchQuery)
                                }
                            } else {
                                stringResource(R.string.iptv_hub_empty_title)
                            },
                            subtitle = if (isSearchSelected) {
                                stringResource(R.string.iptv_vod_search_hint)
                            } else {
                                stringResource(R.string.iptv_hub_empty_subtitle)
                            },
                            height = 240.dp,
                        )
                    }
                    else -> {
                        // The fallback changes only when focus moves to/from the first card.
                        // Validate by ID because ratings can reorder the grid asynchronously.
                        val activeGridRestoreFocus by remember(
                            items, returnCardId, returnIndex, focusedCardState, focusedItemIndexState
                        ) {
                            derivedStateOf {
                                val id = focusedCardState.value
                                val index = focusedItemIndexState.intValue
                                when {
                                    returnCardId != null && returnIndex > 0 -> returnCardFocus
                                    id == null || items.firstOrNull()?.cardId == id -> firstGridItemFocus
                                    items.getOrNull(index)?.cardId == id -> focusedCardFocus
                                    items.any { it.cardId == id } -> focusedCardFocus
                                    else -> firstGridItemFocus
                                }
                            }
                        }
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(columns),
                            state = gridState,
                            modifier = Modifier
                                .fillMaxSize()
                                .then(gridTiming)
                                .focusRequester(gridContainerFocus)
                                .then(
                                    if (inGrid) {
                                        categoryListFocusRequester?.let { Modifier.focusRequester(it) } ?: Modifier
                                    } else {
                                        Modifier
                                    },
                                )
                                .onFocusChanged {
                                    if (it.hasFocus && !inGrid && !pendingCategoryFocus && !suppressFocusSideEffects) {
                                        inGrid = true
                                    }
                                }
                                .focusRestorer(activeGridRestoreFocus),
                            contentPadding = PaddingValues(top = 2.dp, bottom = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            gridItemsIndexed(items, key = { _, item -> item.cardId }) { index, item ->
                                if (hasMore && index >= items.lastIndex - VOD_LOAD_MORE_THRESHOLD) {
                                    LaunchedEffect(activeCategoryId, items.size) {
                                        onLoadMoreCategory(activeCategoryId)
                                    }
                                }
                                val rowZeroUpTarget = when {
                                    index >= columns -> null
                                    showInlineSortChip -> if (index >= (columns - 2).coerceAtLeast(1)) sortButtonFocus else searchButtonFocus
                                    externalSortFocusRequester != null && index >= (columns - 1).coerceAtLeast(1) -> externalSortFocusRequester
                                    externalSearchFocusRequester != null && index >= (columns - 3).coerceAtLeast(1) -> externalSearchFocusRequester
                                    else -> topUpFocusRequester
                                }
                                val cardId = item.cardId
                                val isRestoreTarget by remember(cardId, focusedCardState) {
                                    derivedStateOf { cardId == focusedCardState.value }
                                }
                                TiviMateVodPosterCard(
                                    item = item,
                                    showLabel = uiState.posterLabelsEnabled,
                                    showRating = uiState.showImdbRatings,
                                    posterRatingSource = uiState.posterRatingSource,
                                    focusRequester = when {
                                        index == 0 -> firstGridItemFocus
                                        item.cardId == returnCardId -> returnCardFocus
                                        isRestoreTarget -> focusedCardFocus
                                        else -> null
                                    },
                                    upFocusRequester = rowZeroUpTarget,
                                    isFirstColumn = index % columns == 0,
                                    onFocused = {
                                        focusedItemIndexState.intValue = index
                                        focusedCardId = item.cardId
                                    },
                                    onExitLeft = exitGridToCategories,
                                    onClick = { onActivate(item) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSearchDialog) {
        VodSearchDialog(
            isSeriesSection = isSeriesSection,
            initialQuery = uiState.vodSearchQuery,
            onSearch = { q ->
                showSearchDialog = false
                val trimmed = q.trim()
                if (trimmed.isBlank()) {
                    onClearVodSearch()
                    if (selectedCategoryId == searchCategoryId) {
                        selectedCategoryId = realCategories.firstOrNull()?.id
                    }
                    inGrid = false
                    pendingCategoryFocus = true
                } else {
                    selectedCategoryId = searchCategoryId
                    focusedCardId = null
                    focusedItemIndexState.intValue = 0
                    onSearchVod(trimmed)
                    pendingCategoryFocus = false
                    pendingGridFocus = true
                }
            },
            onClear = {
                showSearchDialog = false
                onClearVodSearch()
                if (selectedCategoryId == searchCategoryId) {
                    selectedCategoryId = realCategories.firstOrNull()?.id
                }
                inGrid = false
                pendingCategoryFocus = true
            },
            onDismiss = {
                showSearchDialog = false
                if (inGrid) {
                    pendingSearchButtonFocus = true
                } else {
                    pendingCategoryFocus = true
                }
            },
        )
    }

    if (showSortDialog) {
        VodSortDialog(
            currentOrder = uiState.vodSortOrder,
            onSelect = { selected ->
                onSelectSortOrder(selected)
                showSortDialog = false
                pendingSortButtonFocus = true
            },
            onDismiss = {
                showSortDialog = false
                pendingSortButtonFocus = true
            },
        )
    }
}

@Composable
private fun VodPlaylistHeader(
    accountName: String,
    section: XtreamSection,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val sectionIcon = if (section == XtreamSection.SERIES) Icons.Default.Tv else Icons.Default.Movie
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .clip(TiviMateStyle.ShapeSm)
            .background(if (focused) TiviMateStyle.FocusSurface else TiviMateStyle.HeaderBackground)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = sectionIcon,
            contentDescription = null,
            tint = if (focused) TiviMateStyle.FocusContent else TiviMateStyle.Accent,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = accountName,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (focused) TiviMateStyle.FocusContent else TiviMateStyle.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.Default.ArrowDropDown,
            contentDescription = null,
            tint = if (focused) TiviMateStyle.FocusContent else TiviMateStyle.TextSecondary,
            modifier = Modifier.size(18.dp),
        )
    }
}

private sealed interface VodSidebarEntry {
    val key: String

    data class PlaylistHeader(
        val accountId: String,
        val name: String,
        val categoryCount: Int,
        val expanded: Boolean,
    ) : VodSidebarEntry {
        override val key: String get() = "hdr:$accountId"
    }

    data class CategoryItem(
        val category: XtreamCategory,
        val accountId: String?,
        val indented: Boolean,
    ) : VodSidebarEntry {
        override val key: String get() = category.id
    }
}

@Composable
private fun VodPlaylistSectionHeader(
    name: String,
    categoryCount: Int,
    expanded: Boolean,
    hasSelectedChild: Boolean,
    focusRequester: FocusRequester,
    upFocusRequester: FocusRequester?,
    topSpacing: Boolean,
    onToggle: () -> Unit,
    onMoveRight: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val latestOnMoveRight by rememberUpdatedState(onMoveRight)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (topSpacing) 6.dp else 0.dp)
            .height(34.dp)
            .clip(TiviMateStyle.ShapeSm)
            .background(
                when {
                    focused -> TiviMateStyle.FocusSurface
                    hasSelectedChild -> TiviMateStyle.HeaderBackground
                    else -> TiviMateStyle.HeaderBackground.copy(alpha = 0.65f)
                },
            )
            .focusRequester(focusRequester)
            .then(
                upFocusRequester?.let { req ->
                    Modifier.focusProperties { up = req }
                } ?: Modifier,
            )
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                if (event.key == Key.DirectionRight) {
                    if (event.type == KeyEventType.KeyDown) latestOnMoveRight()
                    true
                } else {
                    false
                }
            }
            .clickable(onClick = onToggle)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = if (expanded) Icons.Default.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = if (focused) TiviMateStyle.FocusContent else TiviMateStyle.Accent,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = name,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = when {
                focused -> TiviMateStyle.FocusContent
                hasSelectedChild -> TiviMateStyle.TextPrimary
                else -> TiviMateStyle.Accent
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = categoryCount.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = if (focused) TiviMateStyle.FocusContent else TiviMateStyle.TextMuted,
            maxLines = 1,
        )
    }
}

@Composable
private fun VodCategoryRow(
    label: String,
    selected: Boolean,
    focusRequester: FocusRequester,
    upFocusRequester: FocusRequester?,
    leadingIcon: ImageVector? = null,
    indented: Boolean = false,
    onFocused: () -> Unit,
    onClick: (() -> Unit)? = null,
    onEnterGrid: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val latestOnFocused by rememberUpdatedState(onFocused)
    val latestOnEnterGrid by rememberUpdatedState(onEnterGrid)
    LaunchedEffect(focused) { if (focused) latestOnFocused() }
    val contentColor = when {
        focused -> TiviMateStyle.FocusContent
        selected -> TiviMateStyle.TextPrimary
        else -> TiviMateStyle.TextSecondary
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(TiviMateStyle.ShapeSm)
            .background(
                when {
                    focused -> TiviMateStyle.FocusSurface
                    selected -> TiviMateStyle.SelectedSurface
                    else -> Color.Transparent
                },
            )
            .focusRequester(focusRequester)
            .then(
                upFocusRequester?.let { req ->
                    Modifier.focusProperties { up = req }
                } ?: Modifier,
            )
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                if (event.key == Key.DirectionRight) {
                    if (event.type == KeyEventType.KeyDown) latestOnEnterGrid()
                    true
                } else {
                    false
                }
            }
            .clickable { (onClick ?: latestOnEnterGrid)() }
            .padding(start = if (indented) 18.dp else 10.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = if (focused) TiviMateStyle.FocusContent else TiviMateStyle.Accent,
                modifier = Modifier.size(15.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontSize = 13.sp,
            fontWeight = if (focused || selected) FontWeight.SemiBold else FontWeight.Normal,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Home-screen-parity hero banner for IPTV Movies & Series:
 *  - Seamless top-right backdrop using the exact Home-screen horizontal + bottom gradient fade into
 *    the background, proportioned to 16:9 (reduced width) so the full scene stays recognizable.
 *  - Compact top-right Search & Sort chips overlaid on the top-right corner in split-sidebar mode.
 *  - Left info column: TMDB logo (or crisp title fallback), primary metadata (Type • Genre • Runtime • Year),
 *    secondary badges (Age rating | Status pill, Language, IMDb / MDBList ratings), and 3-line synopsis.
 */
@Composable
private fun VodHeroBanner(
    items: List<XtreamHubItem>,
    focusedIndexState: IntState,
    heroPreviewFlow: StateFlow<VodHeroPreview?>,
    isSeriesSection: Boolean,
    categoryName: String,
    showImdbRatings: Boolean,
    mdbListShowOnHero: Boolean,
    mdbListRatingOrder: List<String>,
    sortOrder: VodSortOrder,
    searchQuery: String,
    showInlineActions: Boolean,
    allowDescriptionScroll: Boolean,
    searchButtonFocusRequester: FocusRequester,
    sortButtonFocusRequester: FocusRequester,
    topUpFocusRequester: FocusRequester?,
    onOpenSearch: () -> Unit,
    onOpenSortPicker: () -> Unit,
    onActionMoveDown: () -> Unit,
    onActionMoveLeft: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val bgColor = TiviMateStyle.Background
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val scrollDescription = allowDescriptionScroll && lifecycleState.isAtLeast(Lifecycle.State.RESUMED)

    val item = items.getOrNull(focusedIndexState.intValue) ?: items.firstOrNull()
    val rawPreview by heroPreviewFlow.collectAsStateWithLifecycle()
    val preview = rawPreview?.takeIf { it.cardId == item?.cardId }

    val isSeries = preview?.isSeries ?: item?.detailType.equals("series", ignoreCase = true) || isSeriesSection
    val displayTitle = preview?.title?.takeIf { it.isNotBlank() } ?: item?.name ?: categoryName
    val logoUrl = preview?.logo
    val description = preview?.description?.takeIf { it.isNotBlank() }

    // Hold the last backdrop while a new card is still waiting on its short focus debounce so
    // scrolling across posters never flickers black; clear only when enrichment finishes without art.
    var displayedBackdrop by remember { mutableStateOf<String?>(null) }
    var lastBackdropCacheKey by remember { mutableStateOf<MemoryCache.Key?>(null) }
    val candidateBackdrop = preview?.backdrop
    if (candidateBackdrop != null) {
        if (displayedBackdrop != candidateBackdrop) displayedBackdrop = candidateBackdrop
    } else if (preview?.enriched == true || item == null) {
        if (displayedBackdrop != null) {
            displayedBackdrop = null
            lastBackdropCacheKey = null
        }
    }

    val backdropWidthPx = remember(density) { with(density) { 420.dp.roundToPx() }.coerceAtLeast(1) }
    val backdropHeightPx = remember(density) { with(density) { 236.dp.roundToPx() }.coerceAtLeast(1) }
    val backdropRequest = remember(context, displayedBackdrop, backdropWidthPx, backdropHeightPx) {
        displayedBackdrop?.let { rawUrl ->
            val (optimizedUrl, fallbackUrl) = optimizeTmdbBackdropUrl(rawUrl)
            val cacheKeyStr = "vod_hero_bg_${optimizedUrl}_${backdropWidthPx}x${backdropHeightPx}"
            ImageRequest.Builder(context)
                .data(optimizedUrl)
                .size(backdropWidthPx, backdropHeightPx)
                .memoryCacheKey(cacheKeyStr)
                .apply {
                    lastBackdropCacheKey?.let { placeholderMemoryCacheKey(it) }
                    if (fallbackUrl != null) {
                        memoryCacheKeyExtras(mapOf(CustomPosterFallbackInterceptor.FALLBACK_URL_KEY to fallbackUrl))
                    }
                }
                .crossfade(false)
                .build()
                .also { lastBackdropCacheKey = MemoryCache.Key(cacheKeyStr) }
        }
    }

    val logoMaxWidthPx = remember(density) { with(density) { 210.dp.roundToPx() }.coerceAtLeast(1) }
    val logoHeightPx = remember(density) { with(density) { 58.dp.roundToPx() }.coerceAtLeast(1) }
    val logoRequest = remember(context, logoUrl, logoMaxWidthPx, logoHeightPx) {
        logoUrl?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .memoryCacheKey("vod_hero_logo_${url}_${logoMaxWidthPx}x${logoHeightPx}")
                .crossfade(false)
                .size(logoMaxWidthPx, logoHeightPx)
                .build()
        }
    }

    val contentTypeLabel = stringResource(if (isSeries) R.string.type_series else R.string.type_movie)
    val primaryGenre = remember(preview?.genres, context) {
        preview?.genres?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { localizedGenreLabel(context, it) }
    }
    val leadingMetaText = remember(contentTypeLabel, primaryGenre, item) {
        if (item == null) {
            ""
        } else {
            buildList {
                add(contentTypeLabel)
                primaryGenre?.let(::add)
            }.joinToString(separator = " • ")
        }
    }
    val runtimeText = preview?.runtimeText
    val yearText = preview?.yearText

    val strStatusEnded = stringResource(if (isSeries) R.string.series_status_ended else R.string.movie_status_ended)
    val strStatusContinuing = stringResource(if (isSeries) R.string.series_status_continuing else R.string.movie_status_continuing)
    val strStatusCurrent = stringResource(if (isSeries) R.string.series_status_current else R.string.movie_status_current)
    val strStatusCancelled = stringResource(if (isSeries) R.string.series_status_cancelled else R.string.movie_status_cancelled)
    val strStatusReleased = stringResource(if (isSeries) R.string.series_status_released else R.string.movie_status_released)
    val strStatusPlanned = stringResource(if (isSeries) R.string.series_status_planned else R.string.movie_status_planned)
    val strStatusRumored = stringResource(if (isSeries) R.string.series_status_rumored else R.string.movie_status_rumored)
    val strStatusInProduction = stringResource(if (isSeries) R.string.series_status_in_production else R.string.movie_status_in_production)
    val strStatusPostProduction = stringResource(if (isSeries) R.string.series_status_post_production else R.string.movie_status_post_production)

    val ageRatingBadge = preview?.ageRatingText?.trim()?.takeIf { it.isNotBlank() }
    val statusBadge = remember(
        preview?.statusText,
        strStatusEnded, strStatusContinuing, strStatusCurrent, strStatusCancelled,
        strStatusReleased, strStatusPlanned, strStatusRumored, strStatusInProduction, strStatusPostProduction,
    ) {
        when (preview?.statusText?.trim()?.lowercase(Locale.ROOT)) {
            "ended" -> strStatusEnded.uppercase()
            "continuing", "returning series" -> strStatusContinuing.uppercase()
            "current" -> strStatusCurrent.uppercase()
            "cancelled", "canceled" -> strStatusCancelled.uppercase()
            "released" -> strStatusReleased.uppercase()
            "planned" -> strStatusPlanned.uppercase()
            "rumored" -> strStatusRumored.uppercase()
            "in production" -> strStatusInProduction.uppercase()
            "post production" -> strStatusPostProduction.uppercase()
            else -> preview?.statusText?.trim()?.takeIf { it.isNotBlank() }?.uppercase()
        }
    }
    val languageBadge = preview?.languageText?.trim()?.takeIf { it.isNotBlank() }
    val effectiveImdb = preview?.imdbRating ?: item?.imdbRating
    val imdbText = remember(effectiveImdb) {
        effectiveImdb?.takeIf { it > 0f }?.let { String.format(Locale.getDefault(), "%.1f", it) }
    }
    val mdbRatings = preview?.mdbListRatings
    val hasMdbListRatings = mdbListShowOnHero && mdbRatings != null && !mdbRatings.isEmpty()
    val showStandaloneImdb = !hasMdbListRatings && showImdbRatings && imdbText != null
    val hasSecondaryRow = ageRatingBadge != null || statusBadge != null || languageBadge != null ||
        hasMdbListRatings || showStandaloneImdb

    val labelMedium = MaterialTheme.typography.labelMedium
    val bodyMedium = MaterialTheme.typography.bodyMedium
    val metaSpacing = NuvioTheme.spacing.sm

    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    BoxWithConstraints(modifier = modifier.background(bgColor)) {
        val horizontalPadding = 24.dp
        val backdropWidth = minOf(maxWidth * 0.56f, maxHeight * (16f / 9f))
        val leftColumnMaxWidth = (maxWidth * 0.56f).coerceIn(260.dp, 540.dp)

        // Seamless Home-style top-right backdrop sized to a natural 16:9 footprint so the full
        // scene stays recognizable while fading smoothly into the background on the left & bottom.
        // Uses a single AsyncImage + placeholderMemoryCacheKey (no double-composable Crossfade).
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .width(backdropWidth)
                .fillMaxHeight(),
        ) {
            if (backdropRequest != null) {
                AsyncImage(
                    model = backdropRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            // Home-screen gradient layer: soft left feather + bottom melt into bgColor.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val horizontalFadeEndX = size.width * 0.42f
                        val horizontalStops = arrayOf(
                            0.0f to bgColor,
                            0.22f to bgColor.copy(alpha = 0.86f),
                            0.46f to bgColor.copy(alpha = 0.56f),
                            0.76f to bgColor.copy(alpha = 0.16f),
                            1.0f to Color.Transparent,
                        )
                        val horizontalGradient = if (isRtl) {
                            Brush.horizontalGradient(
                                colorStops = horizontalStops,
                                startX = size.width,
                                endX = size.width - horizontalFadeEndX,
                            )
                        } else {
                            Brush.horizontalGradient(
                                colorStops = horizontalStops,
                                startX = 0f,
                                endX = horizontalFadeEndX,
                            )
                        }

                        val bottomStripStartY = size.height * 0.78f
                        val verticalGradient = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Transparent,
                                0.40f to bgColor.copy(alpha = 0.25f),
                                0.75f to bgColor.copy(alpha = 0.65f),
                                1.0f to bgColor,
                            ),
                            startY = bottomStripStartY,
                            endY = size.height,
                        )

                        onDrawBehind {
                            val rectLeft = if (isRtl) size.width - horizontalFadeEndX else 0f
                            drawRect(
                                brush = horizontalGradient,
                                topLeft = Offset(rectLeft, 0f),
                                size = Size(horizontalFadeEndX, size.height),
                            )
                            drawRect(
                                brush = verticalGradient,
                                topLeft = Offset(0f, bottomStripStartY),
                                size = Size(size.width, size.height - bottomStripStartY),
                            )
                        }
                    },
            )
        }

        // Left-aligned Home-style hero info stack.
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .widthIn(max = leftColumnMaxWidth)
                .padding(start = horizontalPadding, top = 10.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            var logoLoadFailed by remember(logoUrl) { mutableStateOf(false) }
            val showLogo = !logoUrl.isNullOrBlank() && !logoLoadFailed && logoRequest != null
            if (showLogo) {
                AsyncImage(
                    model = logoRequest,
                    contentDescription = displayTitle,
                    onError = { logoLoadFailed = true },
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart,
                    modifier = Modifier
                        .height(54.dp)
                        .widthIn(min = 90.dp, max = 210.dp)
                        .fillMaxWidth(),
                )
            } else if (displayTitle.isNotBlank()) {
                Text(
                    text = displayTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    fontSize = 23.sp,
                    lineHeight = 27.sp,
                    fontWeight = FontWeight.Bold,
                    color = NuvioTheme.colors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Primary metadata: Film • Aventure • 2h 52m • 2026
            if (leadingMetaText.isNotBlank() || !runtimeText.isNullOrBlank() || !yearText.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metaSpacing),
                ) {
                    if (leadingMetaText.isNotBlank()) {
                        Text(
                            text = leadingMetaText,
                            style = labelMedium,
                            color = NuvioTheme.colors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    if (!runtimeText.isNullOrBlank()) {
                        if (leadingMetaText.isNotBlank()) VodHeroMetaDivider()
                        Text(
                            text = runtimeText,
                            style = labelMedium,
                            color = NuvioTheme.colors.TextSecondary,
                            maxLines = 1,
                        )
                    }
                    if (!yearText.isNullOrBlank()) {
                        if (leadingMetaText.isNotBlank() || !runtimeText.isNullOrBlank()) VodHeroMetaDivider()
                        Text(
                            text = yearText,
                            style = labelMedium,
                            color = NuvioTheme.colors.TextSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }

            // Secondary badges & ratings: [12 | SORTI] • EN • [IMDb 8,4] [Letterboxd 4,3] [TMDB 80,0]
            if (hasSecondaryRow) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(metaSpacing),
                ) {
                    val hasPill = ageRatingBadge != null || statusBadge != null
                    if (ageRatingBadge != null && statusBadge != null) {
                        VodHeroCombinedMetaBadge(
                            leftText = ageRatingBadge,
                            rightText = statusBadge,
                            textStyle = labelMedium,
                            contentColor = NuvioTheme.colors.TextPrimary,
                        )
                    } else {
                        ageRatingBadge?.let { badge ->
                            VodHeroMetaBadge(
                                text = badge,
                                textStyle = labelMedium,
                                contentColor = NuvioTheme.colors.TextPrimary,
                            )
                        }
                        statusBadge?.let { badge ->
                            VodHeroMetaBadge(
                                text = badge,
                                textStyle = labelMedium,
                                contentColor = NuvioTheme.colors.TextPrimary,
                            )
                        }
                    }

                    if (languageBadge != null) {
                        if (hasPill) VodHeroMetaDivider()
                        Text(
                            text = languageBadge,
                            style = labelMedium,
                            color = NuvioTheme.colors.TextTertiary,
                            maxLines = 1,
                        )
                    }

                    if (hasMdbListRatings) {
                        if (hasPill || languageBadge != null) VodHeroMetaDivider()
                        MDBListRatingsRow(
                            ratings = mdbRatings,
                            maxItems = 3,
                            order = mdbListRatingOrder,
                        )
                    } else if (showStandaloneImdb) {
                        if (hasPill || languageBadge != null) VodHeroMetaDivider()
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs),
                        ) {
                            ImdbRatingSourceLabel(
                                logoModifier = Modifier.size(NuvioTheme.spacing.xl),
                                textStyle = labelMedium,
                                textColor = NuvioTheme.colors.TextSecondary,
                            )
                            Text(
                                text = imdbText,
                                style = labelMedium,
                                color = NuvioTheme.colors.TextSecondary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // Synopsis / Résumé (3 lines visible; gently scrolls vertically if longer after a pause).
            if (description != null) {
                val descriptionStyle = remember(bodyMedium, description) {
                    bodyMedium.copy(
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        textDirection = description.contentTextDirection(),
                    )
                }
                FocusScrollingText(
                    text = description,
                    focused = scrollDescription,
                    style = descriptionStyle,
                    maxLines = 3,
                    color = NuvioTheme.colors.TextPrimary.copy(alpha = 0.92f),
                    startDelayMillis = 3500L,
                )
            }
        }

        // Top-right Search & Sort chips overlaid on the hero only in split-sidebar mode
        // (unified IPTV header hosts them next to the playlist picker instead).
        if (showInlineActions) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 10.dp, end = horizontalPadding),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                VodSearchChip(
                    query = searchQuery,
                    focusRequester = searchButtonFocusRequester,
                    upFocusRequester = topUpFocusRequester,
                    rightFocusRequester = sortButtonFocusRequester,
                    onMoveDown = onActionMoveDown,
                    onMoveLeft = onActionMoveLeft,
                    onClick = onOpenSearch,
                )
                VodSortChip(
                    sortOrder = sortOrder,
                    focusRequester = sortButtonFocusRequester,
                    upFocusRequester = topUpFocusRequester,
                    leftFocusRequester = searchButtonFocusRequester,
                    onMoveDown = onActionMoveDown,
                    onMoveLeft = { runCatching { searchButtonFocusRequester.requestFocus() } },
                    onClick = onOpenSortPicker,
                )
            }
        }
    }
}

@Composable
private fun VodSearchChip(
    query: String,
    focusRequester: FocusRequester,
    upFocusRequester: FocusRequester?,
    rightFocusRequester: FocusRequester?,
    onMoveDown: () -> Unit,
    onMoveLeft: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val latestOnMoveDown by rememberUpdatedState(onMoveDown)
    val latestOnMoveLeft by rememberUpdatedState(onMoveLeft)
    val hasQuery = query.isNotBlank()
    val label = if (hasQuery) query else stringResource(R.string.nav_search)

    Row(
        modifier = modifier
            .height(30.dp)
            .clip(TiviMateStyle.ShapeSm)
            .background(
                when {
                    focused -> TiviMateStyle.FocusSurface
                    hasQuery -> TiviMateStyle.SelectedSurface
                    else -> TiviMateStyle.Background.copy(alpha = 0.72f)
                },
            )
            .border(
                width = 1.dp,
                color = when {
                    focused -> TiviMateStyle.FocusSurface
                    hasQuery -> TiviMateStyle.Accent.copy(alpha = 0.65f)
                    else -> Color.White.copy(alpha = 0.20f)
                },
                shape = TiviMateStyle.ShapeSm,
            )
            .focusRequester(focusRequester)
            .focusProperties {
                if (upFocusRequester != null) up = upFocusRequester
                if (rightFocusRequester != null) right = rightFocusRequester
            }
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                when (event.key) {
                    Key.DirectionDown -> {
                        if (event.type == KeyEventType.KeyDown) latestOnMoveDown()
                        true
                    }
                    Key.DirectionLeft -> {
                        if (event.type == KeyEventType.KeyDown) latestOnMoveLeft()
                        true
                    }
                    else -> false
                }
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = Icons.Default.Search,
            contentDescription = null,
            tint = if (focused) TiviMateStyle.FocusContent else TiviMateStyle.Accent,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (focused) TiviMateStyle.FocusContent else TiviMateStyle.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 140.dp),
        )
    }
}

@Composable
private fun VodSortChip(
    sortOrder: VodSortOrder,
    focusRequester: FocusRequester,
    upFocusRequester: FocusRequester?,
    leftFocusRequester: FocusRequester? = null,
    onMoveDown: () -> Unit,
    onMoveLeft: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val latestOnMoveDown by rememberUpdatedState(onMoveDown)
    val latestOnMoveLeft by rememberUpdatedState(onMoveLeft)
    val label = vodSortLabel(sortOrder)

    Row(
        modifier = modifier
            .height(30.dp)
            .clip(TiviMateStyle.ShapeSm)
            .background(if (focused) TiviMateStyle.FocusSurface else TiviMateStyle.Background.copy(alpha = 0.72f))
            .border(
                width = 1.dp,
                color = if (focused) TiviMateStyle.FocusSurface else Color.White.copy(alpha = 0.20f),
                shape = TiviMateStyle.ShapeSm,
            )
            .focusRequester(focusRequester)
            .focusProperties {
                if (upFocusRequester != null) up = upFocusRequester
                if (leftFocusRequester != null) left = leftFocusRequester
            }
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                when (event.key) {
                    Key.DirectionDown -> {
                        if (event.type == KeyEventType.KeyDown) latestOnMoveDown()
                        true
                    }
                    Key.DirectionLeft -> {
                        if (event.type == KeyEventType.KeyDown) latestOnMoveLeft()
                        true
                    }
                    else -> false
                }
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = Icons.Default.SwapVert,
            contentDescription = null,
            tint = if (focused) TiviMateStyle.FocusContent else TiviMateStyle.Accent,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (focused) TiviMateStyle.FocusContent else TiviMateStyle.TextPrimary,
            maxLines = 1,
        )
        Icon(
            imageVector = Icons.Default.ArrowDropDown,
            contentDescription = null,
            tint = if (focused) TiviMateStyle.FocusContent else TiviMateStyle.TextSecondary,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
internal fun VodSearchDialog(
    isSeriesSection: Boolean,
    initialQuery: String,
    onSearch: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initialQuery) }
    val fieldFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fieldFocus.requestFocus() } }
    NuvioDialog(
        onDismiss = onDismiss,
        title = stringResource(if (isSeriesSection) R.string.iptv_vod_search_series else R.string.iptv_vod_search_movies),
        subtitle = stringResource(
            if (isSeriesSection) R.string.iptv_vod_search_description_series
            else R.string.iptv_vod_search_description_movies,
        ),
        width = 520.dp,
    ) {
        androidx.compose.material3.OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(fieldFocus),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                imeAction = androidx.compose.ui.text.input.ImeAction.Search,
                autoCorrectEnabled = false,
            ),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { onSearch(text) }),
            colors = androidx.compose.material3.TextFieldDefaults.colors(
                focusedContainerColor = NuvioTheme.colors.BackgroundCard,
                unfocusedContainerColor = NuvioTheme.colors.BackgroundCard,
                focusedIndicatorColor = NuvioTheme.colors.FocusRing,
                unfocusedIndicatorColor = NuvioTheme.colors.Border,
                focusedTextColor = NuvioTheme.colors.TextPrimary,
                unfocusedTextColor = NuvioTheme.colors.TextPrimary,
                cursorColor = NuvioTheme.colors.FocusRing,
            ),
        )
        Button(onClick = { onSearch(text) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.iptv_guide_search_action))
        }
        if (initialQuery.isNotBlank()) {
            Button(onClick = onClear, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.iptv_vod_search_clear))
            }
        }
        Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.action_cancel))
        }
    }
}

@Composable
internal fun VodSortDialog(
    currentOrder: VodSortOrder,
    onSelect: (VodSortOrder) -> Unit,
    onDismiss: () -> Unit,
) {
    val currentBadge = stringResource(R.string.iptv_hub_provider_current)
    NuvioDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.iptv_vod_sort_title),
    ) {
        listOf(
            Triple(
                VodSortOrder.RECENTLY_ADDED,
                stringResource(R.string.iptv_vod_sort_recent),
                stringResource(R.string.iptv_vod_sort_recent_sub),
            ),
            Triple(
                VodSortOrder.RATING,
                stringResource(R.string.iptv_vod_sort_rating),
                stringResource(R.string.iptv_vod_sort_rating_sub),
            ),
            Triple(
                VodSortOrder.RELEASE_YEAR,
                stringResource(R.string.iptv_vod_sort_year),
                stringResource(R.string.iptv_vod_sort_year_sub),
            ),
        ).forEach { (order, title, subtitle) ->
            SettingsActionRow(
                title = title,
                subtitle = subtitle,
                value = if (order == currentOrder) currentBadge else null,
                onClick = { onSelect(order) },
            )
        }
    }
}

@Composable
internal fun vodSortLabel(order: VodSortOrder): String = when (order) {
    VodSortOrder.RECENTLY_ADDED, VodSortOrder.PLAYLIST_ORDER -> stringResource(R.string.iptv_vod_sort_recent)
    VodSortOrder.RATING -> stringResource(R.string.iptv_vod_sort_rating)
    VodSortOrder.RELEASE_YEAR -> stringResource(R.string.iptv_vod_sort_year)
}

internal fun vodCategoryCounterLabel(
    focusedZeroBasedIndex: Int,
    loadedCount: Int,
    knownTotalCount: Int?,
    hasMore: Boolean,
): String? {
    if (loadedCount <= 0) return null
    val totalCount = knownTotalCount?.coerceAtLeast(loadedCount) ?: loadedCount
    val focusedIndex = (focusedZeroBasedIndex + 1).coerceIn(1, totalCount)
    val totalLabel = if (knownTotalCount == null && hasMore) "$totalCount+" else "$totalCount"
    return "$focusedIndex / $totalLabel"
}

@Composable
private fun VodCategoryStrip(
    accountName: String,
    categoryName: String,
    items: List<XtreamHubItem>,
    isSearchSelected: Boolean,
    accountNamesById: Map<String, String>,
    focusedIndexState: IntState,
    loadedCount: Int,
    knownTotalCount: Int?,
    hasMore: Boolean,
    inGrid: Boolean,
    modifier: Modifier = Modifier,
) {
    val focusedIdx = focusedIndexState.intValue
    val counterLabel = vodCategoryCounterLabel(
        focusedZeroBasedIndex = focusedIdx,
        loadedCount = loadedCount,
        knownTotalCount = knownTotalCount,
        hasMore = hasMore,
    )
    val resolvedAccountName = if (isSearchSelected && accountNamesById.isNotEmpty()) {
        val focusedItem = items.getOrNull(focusedIdx) ?: items.firstOrNull()
        focusedItem?.accountId?.let { accountNamesById[it] } ?: accountName
    } else {
        accountName
    }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = categoryName.ifBlank { resolvedAccountName },
                style = MaterialTheme.typography.titleSmall,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = TiviMateStyle.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (categoryName.isNotBlank() && resolvedAccountName.isNotBlank()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "•  $resolvedAccountName",
                    style = MaterialTheme.typography.labelMedium,
                    color = TiviMateStyle.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = stringResource(
                if (inGrid) R.string.iptv_vod_hint_grid else R.string.iptv_vod_hint_categories,
            ),
            style = MaterialTheme.typography.labelSmall,
            color = TiviMateStyle.TextMuted,
            maxLines = 1,
        )
        if (counterLabel != null) {
            Spacer(Modifier.width(12.dp))
            Text(
                text = counterLabel,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = TiviMateStyle.TextPrimary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun VodHeroCombinedMetaBadge(
    leftText: String,
    rightText: String,
    textStyle: TextStyle,
    contentColor: Color,
) {
    val dividerColor = contentColor.copy(alpha = 0.55f)
    val semiBoldStyle = remember(textStyle) { textStyle.copy(fontWeight = FontWeight.SemiBold) }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .border(
                border = BorderStroke(NuvioTheme.spacing.hairline, dividerColor),
                shape = RoundedCornerShape(6.dp),
            )
            .padding(horizontal = NuvioTheme.spacing.sm, vertical = NuvioTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm),
    ) {
        Text(
            text = leftText,
            style = semiBoldStyle,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            modifier = Modifier
                .width(NuvioTheme.spacing.hairline)
                .height(NuvioTheme.spacing.md)
                .background(dividerColor),
        )
        Text(
            text = rightText,
            style = semiBoldStyle,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun VodHeroMetaBadge(
    text: String,
    textStyle: TextStyle,
    contentColor: Color,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .border(
                border = BorderStroke(NuvioTheme.spacing.hairline, contentColor.copy(alpha = 0.55f)),
                shape = RoundedCornerShape(6.dp),
            )
            .padding(horizontal = NuvioTheme.spacing.sm, vertical = NuvioTheme.spacing.xs),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = remember(textStyle) { textStyle.copy(fontWeight = FontWeight.SemiBold) },
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun VodHeroMetaDivider() {
    Box(
        modifier = Modifier
            .size(NuvioTheme.spacing.xs)
            .clip(RoundedCornerShape(percent = 50))
            .background(NuvioTheme.colors.TextTertiary.copy(alpha = 0.78f)),
    )
}

@Composable
private fun TiviMateVodPosterCard(
    item: XtreamHubItem,
    showLabel: Boolean,
    showRating: Boolean,
    posterRatingSource: com.nuvio.tv.domain.model.PosterRatingSource =
        com.nuvio.tv.domain.model.PosterRatingSource.CATALOG,
    focusRequester: FocusRequester?,
    upFocusRequester: FocusRequester?,
    isFirstColumn: Boolean,
    onFocused: () -> Unit,
    onExitLeft: () -> Unit,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val latestOnFocused by rememberUpdatedState(onFocused)
    val latestOnExitLeft by rememberUpdatedState(onExitLeft)
    val latestIsFirstColumn by rememberUpdatedState(isFirstColumn)

    val context = LocalContext.current
    val density = LocalDensity.current
    val widthPx = remember(density) { with(density) { 126.dp.roundToPx() }.coerceAtLeast(1) }
    val heightPx = remember(density) { with(density) { 189.dp.roundToPx() }.coerceAtLeast(1) }
    val posterRequest = remember(item.poster, widthPx, heightPx) {
        item.poster?.takeIf { it.isNotBlank() }?.let { rawUrl ->
            val (optimizedUrl, fallbackUrl) = optimizeTmdbPosterUrl(rawUrl)
            ImageRequest.Builder(context)
                .data(optimizedUrl)
                .size(widthPx, heightPx)
                .memoryCacheKey("${optimizedUrl}_${widthPx}x${heightPx}")
                .apply {
                    if (fallbackUrl != null) {
                        memoryCacheKeyExtras(mapOf(CustomPosterFallbackInterceptor.FALLBACK_URL_KEY to fallbackUrl))
                    }
                }
                .crossfade(false)
                .build()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .then(
                upFocusRequester?.let { req ->
                    Modifier.focusProperties { up = req }
                } ?: Modifier,
            )
            .onFocusChanged { state ->
                val nowFocused = state.isFocused
                if (nowFocused && !focused) latestOnFocused()
                focused = nowFocused
            }
            .onPreviewKeyEvent { event ->
                if (latestIsFirstColumn && event.key == Key.DirectionLeft) {
                    if (event.type == KeyEventType.KeyDown) latestOnExitLeft()
                    true
                } else {
                    false
                }
            }
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(TiviMateStyle.ShapeSm)
                .background(TiviMateStyle.CardPlaceholder)
                .border(
                    width = if (focused) 2.5.dp else 1.dp,
                    color = if (focused) TiviMateStyle.FocusSurface else TiviMateStyle.SubtleDivider,
                    shape = TiviMateStyle.ShapeSm,
                ),
        ) {
            if (posterRequest != null) {
                // Use rememberAsyncImagePainter + Image instead of AsyncImage inside LazyVerticalGrid:
                // Coil 3.3's ContentPainterNode.onReset() nulls painter._input on lazy-slot deactivation,
                // which can leave fast-scrolled cards permanently blank when full-grid recompositions do
                // not re-run ContentPainterElement.update (coil-kt/coil#3379). RememberObserver keeps
                // _input intact across deactivation/reactivation and restarts immediately on attach.
                var retryPending by remember(posterRequest) { mutableStateOf(false) }
                var permanentlyFailed by remember(posterRequest) { mutableStateOf(false) }
                var retryCount by remember(posterRequest) { mutableIntStateOf(0) }
                val painter = rememberAsyncImagePainter(
                    model = posterRequest,
                    contentScale = ContentScale.Crop,
                    onSuccess = {
                        retryPending = false
                        permanentlyFailed = false
                    },
                    onError = { error ->
                        val httpCode = (error.result.throwable as? HttpException)?.response?.code
                        if (httpCode == 404 || httpCode == 410 || retryCount >= 2) {
                            retryPending = false
                            permanentlyFailed = true
                        } else {
                            retryPending = true
                        }
                    },
                )
                if (retryPending && retryCount < 2) {
                    LaunchedEffect(posterRequest, retryCount) {
                        delay(450L * (retryCount + 1))
                        retryCount++
                        retryPending = false
                        painter.restart()
                    }
                }
                if (permanentlyFailed) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = TiviMateStyle.TextSecondary,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Image(
                        painter = painter,
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = TiviMateStyle.TextSecondary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            val resolvedRating = item.resolvedPosterRatingWithSource(posterRatingSource)
                ?.takeIf { showRating && it.score > 0f }
            if (resolvedRating != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(4.dp)
                        .clip(TiviMateStyle.ShapeXs)
                        .background(TiviMateStyle.RatingBg)
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = String.format(Locale.US, "%.1f", resolvedRating.score),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = posterRatingAccentColor(resolvedRating.source),
                    )
                }
            }
        }
        if (showLabel) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = item.name,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 11.sp,
                fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
                color = if (focused) TiviMateStyle.TextPrimary else TiviMateStyle.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun VodFailedCategoryBox(
    focusRequester: FocusRequester,
    onRetry: () -> Unit,
    onLeft: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .clip(TiviMateStyle.ShapeMd)
                .background(if (focused) TiviMateStyle.FocusSurface else TiviMateStyle.PanelBackground)
                .border(1.dp, TiviMateStyle.Divider, TiviMateStyle.ShapeMd)
                .focusRequester(focusRequester)
                .onFocusChanged { focused = it.isFocused }
                .onPreviewKeyEvent { event ->
                    if (event.key == Key.DirectionLeft) {
                        if (event.type == KeyEventType.KeyDown) onLeft()
                        true
                    } else false
                }
                .clickable(onClick = onRetry)
                .padding(horizontal = 24.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Refresh,
                contentDescription = null,
                tint = if (focused) TiviMateStyle.FocusContent else TiviMateStyle.TextPrimary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(R.string.iptv_hub_row_failed),
                style = MaterialTheme.typography.labelLarge,
                color = if (focused) TiviMateStyle.FocusContent else TiviMateStyle.TextPrimary,
            )
        }
    }
}

@Composable
private fun VodBrowserSkeleton() {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(TiviMateStyle.Background),
    ) {
        Column(
            modifier = Modifier
                .width(VOD_CATEGORY_COL_WIDTH)
                .fillMaxHeight()
                .background(TiviMateStyle.PanelBackground)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            repeat(12) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(30.dp)
                        .clip(TiviMateStyle.ShapeSm)
                        .background(TiviMateStyle.CardPlaceholder),
                )
            }
        }
        Box(
            Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(TiviMateStyle.Divider),
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(horizontal = 24.dp, vertical = 18.dp),
        ) {
            Box(
                Modifier
                    .width(280.dp)
                    .height(22.dp)
                    .clip(TiviMateStyle.ShapeXs)
                    .background(TiviMateStyle.CardPlaceholder),
            )
            Spacer(Modifier.height(18.dp))
            VodGridSkeleton(columns = VOD_GRID_COLS_SPLIT)
        }
    }
}

@Composable
private fun VodGridSkeleton(columns: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(2) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                repeat(columns) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(2f / 3f)
                            .clip(TiviMateStyle.ShapeSm)
                            .background(TiviMateStyle.CardPlaceholder),
                    )
                }
            }
        }
    }
}

private val VOD_CATEGORY_COL_WIDTH = 228.dp
private const val VOD_GRID_COLS_SPLIT = 5
private const val VOD_GRID_COLS_FULL = 7
private const val VOD_PREFETCH_LOOKAHEAD = 1
private const val VOD_LOAD_MORE_THRESHOLD = 14

private val TMDB_POSTER_OVERSIZED_REGEX = Regex(
    "^https?://image\\.tmdb\\.org/t/p/(?:original|w1280|w780|w600_and_h900_bestv2|w500)(/.+)$",
    RegexOption.IGNORE_CASE,
)

private val TMDB_BACKDROP_OVERSIZED_REGEX = Regex(
    "^https?://image\\.tmdb\\.org/t/p/(?:original|w1280)(/.+)$",
    RegexOption.IGNORE_CASE,
)

/**
 * Downscales oversized TMDB poster URLs (commonly `w600_and_h900_bestv2` or `original` from
 * Xtream panels) to `w342` (342x513 — crisp for 126x189dp cards, 3-15x fewer bytes and much
 * faster BitmapFactory decode on low-RAM TV sticks) while forcing HTTPS (avoiding 301 hops).
 * Returns `(optimizedUrl, originalFallbackUrl)` so [CustomPosterFallbackInterceptor] retries
 * the exact original URL if the resized asset ever fails.
 */
private fun optimizeTmdbPosterUrl(url: String): Pair<String, String?> {
    val match = TMDB_POSTER_OVERSIZED_REGEX.matchEntire(url) ?: return url to null
    val optimized = "https://image.tmdb.org/t/p/w342${match.groupValues[1]}"
    return if (optimized == url) url to null else optimized to url
}

private fun optimizeTmdbBackdropUrl(url: String): Pair<String, String?> {
    val match = TMDB_BACKDROP_OVERSIZED_REGEX.matchEntire(url) ?: return url to null
    val optimized = "https://image.tmdb.org/t/p/w780${match.groupValues[1]}"
    return if (optimized == url) url to null else optimized to url
}
