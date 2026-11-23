package com.nuvio.tv.ui.screens.iptv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tv
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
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
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nuvio.tv.R
import com.nuvio.tv.core.iptv.LoadStatus
import com.nuvio.tv.core.iptv.match.VodSortOrder
import com.nuvio.tv.ui.components.EmptyScreenState
import com.nuvio.tv.ui.components.ErrorState
import com.nuvio.tv.ui.components.ImdbRatingSourceLabel
import com.nuvio.tv.ui.components.MDBListRatingsRow
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.settings.SettingsActionRow
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.contentTextDirection
import com.nuvio.tv.ui.util.localizedGenreLabel
import java.util.Locale
import kotlinx.coroutines.delay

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
    accountName: String,
    showAccountHeader: Boolean,
    onOpenAccountPicker: () -> Unit,
    onSelectSortOrder: (VodSortOrder) -> Unit = {},
    onActivate: (XtreamHubItem) -> Unit,
    onFocusVodItem: (XtreamHubItem?) -> Unit = {},
    onRetry: () -> Unit,
    onLoadCategory: (String) -> Unit,
    onRetryCategory: (String) -> Unit,
    onPrefetchCategory: (String) -> Unit,
    onLoadMoreCategory: (String) -> Unit,
    topUpFocusRequester: FocusRequester? = null,
    autoFocusCategories: Boolean = true,
    categoryListFocusRequester: FocusRequester? = null,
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
                accountName = accountName,
                showAccountHeader = showAccountHeader,
                onOpenAccountPicker = onOpenAccountPicker,
                onSelectSortOrder = onSelectSortOrder,
                onActivate = onActivate,
                onFocusVodItem = onFocusVodItem,
                onLoadCategory = onLoadCategory,
                onRetryCategory = onRetryCategory,
                onPrefetchCategory = onPrefetchCategory,
                onLoadMoreCategory = onLoadMoreCategory,
                topUpFocusRequester = topUpFocusRequester,
                autoFocusCategories = autoFocusCategories,
                categoryListFocusRequester = categoryListFocusRequester,
            )
        }
    }
}

@Composable
private fun TiviMateVodBrowserContent(
    uiState: XtreamHubUiState,
    accountName: String,
    showAccountHeader: Boolean,
    onOpenAccountPicker: () -> Unit,
    onSelectSortOrder: (VodSortOrder) -> Unit,
    onActivate: (XtreamHubItem) -> Unit,
    onFocusVodItem: (XtreamHubItem?) -> Unit,
    onLoadCategory: (String) -> Unit,
    onRetryCategory: (String) -> Unit,
    onPrefetchCategory: (String) -> Unit,
    onLoadMoreCategory: (String) -> Unit,
    topUpFocusRequester: FocusRequester?,
    autoFocusCategories: Boolean,
    categoryListFocusRequester: FocusRequester?,
) {
    val categories = uiState.categories
    var selectedCategoryId by remember(uiState.selectedAccountId, uiState.section) {
        mutableStateOf(categories.firstOrNull()?.id)
    }
    LaunchedEffect(categories) {
        if (selectedCategoryId == null || categories.none { it.id == selectedCategoryId }) {
            selectedCategoryId = categories.firstOrNull()?.id
        }
    }

    val activeCategoryId = selectedCategoryId ?: categories.firstOrNull()?.id
    val activeCategory = remember(categories, activeCategoryId) {
        categories.firstOrNull { it.id == activeCategoryId }
    }
    val activeCategoryIndex = remember(categories, activeCategoryId) {
        categories.indexOfFirst { it.id == activeCategoryId }.coerceAtLeast(0)
    }

    // Load active category immediately on cache hit, or with tiny 110ms debounce while scrolling categories.
    LaunchedEffect(
        uiState.selectedAccountId,
        uiState.section,
        uiState.vodSortOrder,
        activeCategoryId,
        uiState.catalogueGeneration,
    ) {
        val id = activeCategoryId ?: return@LaunchedEffect
        val alreadyLoaded = uiState.itemsByCategory.containsKey(id)
        if (!alreadyLoaded) delay(110L)
        onLoadCategory(id)
        for (offset in 1..VOD_PREFETCH_LOOKAHEAD) {
            val next = categories.getOrNull(activeCategoryIndex + offset) ?: break
            onPrefetchCategory(next.id)
        }
    }

    val rawItems = activeCategoryId?.let { uiState.itemsByCategory[it] }.orEmpty()
    val items = remember(rawItems) { rawItems.distinctBy { it.cardId } }
    val hasMore = activeCategoryId?.let { uiState.hasMoreByCategory[it] == true } == true
    val loaded = activeCategoryId != null && uiState.itemsByCategory.containsKey(activeCategoryId)
    val rowStatus = rememberEffectiveLoadStatus(
        activeCategoryId?.let { uiState.rowLoads[it] } ?: LoadStatus.Idle,
    )

    var inGrid by remember(uiState.selectedAccountId, uiState.section) { mutableStateOf(false) }
    var showSortDialog by remember { mutableStateOf(false) }
    var pendingCategoryFocus by remember(uiState.selectedAccountId, uiState.section, autoFocusCategories) {
        mutableStateOf(autoFocusCategories)
    }
    var pendingGridFocus by remember { mutableStateOf(false) }
    var pendingSortButtonFocus by remember { mutableStateOf(false) }
    var focusedItemIndex by remember(uiState.selectedAccountId, uiState.section, activeCategoryId, uiState.vodSortOrder) {
        mutableIntStateOf(0)
    }

    val categoryListState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val categoryFocusRequesters = remember(uiState.selectedAccountId, uiState.section) {
        mutableMapOf<String, FocusRequester>()
    }
    val gridContainerFocus = remember { FocusRequester() }
    val firstGridItemFocus = remember { FocusRequester() }
    val sortButtonFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }

    LaunchedEffect(activeCategoryId, uiState.vodSortOrder) {
        gridState.scrollToItem(0)
        focusedItemIndex = 0
    }

    LaunchedEffect(pendingSortButtonFocus, showSortDialog) {
        if (!pendingSortButtonFocus || showSortDialog) return@LaunchedEffect
        withFrameNanos { }
        if (sortButtonFocus.requestFocusOrFalse()) {
            pendingSortButtonFocus = false
        }
    }

    LaunchedEffect(pendingCategoryFocus, inGrid, activeCategoryId, categories.size) {
        if (!pendingCategoryFocus || inGrid || categories.isEmpty()) return@LaunchedEffect
        withFrameNanos { }
        val target = activeCategoryId?.let { categoryFocusRequesters[it] }
        val landed = target?.requestFocusOrFalse() == true ||
            (categories.firstOrNull()?.id?.let { categoryFocusRequesters[it]?.requestFocusOrFalse() } == true)
        if (landed) {
            pendingCategoryFocus = false
        }
    }

    LaunchedEffect(pendingGridFocus, inGrid, items.size) {
        if (!pendingGridFocus || !inGrid) return@LaunchedEffect
        withFrameNanos { }
        val landed = when {
            items.isNotEmpty() -> firstGridItemFocus.requestFocusOrFalse() || gridContainerFocus.requestFocusOrFalse()
            rowStatus is LoadStatus.Failed -> retryFocus.requestFocusOrFalse()
            else -> false
        }
        if (landed || (!loaded && rowStatus is LoadStatus.Failed)) {
            pendingGridFocus = false
        }
    }

    fun exitGridToCategories() {
        inGrid = false
        pendingCategoryFocus = true
    }

    fun enterGrid() {
        if (!inGrid) {
            inGrid = true
            pendingGridFocus = true
        } else if (items.isNotEmpty()) {
            firstGridItemFocus.requestFocusOrFalse()
        }
    }

    BackHandler(enabled = inGrid) { exitGridToCategories() }

    val focusedItem = items.getOrNull(focusedItemIndex) ?: items.firstOrNull()
    val latestOnFocusVodItem by rememberUpdatedState(onFocusVodItem)
    LaunchedEffect(focusedItem?.cardId, uiState.selectedAccountId, uiState.section) {
        latestOnFocusVodItem(focusedItem)
    }

    val columns = if (inGrid) VOD_GRID_COLS_FULL else VOD_GRID_COLS_SPLIT
    val heroPreview = uiState.focusedHeroPreview?.takeIf { it.cardId == focusedItem?.cardId }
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
                LazyColumn(
                    state = categoryListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(categoryListFocusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
                        .focusRestorer(),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    itemsIndexed(categories, key = { _, cat -> cat.id }) { index, category ->
                        val requester = remember(category.id) {
                            categoryFocusRequesters.getOrPut(category.id) { FocusRequester() }
                        }
                        VodCategoryRow(
                            label = category.name,
                            selected = category.id == activeCategoryId,
                            focusRequester = requester,
                            upFocusRequester = if (index == 0 && !showAccountHeader) topUpFocusRequester else null,
                            onFocused = { selectedCategoryId = category.id },
                            onEnterGrid = {
                                selectedCategoryId = category.id
                                enterGrid()
                            },
                        )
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
                item = focusedItem,
                preview = heroPreview,
                isSeriesSection = uiState.section == XtreamSection.SERIES,
                categoryName = activeCategory?.name.orEmpty(),
                showImdbRatings = uiState.showImdbRatings,
                mdbListShowOnHero = uiState.mdbListShowOnHero,
                mdbListRatingOrder = uiState.mdbListRatingOrder,
                sortOrder = uiState.vodSortOrder,
                sortButtonFocusRequester = sortButtonFocus,
                sortUpFocusRequester = topUpFocusRequester,
                onOpenSortPicker = { showSortDialog = true },
                onSortMoveDown = { enterGrid() },
                onSortMoveLeft = { exitGridToCategories() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(heroHeight),
            )

            VodCategoryStrip(
                accountName = accountName,
                categoryName = activeCategory?.name.orEmpty(),
                focusedIndex = if (items.isEmpty()) 0 else focusedItemIndex + 1,
                totalCount = items.size,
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
                            onRetry = { activeCategoryId?.let(onRetryCategory) },
                            onLeft = { exitGridToCategories() },
                        )
                    }
                    !loaded -> {
                        VodGridSkeleton(columns = columns)
                    }
                    items.isEmpty() -> {
                        EmptyScreenState(
                            title = stringResource(R.string.iptv_hub_empty_title),
                            subtitle = stringResource(R.string.iptv_hub_empty_subtitle),
                            height = 240.dp,
                        )
                    }
                    else -> {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(columns),
                            state = gridState,
                            modifier = Modifier
                                .fillMaxSize()
                                .focusRequester(gridContainerFocus)
                                .onFocusChanged { if (it.hasFocus && !inGrid) inGrid = true }
                                .focusRestorer(firstGridItemFocus),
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
                                TiviMateVodPosterCard(
                                    item = item,
                                    showLabel = uiState.posterLabelsEnabled,
                                    showRating = uiState.showImdbRatings,
                                    focusRequester = if (index == 0) firstGridItemFocus else null,
                                    upFocusRequester = if (index < columns) sortButtonFocus else null,
                                    isFirstColumn = index % columns == 0,
                                    onFocused = { focusedItemIndex = index },
                                    onExitLeft = { exitGridToCategories() },
                                    onClick = { onActivate(item) },
                                )
                            }
                        }
                    }
                }
            }
        }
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

@Composable
private fun VodCategoryRow(
    label: String,
    selected: Boolean,
    focusRequester: FocusRequester,
    upFocusRequester: FocusRequester?,
    onFocused: () -> Unit,
    onEnterGrid: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val latestOnFocused by rememberUpdatedState(onFocused)
    val latestOnEnterGrid by rememberUpdatedState(onEnterGrid)
    LaunchedEffect(focused) { if (focused) latestOnFocused() }
    Box(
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
            .clickable { latestOnEnterGrid() }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontSize = 13.sp,
            fontWeight = if (focused || selected) FontWeight.SemiBold else FontWeight.Normal,
            color = when {
                focused -> TiviMateStyle.FocusContent
                selected -> TiviMateStyle.TextPrimary
                else -> TiviMateStyle.TextSecondary
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Home-screen-parity hero banner for IPTV Movies & Series:
 *  - Seamless top-right backdrop using the exact Home-screen horizontal + bottom gradient fade into
 *    the background, proportioned to 16:9 (reduced width) so the full scene stays recognizable.
 *  - Compact top-right Sort selector chip overlaid on the top-right corner.
 *  - Left info column: TMDB logo (or crisp title fallback), primary metadata (Type • Genre • Runtime • Year),
 *    secondary badges (Age rating | Status pill, Language, IMDb / MDBList ratings), and 3-line synopsis.
 */
@Composable
private fun VodHeroBanner(
    item: XtreamHubItem?,
    preview: VodHeroPreview?,
    isSeriesSection: Boolean,
    categoryName: String,
    showImdbRatings: Boolean,
    mdbListShowOnHero: Boolean,
    mdbListRatingOrder: List<String>,
    sortOrder: VodSortOrder,
    sortButtonFocusRequester: FocusRequester,
    sortUpFocusRequester: FocusRequester?,
    onOpenSortPicker: () -> Unit,
    onSortMoveDown: () -> Unit,
    onSortMoveLeft: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val bgColor = TiviMateStyle.Background

    val isSeries = preview?.isSeries ?: item?.detailType.equals("series", ignoreCase = true) || isSeriesSection
    val displayTitle = preview?.title?.takeIf { it.isNotBlank() } ?: item?.name ?: categoryName
    val logoUrl = preview?.logo
    val description = preview?.description?.takeIf { it.isNotBlank() }

    // Hold the last backdrop while a new card is still waiting on its short focus debounce so
    // scrolling across posters never flickers black; clear only when enrichment finishes without art.
    var displayedBackdrop by remember { mutableStateOf<String?>(null) }
    val candidateBackdrop = preview?.backdrop
    if (candidateBackdrop != null) {
        if (displayedBackdrop != candidateBackdrop) displayedBackdrop = candidateBackdrop
    } else if (preview?.enriched == true || item == null) {
        if (displayedBackdrop != null) displayedBackdrop = null
    }

    val backdropWidthPx = remember(density) { with(density) { 420.dp.roundToPx() }.coerceAtLeast(1) }
    val backdropHeightPx = remember(density) { with(density) { 236.dp.roundToPx() }.coerceAtLeast(1) }
    val backdropRequest = remember(context, displayedBackdrop, backdropWidthPx, backdropHeightPx) {
        displayedBackdrop?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .size(backdropWidthPx, backdropHeightPx)
                .build()
        }
    }

    val logoMaxWidthPx = remember(density) { with(density) { 210.dp.roundToPx() }.coerceAtLeast(1) }
    val logoHeightPx = remember(density) { with(density) { 58.dp.roundToPx() }.coerceAtLeast(1) }
    val logoRequest = remember(context, logoUrl, logoMaxWidthPx, logoHeightPx) {
        logoUrl?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .crossfade(true)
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
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .width(backdropWidth)
                .fillMaxHeight(),
        ) {
            Crossfade(
                targetState = backdropRequest,
                animationSpec = tween(durationMillis = 220),
                label = "vodHeroBackdropCrossfade",
                modifier = Modifier.fillMaxSize(),
            ) { req ->
                if (req != null) {
                    AsyncImage(
                        model = req,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.Center,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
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

            // Synopsis / Résumé (3 lines max, crisp contrast matching Home).
            if (description != null) {
                Text(
                    text = description,
                    style = bodyMedium.copy(
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        textDirection = description.contentTextDirection(),
                    ),
                    color = NuvioTheme.colors.TextPrimary.copy(alpha = 0.92f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Top-right Sort selector chip overlaid cleanly on top of the hero backdrop.
        VodSortChip(
            sortOrder = sortOrder,
            focusRequester = sortButtonFocusRequester,
            upFocusRequester = sortUpFocusRequester,
            onMoveDown = onSortMoveDown,
            onMoveLeft = onSortMoveLeft,
            onClick = onOpenSortPicker,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 10.dp, end = horizontalPadding),
        )
    }
}

@Composable
private fun VodSortChip(
    sortOrder: VodSortOrder,
    focusRequester: FocusRequester,
    upFocusRequester: FocusRequester?,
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
            .then(
                upFocusRequester?.let { req ->
                    Modifier.focusProperties { up = req }
                } ?: Modifier,
            )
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
private fun VodSortDialog(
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
private fun vodSortLabel(order: VodSortOrder): String = when (order) {
    VodSortOrder.RECENTLY_ADDED, VodSortOrder.PLAYLIST_ORDER -> stringResource(R.string.iptv_vod_sort_recent)
    VodSortOrder.RATING -> stringResource(R.string.iptv_vod_sort_rating)
    VodSortOrder.RELEASE_YEAR -> stringResource(R.string.iptv_vod_sort_year)
}

@Composable
private fun VodCategoryStrip(
    accountName: String,
    categoryName: String,
    focusedIndex: Int,
    totalCount: Int,
    hasMore: Boolean,
    inGrid: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = categoryName.ifBlank { accountName },
            style = MaterialTheme.typography.titleSmall,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = TiviMateStyle.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (categoryName.isNotBlank() && accountName.isNotBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = "•  $accountName",
                style = MaterialTheme.typography.labelMedium,
                color = TiviMateStyle.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        Spacer(Modifier.weight(1f))
        Text(
            text = stringResource(
                if (inGrid) R.string.iptv_vod_hint_grid else R.string.iptv_vod_hint_categories,
            ),
            style = MaterialTheme.typography.labelSmall,
            color = TiviMateStyle.TextMuted,
            maxLines = 1,
        )
        if (totalCount > 0) {
            Spacer(Modifier.width(12.dp))
            val totalLabel = if (hasMore) "$totalCount+" else "$totalCount"
            Text(
                text = "$focusedIndex / $totalLabel",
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
    LaunchedEffect(focused) { if (focused) latestOnFocused() }

    val context = LocalContext.current
    val density = LocalDensity.current
    val widthPx = remember(density) { with(density) { 126.dp.roundToPx() }.coerceAtLeast(1) }
    val heightPx = remember(density) { with(density) { 189.dp.roundToPx() }.coerceAtLeast(1) }
    val posterRequest = remember(item.poster, widthPx, heightPx) {
        item.poster?.takeIf { it.isNotBlank() }?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .size(widthPx, heightPx)
                .memoryCacheKey("${url}_${widthPx}x${heightPx}")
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
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                if (isFirstColumn && event.key == Key.DirectionLeft) {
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
                AsyncImage(
                    model = posterRequest,
                    contentDescription = item.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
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
            val rating = item.imdbRating?.takeIf { showRating && it > 0f }
            if (rating != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(4.dp)
                        .clip(TiviMateStyle.ShapeXs)
                        .background(TiviMateStyle.RatingBg)
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = String.format(Locale.US, "%.1f", rating),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = TiviMateStyle.RatingText,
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
private const val VOD_PREFETCH_LOOKAHEAD = 2
private const val VOD_LOAD_MORE_THRESHOLD = 14
