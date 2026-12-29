package com.nuvio.tv.ui.screens.iptv

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.iptv.LoadStatus
import com.nuvio.tv.core.iptv.XtreamAccount
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.ui.components.ContentCard
import com.nuvio.tv.ui.components.EmptyScreenState
import com.nuvio.tv.ui.components.ErrorState
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.components.PosterCardDefaults
import com.nuvio.tv.ui.components.PosterCardStyle
import com.nuvio.tv.ui.components.placeholderCardShimmer
import com.nuvio.tv.ui.components.rememberPlaceholderShimmerOffsetState
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlin.math.abs

/**
 * Top-level IPTV hub (a main-nav destination). Defaults to the first account with a dropdown to
 * switch playlists; Live/Movies/Series tabs; native category rows. Empty state sends the user to
 * Settings to add a provider.
 *
 * The Movies/Series rails deliberately mirror the Modern home layout metrics (52dp gutter,
 * 16sp SemiBold headers, 12dp item gap, the same poster-size-preference-derived card size) so the
 * hub reads as the same product as the home screen. No hero here — rows start immediately.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun XtreamHubScreen(
    onOpenDetail: (contentId: String, type: String) -> Unit,
    onAddProvider: () -> Unit,
    onManagePlaylists: () -> Unit = {},
    onPairFromPhone: () -> Unit = {},
    onEnterSetupCode: () -> Unit = {},
    /** Opens a catch-up replay in the full player — see LiveGuide's parameter of the same name. */
    onPlayCatchUp: (url: String, title: String, contentId: String, startMs: Long, endMs: Long) -> Unit =
        { _, _, _, _, _ -> },
    /** When non-null (TiviMate split sidebar mode), locks this screen to one section and hides tabs. */
    fixedSection: XtreamSection? = null,
    hideBuiltInHeaders: Boolean = false,
    viewModel: XtreamHubViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showAccountPicker by remember { mutableStateOf(false) }
    var showHeaderSortDialog by remember { mutableStateOf(false) }
    var pendingHeaderSortFocus by remember { mutableStateOf(false) }
    var pendingHeaderAccountFocus by remember { mutableStateOf(false) }
    // Debounce focus-driven section switches in tabbed hub mode so passing over a tab toward the
    // provider picker does not trigger an unintended category reload.
    var returnVodCardId by rememberSaveable { mutableStateOf<String?>(null) }
    // Plain remember (not rememberSaveable): prevents the VOD return effect from firing and
    // clearing returnVodCardId while still RESUMED on the frame we click OK to open Detail.
    // Resets automatically when disposed during navigation, or on ON_PAUSE for non-disposing transitions.
    var returnVodAwaitingDeparture by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                returnVodAwaitingDeparture = false
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(returnVodAwaitingDeparture) {
        if (!returnVodAwaitingDeparture) return@LaunchedEffect
        kotlinx.coroutines.delay(1_500L)
        if (returnVodAwaitingDeparture) {
            returnVodAwaitingDeparture = false
            returnVodCardId = null
        }
    }
    var focusedTabSection by remember { mutableStateOf<XtreamSection?>(null) }
    // B10: the Live guide's preview player expanded to fullscreen — hide the header row so the
    // video really covers the whole screen. Focus is locked inside the guide while true.
    var liveFullscreen by rememberSaveable { mutableStateOf(false) }
    // ...and tell the rest of the app the player owns the screen, so chrome that lives OUTSIDE this
    // composable stands down too. The sidebar is drawn by MainActivity from the route alone, so
    // without this the nav rail stays on top of a fullscreen live channel (it became visible the
    // moment XtreamHub joined rootRoutes). Same gate the update banner already honours.
    DisposableEffect(liveFullscreen) {
        if (liveFullscreen) {
            com.nuvio.tv.updater.ImmersivePlaybackGate.setImmersive(true)
            onDispose { com.nuvio.tv.updater.ImmersivePlaybackGate.setImmersive(false) }
        } else {
            onDispose { }
        }
    }
    var openCategoryId by remember(uiState.vodSelectionKey, uiState.section) { mutableStateOf<String?>(null) }
    val firstFocus = remember { FocusRequester() }
    val headerSearchFocus = remember { FocusRequester() }
    val headerSortFocus = remember { FocusRequester() }
    val sectionContentFocus = remember { FocusRequester() }
    var liveSearchTriggerToken by remember { mutableIntStateOf(0) }
    var vodSearchTriggerToken by remember { mutableIntStateOf(0) }
    var liveSearchQuery by remember(uiState.selectedAccountId) { mutableStateOf("") }
    val isSidebarExpanded = com.nuvio.tv.LocalSidebarExpanded.current
    val onOpenSidebar = com.nuvio.tv.LocalOpenSidebar.current
    var focusWasInHeader by remember { mutableStateOf(false) }
    var wasSidebarExpanded by remember { mutableStateOf(isSidebarExpanded) }
    var restoringFromSidebar by remember { mutableStateOf(false) }
    var sidebarRestoreToken by remember { mutableIntStateOf(0) }
    // Computed synchronously during composition so on the exact frame the sidebar collapses
    // (before LaunchedEffect runs), stray focus landing on the first chip ("Live TV") cannot
    // trigger a section switch or overwrite the active category.
    val sidebarClosing = wasSidebarExpanded && !isSidebarExpanded
    val suppressFocusSideEffects = isSidebarExpanded || sidebarClosing || restoringFromSidebar

    LaunchedEffect(focusedTabSection, fixedSection, returnVodCardId, suppressFocusSideEffects) {
        val target = focusedTabSection ?: return@LaunchedEffect
        if (fixedSection != null || returnVodCardId != null || suppressFocusSideEffects) return@LaunchedEffect
        if (uiState.section == target) return@LaunchedEffect
        kotlinx.coroutines.delay(220L)
        if (focusedTabSection == target && !suppressFocusSideEffects && returnVodCardId == null && uiState.section != target) {
            viewModel.selectSection(target)
        }
    }

    LaunchedEffect(pendingHeaderSortFocus, showHeaderSortDialog) {
        if (!pendingHeaderSortFocus || showHeaderSortDialog) return@LaunchedEffect
        withFrameNanos { }
        runCatching { headerSortFocus.requestFocus() }
        pendingHeaderSortFocus = false
    }

    LaunchedEffect(pendingHeaderAccountFocus, showAccountPicker) {
        if (!pendingHeaderAccountFocus || showAccountPicker) return@LaunchedEffect
        withFrameNanos { }
        runCatching { firstFocus.requestFocus() }
        pendingHeaderAccountFocus = false
    }

    // Root IPTV BackHandler: sits inside the NavHost destination so it takes priority over
    // NavHost's internal PredictiveBackHandler, while still yielding to inner screen handlers
    // (fullscreen live video, channel overlay, timeline travel, collapsed categories/grid).
    // Once back at the top level of TV / Films / Series / IPTV Hub, BACK opens the left sidebar.
    BackHandler(
        enabled = !liveFullscreen &&
            openCategoryId == null &&
            !showAccountPicker &&
            !showHeaderSortDialog &&
            !isSidebarExpanded &&
            onOpenSidebar != null
    ) {
        onOpenSidebar?.invoke()
    }

    // Per-tab focus targets so D-pad UP from the first content row lands back on the
    // active tab, and focusRestorer restores focus to it when returning to the header.
    val liveTab = remember { FocusRequester() }
    val moviesTab = remember { FocusRequester() }
    val seriesTab = remember { FocusRequester() }
    // Disabled content types (per-playlist Content & Categories) hide their tab entirely.
    val account = uiState.selectedAccount
    val liveAccounts = uiState.activeLiveAccounts
    val vodAccounts = uiState.activeVodAccounts
    val showLive = if (liveAccounts.isNotEmpty()) {
        liveAccounts.any { it.typeEnabled(XtreamAccount.TYPE_LIVE) }
    } else {
        account?.typeEnabled(XtreamAccount.TYPE_LIVE) != false
    }
    val showMovies = if (vodAccounts.isNotEmpty()) {
        vodAccounts.any { it.typeEnabled(XtreamAccount.TYPE_MOVIES) }
    } else {
        account?.typeEnabled(XtreamAccount.TYPE_MOVIES) != false
    }
    val showSeries = if (vodAccounts.isNotEmpty()) {
        vodAccounts.any { it.typeEnabled(XtreamAccount.TYPE_SERIES) }
    } else {
        account?.typeEnabled(XtreamAccount.TYPE_SERIES) != false
    }
    val activeSectionEnabled = when (fixedSection) {
        XtreamSection.LIVE -> showLive
        XtreamSection.MOVIES -> showMovies
        XtreamSection.SERIES -> showSeries
        null -> showLive || showMovies || showSeries
    }
    val selectedTabRequester = if (fixedSection != null) {
        firstFocus
    } else {
        when (uiState.section) {
            XtreamSection.LIVE -> liveTab
            XtreamSection.MOVIES -> moviesTab
            XtreamSection.SERIES -> seriesTab
        }
    }
    // With every type disabled (or in split mode) no tab requester is attached — restore focus to the account chip.
    val headerRestoreTarget = if (fixedSection == null && activeSectionEnabled) selectedTabRequester else firstFocus

    // Movies/Series tile -> native detail. (Live is handled by the TiViMate guide below.)
    val onActivate: (XtreamHubItem) -> Unit = remember(onOpenDetail) {
        { hit: XtreamHubItem -> hit.contentId?.let { onOpenDetail(it, hit.detailType) } }
    }

    // Empty state -> prompt to add a provider in Settings. The initial wait for the accounts store is
    // bounded too: past its deadline the page stops waiting (BoundedLoad).
    val pageStatus = rememberEffectiveLoadStatus(uiState.categoriesLoad)
    if (pageStatus !is LoadStatus.Loading && uiState.accounts.isEmpty()) {
        HubNoProviderState(
            hasConfiguredAccounts = uiState.hasConfiguredAccounts,
            firstFocus = firstFocus,
            onAddProvider = onAddProvider,
            onPairFromPhone = onPairFromPhone,
            onEnterSetupCode = onEnterSetupCode
        )
        return
    }

    val openCategory = openCategoryId?.let { id -> uiState.categories.firstOrNull { it.id == id } }
    if (openCategory != null) {
        HubCategoryPage(
            title = openCategory.name,
            rowKey = "${uiState.section}_${openCategory.id}",
            items = uiState.itemsByCategory[openCategory.id].orEmpty(),
            hasMore = uiState.hasMoreByCategory[openCategory.id] == true,
            portraitStyle = remember(uiState.posterCardWidthDp, uiState.posterCardHeightDp, uiState.posterCardCornerRadiusDp) {
                PosterCardDefaults.Style.copy(
                    width = uiState.posterCardWidthDp.dp * HUB_PORTRAIT_CARD_SCALE,
                    height = uiState.posterCardHeightDp.dp * HUB_PORTRAIT_CARD_SCALE,
                    cornerRadius = uiState.posterCardCornerRadiusDp.dp,
                )
            },
            landscapeStyle = remember(uiState.posterCardWidthDp, uiState.posterCardCornerRadiusDp) {
                val width = uiState.posterCardWidthDp.dp * HUB_LANDSCAPE_CARD_SCALE
                PosterCardDefaults.Style.copy(
                    width = width,
                    height = width / HUB_LANDSCAPE_CARD_ASPECT,
                    cornerRadius = uiState.posterCardCornerRadiusDp.dp,
                )
            },
            showLabels = uiState.posterLabelsEnabled,
            showImdbRatings = uiState.showImdbRatings,
            posterRatingSource = uiState.posterRatingSource,
            onNearEnd = { viewModel.loadMoreCategory(openCategory.id) },
            onActivate = onActivate,
            onBack = { openCategoryId = null },
        )
        return
    }

    val accountDisplayName = when {
        uiState.section == XtreamSection.LIVE -> {
            if (uiState.isMultiPlaylistLive) {
                val count = uiState.activeLiveAccounts.size
                val totalLive = uiState.liveEligibleAccounts.size.coerceAtLeast(count)
                if (count >= totalLive) {
                    stringResource(R.string.iptv_hub_all_playlists_count, count)
                } else {
                    stringResource(R.string.iptv_hub_selected_playlists_count, count)
                }
            } else {
                (uiState.activeLiveAccounts.firstOrNull() ?: uiState.selectedAccount)?.name
                    ?.let(com.nuvio.tv.core.iptv.PlaylistDisplayPolicy::displayName)
                    ?: stringResource(R.string.iptv_hub_account_fallback)
            }
        }
        uiState.isMultiPlaylistVod -> {
            val count = uiState.activeVodAccounts.size
            if (count >= uiState.accounts.size) {
                stringResource(R.string.iptv_hub_all_playlists_count, count)
            } else {
                stringResource(R.string.iptv_hub_selected_playlists_count, count)
            }
        }
        else -> (uiState.activeVodAccounts.firstOrNull() ?: uiState.selectedAccount)?.name
            ?.let(com.nuvio.tv.core.iptv.PlaylistDisplayPolicy::displayName)
            ?: stringResource(R.string.iptv_hub_account_fallback)
    }
    // In split TiviMate sidebar mode (fixedSection != null), the Live Guide and TiviMateVodBrowser
    // each provide full-bleed layout with an integrated playlist switcher in their left panel,
    // saving ~68dp of vertical space for channels & posters.
    val showTopHeader = !liveFullscreen && fixedSection == null
    val canMoveDownToCategories = uiState.section == XtreamSection.LIVE || uiState.categories.isNotEmpty()
    val tabDownFocus = if (canMoveDownToCategories) sectionContentFocus else null

    // When the left app sidebar closes (via RIGHT or OK on the same route), return focus to
    // wherever the user was before opening it (active category/poster/channel, or active tab)
    // instead of letting Compose drop focus onto the first top tab ("Live TV").
    LaunchedEffect(isSidebarExpanded, showTopHeader) {
        if (isSidebarExpanded) {
            focusedTabSection = null
            wasSidebarExpanded = true
            restoringFromSidebar = false
        } else if (wasSidebarExpanded) {
            wasSidebarExpanded = false
            focusedTabSection = null
            restoringFromSidebar = true
            if (showTopHeader && focusWasInHeader) {
                repeat(3) {
                    withFrameNanos { }
                    if (runCatching { headerRestoreTarget.requestFocus() }.isSuccess) {
                        restoringFromSidebar = false
                        return@LaunchedEffect
                    }
                }
                restoringFromSidebar = false
            } else {
                sidebarRestoreToken++
            }
        }
    }
    LaunchedEffect(restoringFromSidebar, sidebarRestoreToken) {
        if (!restoringFromSidebar) return@LaunchedEffect
        kotlinx.coroutines.delay(450L)
        restoringFromSidebar = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (liveFullscreen) Color.Black else TiviMateStyle.Background)
            .padding(top = if (showTopHeader) NuvioTheme.spacing.md else 0.dp),
    ) {
        if (showTopHeader) Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = HubRowStartPadding, end = HubRowStartPadding, bottom = NuvioTheme.spacing.sm)
                .onFocusChanged {
                    if (it.hasFocus && !suppressFocusSideEffects && returnVodCardId == null) {
                        focusWasInHeader = true
                    }
                }
                .focusRestorer(headerRestoreTarget),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
        ) {
            if (showLive) HubChip(stringResource(R.string.iptv_hub_tab_live), uiState.section == XtreamSection.LIVE, focusRequester = liveTab,
                downFocusRequester = tabDownFocus,
                onFocusChanged = { isFocused ->
                    if (isFocused) {
                        if (returnVodCardId == null && !suppressFocusSideEffects) {
                            focusedTabSection = XtreamSection.LIVE
                        }
                    } else if (focusedTabSection == XtreamSection.LIVE) {
                        focusedTabSection = null
                    }
                }) {
                focusedTabSection = null
                viewModel.selectSection(XtreamSection.LIVE)
            }
            if (showMovies) HubChip(stringResource(R.string.type_movies), uiState.section == XtreamSection.MOVIES, focusRequester = moviesTab,
                downFocusRequester = tabDownFocus,
                onFocusChanged = { isFocused ->
                    if (isFocused) {
                        if (returnVodCardId == null && !suppressFocusSideEffects) {
                            focusedTabSection = XtreamSection.MOVIES
                        }
                    } else if (focusedTabSection == XtreamSection.MOVIES) {
                        focusedTabSection = null
                    }
                }) {
                focusedTabSection = null
                viewModel.selectSection(XtreamSection.MOVIES)
            }
            if (showSeries) HubChip(stringResource(R.string.type_series), uiState.section == XtreamSection.SERIES, focusRequester = seriesTab,
                downFocusRequester = tabDownFocus,
                onFocusChanged = { isFocused ->
                    if (isFocused) {
                        if (returnVodCardId == null && !suppressFocusSideEffects) {
                            focusedTabSection = XtreamSection.SERIES
                        }
                    } else if (focusedTabSection == XtreamSection.SERIES) {
                        focusedTabSection = null
                    }
                }) {
                focusedTabSection = null
                viewModel.selectSection(XtreamSection.SERIES)
            }
            Spacer(Modifier.weight(1f))
            if (activeSectionEnabled) {
                val activeSearchQuery = if (uiState.section == XtreamSection.LIVE) {
                    liveSearchQuery
                } else {
                    uiState.vodSearchQuery
                }
                val searchChipLabel = when {
                    activeSearchQuery.isBlank() -> stringResource(R.string.nav_search)
                    activeSearchQuery.length > 22 -> activeSearchQuery.take(21) + "…"
                    else -> activeSearchQuery
                }
                HubChip(
                    label = searchChipLabel,
                    selected = activeSearchQuery.isNotBlank(),
                    focusRequester = headerSearchFocus,
                    downFocusRequester = tabDownFocus,
                    leadingIcon = Icons.Default.Search,
                    onClick = {
                        if (uiState.section == XtreamSection.LIVE) {
                            liveSearchTriggerToken++
                        } else {
                            vodSearchTriggerToken++
                        }
                    }
                )
            }
            HubChip(
                label = accountDisplayName,
                selected = false,
                focusRequester = firstFocus,
                downFocusRequester = tabDownFocus,
                showDropdownIcon = true,
                onClick = { showAccountPicker = true }
            )
            if (activeSectionEnabled && (uiState.section == XtreamSection.MOVIES || uiState.section == XtreamSection.SERIES)) {
                HubChip(
                    label = vodSortLabel(uiState.vodSortOrder),
                    selected = false,
                    focusRequester = headerSortFocus,
                    downFocusRequester = tabDownFocus,
                    leadingIcon = Icons.Default.SwapVert,
                    showDropdownIcon = true,
                    onClick = { showHeaderSortDialog = true }
                )
            }
        }

        // Live TV = TiviMate-style EPG guide; Movies/Series = TiviMate-style category + poster grid.
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onFocusChanged {
                    if (it.hasFocus && !suppressFocusSideEffects) {
                        focusWasInHeader = false
                        focusedTabSection = null
                    }
                }
        ) {
            val activeLiveIds = remember(uiState.activeLiveAccounts) {
                uiState.activeLiveAccounts.map { it.id }
            }
            val liveAccount = uiState.selectedAccount?.takeIf { it.id in activeLiveIds }
                ?: uiState.activeLiveAccounts.firstOrNull()
                ?: uiState.selectedAccount
            if (!activeSectionEnabled) {
                EmptyScreenState(
                    title = stringResource(R.string.iptv_hub_types_hidden_title),
                    subtitle = stringResource(R.string.iptv_hub_types_hidden_subtitle),
                    height = 320.dp
                )
            } else if (uiState.section == XtreamSection.LIVE && liveAccount != null) {
                LiveGuide(
                    account = liveAccount,
                    fullscreen = liveFullscreen,
                    onFullscreenChange = { liveFullscreen = it },
                    selectedTabRequester = if (showTopHeader) selectedTabRequester else null,
                    onPlayCatchUp = onPlayCatchUp,
                    onSwitchAccount = viewModel::selectAccount,
                    visibleAccountIds = activeLiveIds,
                    accountName = accountDisplayName,
                    showAccountHeader = !showTopHeader,
                    onOpenAccountPicker = { showAccountPicker = true },
                    autoFocusCategories = !showTopHeader,
                    externalCategoryFocus = if (showTopHeader) sectionContentFocus else null,
                    showInlineSearchChip = !showTopHeader,
                    externalSearchFocusRequester = if (showTopHeader) headerSearchFocus else null,
                    searchTriggerToken = liveSearchTriggerToken,
                    onSearchQueryChange = { liveSearchQuery = it },
                    suppressFocusSideEffects = suppressFocusSideEffects,
                    sidebarRestoreToken = sidebarRestoreToken,
                    onSidebarRestoreHandled = { restoringFromSidebar = false },
                )
            } else {
                TiviMateVodBrowser(
                    uiState = uiState,
                    heroPreviewFlow = viewModel.focusedHeroPreview,
                    accountName = accountDisplayName,
                    showAccountHeader = !showTopHeader,
                    onOpenAccountPicker = { showAccountPicker = true },
                    onSelectSortOrder = viewModel::setVodSortOrder,
                    onSearchVod = viewModel::searchVod,
                    onClearVodSearch = viewModel::clearVodSearch,
                    onActivate = { item ->
                        if (item.contentId != null) {
                            focusedTabSection = null
                            returnVodCardId = item.cardId
                            returnVodAwaitingDeparture = true
                            onActivate(item)
                        }
                    },
                    onFocusVodItem = viewModel::onFocusedVodItem,
                    onRetry = viewModel::retry,
                    onLoadCategory = viewModel::loadCategory,
                    onRetryCategory = viewModel::retryCategory,
                    onPrefetchCategory = viewModel::prefetchCategory,
                    onLoadMoreCategory = viewModel::loadMoreCategory,
                    returnCardId = returnVodCardId,
                    restoreReturnCard = returnVodCardId != null && !returnVodAwaitingDeparture,
                    onReturnFocusHandled = {
                        returnVodAwaitingDeparture = false
                        returnVodCardId = null
                    },
                    topUpFocusRequester = if (showTopHeader) selectedTabRequester else null,
                    autoFocusCategories = !showTopHeader,
                    categoryListFocusRequester = if (showTopHeader) sectionContentFocus else null,
                    showInlineSortChip = !showTopHeader,
                    externalSortFocusRequester = if (showTopHeader) headerSortFocus else null,
                    externalSearchFocusRequester = if (showTopHeader) headerSearchFocus else null,
                    searchTriggerToken = vodSearchTriggerToken,
                    suppressFocusSideEffects = suppressFocusSideEffects,
                    sidebarRestoreToken = sidebarRestoreToken,
                    onSidebarRestoreHandled = { restoringFromSidebar = false },
                )
            }
        }
    }

    if (showHeaderSortDialog) {
        VodSortDialog(
            currentOrder = uiState.vodSortOrder,
            onSelect = { selected ->
                viewModel.setVodSortOrder(selected)
                showHeaderSortDialog = false
                pendingHeaderSortFocus = true
            },
            onDismiss = {
                showHeaderSortDialog = false
                pendingHeaderSortFocus = true
            },
        )
    }

    if (showAccountPicker) {
        fun closeAccountPicker() {
            showAccountPicker = false
            if (showTopHeader) {
                pendingHeaderAccountFocus = true
            } else {
                restoringFromSidebar = true
                sidebarRestoreToken++
            }
        }
        val isLiveSection = uiState.section == XtreamSection.LIVE
        val pickerAccounts = remember(isLiveSection, uiState.orderedLiveEligibleAccounts, uiState.orderedVodAccounts) {
            if (isLiveSection) {
                uiState.orderedLiveEligibleAccounts.ifEmpty { uiState.orderedVodAccounts }
            } else {
                uiState.orderedVodAccounts
            }
        }
        val allowMultiSelect = pickerAccounts.size > 1
        if (allowMultiSelect) {
            val currentActiveIds = remember(isLiveSection, uiState.activeLiveAccounts, uiState.activeVodAccounts) {
                val active = if (isLiveSection) uiState.activeLiveAccounts else uiState.activeVodAccounts
                active.map { it.id }.toSet()
            }
            val initialOrder = remember(pickerAccounts) {
                pickerAccounts.map { it.id }
            }
            val allAccountIds = remember(initialOrder) {
                initialOrder.toSet()
            }
            val accountsById = remember(pickerAccounts) {
                pickerAccounts.associateBy { it.id }
            }
            var draftIds by remember(showAccountPicker, currentActiveIds) {
                mutableStateOf(currentActiveIds)
            }
            var draftOrder by remember(showAccountPicker, initialOrder) {
                mutableStateOf(initialOrder)
            }
            val applySelection: (Set<String>, List<String>) -> Unit = { ids, order ->
                if (ids.isNotEmpty()) {
                    if (isLiveSection) {
                        viewModel.selectLiveAccounts(ids, orderedIds = order)
                    } else {
                        viewModel.selectVodAccounts(ids, orderedIds = order)
                    }
                }
            }
            NuvioDialog(
                onDismiss = {
                    if (draftIds.isNotEmpty() && (draftIds != currentActiveIds || draftOrder != initialOrder)) {
                        applySelection(draftIds, draftOrder)
                    }
                    closeAccountPicker()
                },
                title = stringResource(R.string.iptv_hub_choose_provider),
                subtitle = stringResource(R.string.iptv_hub_playlists_multi_subtitle),
                scrollable = true,
            ) {
                com.nuvio.tv.ui.screens.settings.SettingsActionRow(
                    title = stringResource(R.string.iptv_hub_all_playlists),
                    subtitle = stringResource(R.string.iptv_hub_all_playlists_subtitle, pickerAccounts.size),
                    value = if (draftIds.size >= allAccountIds.size) stringResource(R.string.iptv_hub_provider_current) else null,
                    onClick = {
                        applySelection(allAccountIds, draftOrder)
                        closeAccountPicker()
                    },
                )
                draftOrder.forEachIndexed { index, accountId ->
                    val acc = accountsById[accountId] ?: return@forEachIndexed
                    val checked = acc.id in draftIds
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        com.nuvio.tv.ui.screens.settings.SettingsToggleRow(
                            title = com.nuvio.tv.core.iptv.PlaylistDisplayPolicy.displayName(acc.name),
                            subtitle = com.nuvio.tv.core.iptv.PlaylistDisplayPolicy.maskedUrl(acc.baseUrl), // T7
                            checked = checked,
                            onToggle = {
                                draftIds = if (checked) {
                                    if (draftIds.size > 1) draftIds - acc.id else draftIds
                                } else {
                                    draftIds + acc.id
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        PlaylistOrderIconButton(
                            icon = Icons.Default.KeyboardArrowUp,
                            contentDescription = stringResource(R.string.iptv_hub_playlist_move_up),
                            canMove = index > 0,
                            onClick = {
                                if (index > 0) {
                                    val updated = draftOrder.toMutableList()
                                    val moved = updated.removeAt(index)
                                    updated.add(index - 1, moved)
                                    draftOrder = updated
                                }
                            },
                        )
                        PlaylistOrderIconButton(
                            icon = Icons.Default.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.iptv_hub_playlist_move_down),
                            canMove = index < draftOrder.lastIndex,
                            onClick = {
                                if (index < draftOrder.lastIndex) {
                                    val updated = draftOrder.toMutableList()
                                    val moved = updated.removeAt(index)
                                    updated.add(index + 1, moved)
                                    draftOrder = updated
                                }
                            },
                        )
                    }
                }
                com.nuvio.tv.ui.screens.settings.SettingsActionRow(
                    title = stringResource(R.string.iptv_hub_apply_playlists, draftIds.size),
                    subtitle = null,
                    value = null,
                    onClick = {
                        applySelection(draftIds, draftOrder)
                        closeAccountPicker()
                    },
                )
                com.nuvio.tv.ui.screens.settings.SettingsActionRow(
                    title = stringResource(R.string.iptv_manage_playlists),
                    subtitle = null,
                    value = null,
                    onClick = { showAccountPicker = false; onManagePlaylists() },
                )
            }
        } else {
            NuvioDialog(
                onDismiss = { closeAccountPicker() },
                title = stringResource(R.string.iptv_hub_choose_provider),
                scrollable = true, // many providers must all be reachable — don't clip past the dialog height
            ) {
                com.nuvio.tv.ui.screens.settings.SettingsActionRow(
                    title = stringResource(R.string.iptv_manage_playlists),
                    subtitle = null, value = null,
                    onClick = { showAccountPicker = false; onManagePlaylists() }
                )
                uiState.accounts.forEach { acc ->
                    com.nuvio.tv.ui.screens.settings.SettingsActionRow(
                        title = com.nuvio.tv.core.iptv.PlaylistDisplayPolicy.displayName(acc.name),
                        subtitle = com.nuvio.tv.core.iptv.PlaylistDisplayPolicy.maskedUrl(acc.baseUrl), // T7
                        value = if (acc.id == uiState.selectedAccountId) stringResource(R.string.iptv_hub_provider_current) else null,
                        onClick = { viewModel.selectAccount(acc.id); closeAccountPicker() }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PlaylistOrderIconButton(
    icon: ImageVector,
    contentDescription: String,
    canMove: Boolean,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Card(
        onClick = { if (canMove) onClick() },
        modifier = Modifier
            .size(width = 44.dp, height = 56.dp)
            .onFocusChanged { focused = it.isFocused },
        shape = CardDefaults.shape(RoundedCornerShape(12.dp)),
        colors = CardDefaults.colors(
            containerColor = NuvioTheme.colors.BackgroundElevated,
            focusedContainerColor = NuvioTheme.colors.FocusBackground,
        ),
        border = CardDefaults.border(
            focusedBorder = Border(
                border = BorderStroke(2.dp, NuvioTheme.colors.FocusRing),
                shape = RoundedCornerShape(12.dp),
            ),
        ),
        scale = CardDefaults.scale(focusedScale = 1.04f),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .alpha(if (canMove) 1f else 0.3f),
            contentAlignment = Alignment.Center,
        ) {
            androidx.tv.material3.Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (focused) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextSecondary,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/**
 * The Movies/Series browse area below the header: Modern-home-parity category rails with shimmer
 * placeholders while loading, the shared [ErrorState]/[EmptyScreenState] for failures/emptiness.
 */
@Composable
private fun HubBrowseContent(
    uiState: XtreamHubUiState,
    onActivate: (XtreamHubItem) -> Unit,
    onRetry: () -> Unit,
    onLoadCategory: (String) -> Unit,
    onRetryCategory: (String) -> Unit,
    onPrefetchCategory: (String) -> Unit,
    onLoadMoreCategory: (String) -> Unit,
    onOpenCategory: (String) -> Unit,
    selectedTabRequester: FocusRequester
) {
    // The hub's card size derives from the SAME poster-size preference as Modern home, scaled by
    // Modern's catalog factors, so both surfaces resize together from Layout settings.
    val portraitStyle = remember(uiState.posterCardWidthDp, uiState.posterCardHeightDp, uiState.posterCardCornerRadiusDp) {
        PosterCardDefaults.Style.copy(
            width = uiState.posterCardWidthDp.dp * HUB_PORTRAIT_CARD_SCALE,
            height = uiState.posterCardHeightDp.dp * HUB_PORTRAIT_CARD_SCALE,
            cornerRadius = uiState.posterCardCornerRadiusDp.dp
        )
    }
    val landscapeStyle = remember(uiState.posterCardWidthDp, uiState.posterCardCornerRadiusDp) {
        val width = uiState.posterCardWidthDp.dp * HUB_LANDSCAPE_CARD_SCALE
        PosterCardDefaults.Style.copy(
            width = width,
            height = width / HUB_LANDSCAPE_CARD_ASPECT,
            cornerRadius = uiState.posterCardCornerRadiusDp.dp
        )
    }

    // The wait ends at the load's own deadline even if the work never returns (BoundedLoad).
    val pageStatus = rememberEffectiveLoadStatus(uiState.categoriesLoad)
    when {
        uiState.error != null -> ErrorState(message = uiState.error, onRetry = onRetry)
        pageStatus is LoadStatus.Failed && uiState.categories.isEmpty() ->
            ErrorState(message = stringResource(R.string.iptv_hub_error_timeout), onRetry = onRetry)
        pageStatus is LoadStatus.Loading && uiState.categories.isEmpty() -> HubSkeletonRows(cardStyle = portraitStyle)
        uiState.categories.isEmpty() -> EmptyScreenState(
            title = stringResource(R.string.iptv_hub_empty_title),
            subtitle = stringResource(R.string.iptv_hub_empty_subtitle)
        )
        else -> {
            val sharedShimmerOffsetState = rememberPlaceholderShimmerOffsetState(label = "hubRowShimmer")
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xl),
                contentPadding = PaddingValues(top = NuvioTheme.spacing.sm, bottom = NuvioTheme.spacing.xxxl)
            ) {
                itemsIndexed(uiState.categories, key = { _, it -> "${uiState.section}_${it.id}" }) { index, category ->
                    // Keyed on the account/section too: a category id that survives a section
                    // switch would otherwise keep its stale effect and never reload.
                    LaunchedEffect(uiState.selectedAccountId, uiState.section, category.id, uiState.catalogueGeneration) {
                        onLoadCategory(category.id)
                        // Give the next few rows a head start so they land with posters and names
                        // instead of shimmer. The view model caps how many of these can actually be
                        // in flight and drops the rest.
                        for (offset in 1..CATEGORY_PREFETCH_LOOKAHEAD) {
                            val next = uiState.categories.getOrNull(index + offset) ?: break
                            onPrefetchCategory(next.id)
                        }
                    }
                    val loaded = uiState.itemsByCategory.containsKey(category.id)
                    val items = uiState.itemsByCategory[category.id].orEmpty()
                    val rowStatus = rememberEffectiveLoadStatus(uiState.rowLoads[category.id] ?: LoadStatus.Idle)
                    if (!loaded && rowStatus is LoadStatus.Failed) {
                        // The row stays, with Retry: a failure used to read as "empty" and the row vanished.
                        HubFailedRow(
                            title = category.name,
                            cardStyle = portraitStyle,
                            onRetry = { onRetryCategory(category.id) },
                            upFocusRequester = if (index == 0) selectedTabRequester else null,
                        )
                    } else if (!loaded || items.isNotEmpty()) {
                        HubPosterRow(
                            title = category.name,
                            rowKey = "${uiState.section}_${category.id}",
                            items = items,
                            isLoading = !loaded,
                            hasMore = uiState.hasMoreByCategory[category.id] == true,
                            onNearEnd = { onLoadMoreCategory(category.id) },
                            portraitStyle = portraitStyle,
                            landscapeStyle = landscapeStyle,
                            showLabels = uiState.posterLabelsEnabled,
                            showImdbRatings = uiState.showImdbRatings,
                            posterRatingSource = uiState.posterRatingSource,
                            placeholderShimmerOffsetState = sharedShimmerOffsetState,
                            onActivate = onActivate,
                            onViewAll = { onOpenCategory(category.id) },
                            // First row routes UP to the active tab.
                            upFocusRequester = if (index == 0) selectedTabRequester else null
                        )
                    }
                }
            }
        }
    }
}

/**
 * One hub rail with the Modern home row metrics: 16sp SemiBold [MaterialTheme.typography.titleMedium]
 * header at the 52dp gutter with a 14dp bottom gap, 52dp rail content padding, 12dp item gap.
 * While loading it renders "placeholder://empty" previews, which [ContentCard] draws as the same
 * shimmer cards the home rows use.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
private fun HubPosterRow(
    title: String,
    rowKey: String,
    items: List<XtreamHubItem>,
    isLoading: Boolean,
    hasMore: Boolean = false,
    onNearEnd: (() -> Unit)? = null,
    portraitStyle: PosterCardStyle,
    landscapeStyle: PosterCardStyle,
    showLabels: Boolean,
    showImdbRatings: Boolean = true,
    posterRatingSource: com.nuvio.tv.domain.model.PosterRatingSource =
        com.nuvio.tv.domain.model.PosterRatingSource.CATALOG,
    placeholderShimmerOffsetState: State<Float>,
    onActivate: (XtreamHubItem) -> Unit,
    onViewAll: () -> Unit,
    upFocusRequester: FocusRequester? = null,
) {
    // Loading rows render shimmer placeholders through the same "placeholder://empty" contract
    // the home pipeline uses (HomeViewModelCatalogPipeline), so ContentCard shows its shimmer.
    val previews = remember(rowKey, items, isLoading) {
        if (isLoading && items.isEmpty()) {
            List(HUB_PLACEHOLDER_CARDS) { i ->
                MetaPreview(
                    id = "__placeholder_${rowKey}_$i",
                    type = ContentType.MOVIE,
                    name = " ",
                    poster = "placeholder://empty",
                    posterShape = PosterShape.POSTER,
                    background = null, logo = null, description = null,
                    releaseInfo = null, imdbRating = null, genres = emptyList()
                )
            }
        } else {
            items.map { it.toMetaPreview() }
        }
    }

    Column {
        val titleMediumStyle = MaterialTheme.typography.titleMedium
        val rowTitleStyle = remember(titleMediumStyle) { titleMediumStyle.copy(fontWeight = FontWeight.SemiBold) }
        val hasViewAll = !isLoading && previews.isNotEmpty()
        val viewAllFocusRequester = remember { FocusRequester() }
        val itemFocusRequesters = remember { mutableMapOf<Int, FocusRequester>() }
        val firstItemFocusRequester = itemFocusRequesters.getOrPut(0) { FocusRequester() }
        Row(
            modifier = Modifier.padding(start = HubRowStartPadding, bottom = HubRowTitleBottom),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
        ) {
            Text(
                text = title,
                style = rowTitleStyle,
                color = NuvioTheme.colors.TextPrimary,
            )
            if (hasViewAll) {
                HubHeaderSeeAllButton(
                    onClick = onViewAll,
                    focusRequester = viewAllFocusRequester,
                    upFocusRequester = upFocusRequester,
                    downFocusRequester = firstItemFocusRequester,
                )
            }
        }

        // Placeholder -> data swap replaces the LazyRow keys; if focus was sitting on a
        // placeholder it would be dropped mid-swap. Same rescue trick as CatalogRowSection:
        // notice the swap while the row has focus and re-request the first real card.
        val rowHasFocusRef = remember { mutableStateOf(false) }
        val wasPlaceholderRef = remember { mutableStateOf(previews.firstOrNull()?.id?.startsWith("__placeholder_") == true) }
        val isNowReal = previews.firstOrNull()?.id?.startsWith("__placeholder_") != true
        val needsFocusRescue = remember { mutableStateOf(false) }
        if (wasPlaceholderRef.value && isNowReal && rowHasFocusRef.value) {
            needsFocusRescue.value = true
        }
        wasPlaceholderRef.value = !isNowReal
        LaunchedEffect(needsFocusRescue.value) {
            if (!needsFocusRescue.value) return@LaunchedEffect
            repeat(15) {
                val ok = itemFocusRequesters[0]?.let { req ->
                    runCatching { req.requestFocus() }.isSuccess
                } == true
                if (ok) {
                    needsFocusRescue.value = false
                    return@LaunchedEffect
                }
                withFrameNanos { }
            }
            needsFocusRescue.value = false
        }

        // Left-align the focused card to the 52dp gutter while scrolling, like the Modern rows.
        val density = LocalDensity.current
        val defaultBringIntoViewSpec = LocalBringIntoViewSpec.current
        val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val horizontalBringIntoViewSpec = remember(density, defaultBringIntoViewSpec, isRtl) {
            val startPx = with(density) { HubRowStartPadding.roundToPx() }
            @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
            object : BringIntoViewSpec {
                override val scrollAnimationSpec: AnimationSpec<Float> =
                    defaultBringIntoViewSpec.scrollAnimationSpec

                override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                    val childSize = abs(size)
                    val childSmallerThanParent = childSize <= containerSize
                    if (isRtl) {
                        val initialTarget = containerSize - startPx.toFloat()
                        val targetForTrailingEdge =
                            if (childSmallerThanParent && initialTarget < childSize) childSize else initialTarget
                        return (offset + size) - targetForTrailingEdge
                    }
                    val target = startPx.toFloat()
                    val space = containerSize - target
                    val leading = if (childSmallerThanParent && space < childSize) containerSize - childSize else target
                    return offset - leading
                }
            }
        }

        CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalBringIntoViewSpec) {
            LazyRow(
                modifier = Modifier
                    .onFocusChanged { rowHasFocusRef.value = it.hasFocus }
                    .focusRestorer { itemFocusRequesters[0] ?: FocusRequester.Default }
                    .focusGroup(),
                contentPadding = PaddingValues(horizontal = HubRowStartPadding),
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
            ) {
                // Dedup by id before rendering: a provider can list the same stream_id twice in one
                // window, and a duplicate Compose key is a hard crash. Reference the deduped list for
                // the index/lastIndex logic too so the endless-scroll trigger stays consistent.
                val shownPreviews = previews.distinctBy { it.id }
                itemsIndexed(shownPreviews, key = { _, preview -> preview.id }) { index, preview ->
                    // Item-5 window append: composing the LAST loaded tile of a longer category
                    // pulls the next window in — endless-scroll inside the row.
                    if (hasMore && onNearEnd != null && index == shownPreviews.lastIndex) {
                        LaunchedEffect(rowKey, shownPreviews.size) { onNearEnd() }
                    }
                    val isPlaceholder = preview.id.startsWith("__placeholder_")
                    // ContentCard sizes LANDSCAPE cards from a fixed constant — hand it a
                    // POSTER-shaped item with landscape dimensions instead so live tiles track the
                    // Modern landscape variant sizing (and the user's card-size preference).
                    val isLandscape = preview.posterShape == PosterShape.LANDSCAPE
                    val cardItem = if (isLandscape) preview.copy(posterShape = PosterShape.POSTER) else preview
                    val requester = itemFocusRequesters.getOrPut(index) { FocusRequester() }
                    ContentCard(
                        item = cardItem,
                        posterCardStyle = if (isLandscape) landscapeStyle else portraitStyle,
                        showLabels = showLabels,
                        showImdbRatings = showImdbRatings,
                        posterRatingSource = posterRatingSource,
                        placeholderShimmerOffsetState = placeholderShimmerOffsetState,
                        focusRequester = requester,
                        onClick = {
                            if (!isPlaceholder) items.firstOrNull { it.cardId == preview.id }?.let(onActivate)
                        },
                        modifier = Modifier
                            .then(
                                if (hasViewAll || upFocusRequester != null) {
                                    Modifier.focusProperties {
                                        up = if (hasViewAll) viewAllFocusRequester else upFocusRequester!!
                                    }
                                } else Modifier
                            )
                            .then(
                                if (isPlaceholder && index > 0) {
                                    Modifier.focusProperties { canFocus = false }
                                } else Modifier
                            )
                    )
                }
            }
        }
    }
}

/**
 * A row whose fetch failed or timed out: its real title over ONE focusable tile, poster-sized so the rail
 * keeps its rhythm, that says it couldn't load and retries on OK. Focus is unmistakable (TV focus rule):
 * the fill brightens to the focus surface, the FocusRing border appears and the tile scales like a card.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun HubFailedRow(
    title: String,
    cardStyle: PosterCardStyle,
    onRetry: () -> Unit,
    upFocusRequester: FocusRequester?,
) {
    val titleMediumStyle = MaterialTheme.typography.titleMedium
    val rowTitleStyle = remember(titleMediumStyle) { titleMediumStyle.copy(fontWeight = FontWeight.SemiBold) }
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(cardStyle.cornerRadius)
    Column {
        Text(
            text = title,
            style = rowTitleStyle,
            color = NuvioTheme.colors.TextPrimary,
            modifier = Modifier.padding(start = HubRowStartPadding, bottom = HubRowTitleBottom),
        )
        Card(
            onClick = onRetry,
            modifier = Modifier
                .padding(start = HubRowStartPadding)
                .width(cardStyle.width)
                .height(cardStyle.height)
                .onFocusChanged { focused = it.isFocused }
                .then(upFocusRequester?.let { Modifier.focusProperties { up = it } } ?: Modifier),
            shape = CardDefaults.shape(shape = shape),
            colors = CardDefaults.colors(
                containerColor = NuvioTheme.colors.BackgroundCard,
                focusedContainerColor = NuvioTheme.colors.FocusBackground,
            ),
            border = CardDefaults.border(
                focusedBorder = Border(
                    border = BorderStroke(cardStyle.focusedBorderWidth, NuvioTheme.colors.FocusRing),
                    shape = shape,
                ),
            ),
            scale = CardDefaults.scale(focusedScale = cardStyle.focusedScale),
        ) {
            val contentColor = if (focused) NuvioTheme.colors.FocusContent else NuvioTheme.colors.TextSecondary
            Column(
                modifier = Modifier.fillMaxSize().padding(NuvioTheme.spacing.md),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(NuvioTheme.spacing.xl),
                )
                Spacer(Modifier.height(NuvioTheme.spacing.sm))
                Text(
                    text = stringResource(R.string.iptv_hub_row_failed),
                    style = MaterialTheme.typography.labelLarge,
                    color = contentColor,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun HubHeaderSeeAllButton(
    onClick: () -> Unit,
    focusRequester: FocusRequester,
    upFocusRequester: FocusRequester?,
    downFocusRequester: FocusRequester,
) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .focusRequester(focusRequester)
            .focusProperties { down = downFocusRequester }
            .then(
                upFocusRequester?.let { requester ->
                    Modifier.focusProperties { up = requester }
                } ?: Modifier,
            ),
        colors = ButtonDefaults.colors(
            containerColor = NuvioTheme.colors.BackgroundCard,
            contentColor = NuvioTheme.colors.TextSecondary,
            focusedContainerColor = NuvioTheme.colors.FocusBackground,
            focusedContentColor = NuvioTheme.colors.FocusContent,
        ),
        shape = ButtonDefaults.shape(RoundedCornerShape(NuvioTheme.radii.sm)),
        contentPadding = PaddingValues(
            horizontal = NuvioTheme.spacing.md,
            vertical = NuvioTheme.spacing.xs,
        ),
    ) {
        Text(
            text = stringResource(R.string.action_see_all),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun HubCategoryPage(
    title: String,
    rowKey: String,
    items: List<XtreamHubItem>,
    hasMore: Boolean,
    portraitStyle: PosterCardStyle,
    landscapeStyle: PosterCardStyle,
    showLabels: Boolean,
    showImdbRatings: Boolean = true,
    posterRatingSource: com.nuvio.tv.domain.model.PosterRatingSource =
        com.nuvio.tv.domain.model.PosterRatingSource.CATALOG,
    onNearEnd: () -> Unit,
    onActivate: (XtreamHubItem) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(items.isNotEmpty()) {
        if (items.isNotEmpty()) runCatching { firstFocus.requestFocus() }
    }
    Column(Modifier.fillMaxSize().padding(top = NuvioTheme.spacing.xl)) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = NuvioTheme.colors.TextPrimary,
            modifier = Modifier.padding(start = HubRowStartPadding, bottom = NuvioTheme.spacing.lg),
        )
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = portraitStyle.width + NuvioTheme.spacing.md),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = HubRowStartPadding,
                end = HubRowStartPadding,
                bottom = NuvioTheme.spacing.xxxl,
            ),
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xl),
        ) {
            gridItemsIndexed(
                items = items,
                key = { _, item -> item.cardId },
            ) { index, item ->
                if (hasMore && index == items.lastIndex) {
                    LaunchedEffect(rowKey, items.size) { onNearEnd() }
                }
                val preview = item.toMetaPreview()
                val landscape = preview.posterShape == PosterShape.LANDSCAPE
                ContentCard(
                    item = if (landscape) preview.copy(posterShape = PosterShape.POSTER) else preview,
                    posterCardStyle = if (landscape) landscapeStyle else portraitStyle,
                    showLabels = showLabels,
                    showImdbRatings = showImdbRatings,
                    posterRatingSource = posterRatingSource,
                    focusRequester = if (index == 0) firstFocus else null,
                    onClick = { onActivate(item) },
                )
            }
        }
    }
}

/**
 * Full-screen loading stand-in for the first category fetch (no titles known yet): shimmer title
 * bars over shimmer card rows at the exact rail metrics, so the real rows land without a shift.
 */
@Composable
private fun HubSkeletonRows(cardStyle: PosterCardStyle) {
    val shimmerOffsetState = rememberPlaceholderShimmerOffsetState(label = "hubSkeleton")
    val cardShape = RoundedCornerShape(cardStyle.cornerRadius)
    Column(verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xl)) {
        repeat(HUB_SKELETON_ROWS) {
            Column {
                Box(
                    modifier = Modifier
                        .padding(start = HubRowStartPadding, bottom = HubRowTitleBottom)
                        .width(160.dp)
                        .height(16.dp)
                        .clip(RoundedCornerShape(NuvioTheme.radii.xs))
                        .placeholderCardShimmer(
                            shimmerOffsetState = shimmerOffsetState,
                            backgroundColor = NuvioTheme.colors.SurfaceVariant
                        )
                )
                Row(
                    modifier = Modifier.padding(horizontal = HubRowStartPadding),
                    horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
                ) {
                    repeat(HUB_PLACEHOLDER_CARDS) {
                        Box(
                            modifier = Modifier
                                .width(cardStyle.width)
                                .height(cardStyle.height)
                                .clip(cardShape)
                                .placeholderCardShimmer(
                                    shimmerOffsetState = shimmerOffsetState,
                                    backgroundColor = NuvioTheme.colors.BackgroundCard
                                )
                        )
                    }
                }
            }
        }
    }
}

/** "No IPTV provider yet": the shared empty-state visuals plus the two provider-adding actions. */
@Composable
private fun HubNoProviderState(
    hasConfiguredAccounts: Boolean,
    firstFocus: FocusRequester,
    onAddProvider: () -> Unit,
    onPairFromPhone: () -> Unit,
    onEnterSetupCode: () -> Unit
) {
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        EmptyScreenState(
            title = if (hasConfiguredAccounts) "No IPTV playlists enabled" else stringResource(R.string.iptv_hub_no_provider_title),
            subtitle = if (hasConfiguredAccounts) "Your playlists are still saved. Check Sources on this device or manage their account settings." else stringResource(R.string.iptv_hub_no_provider_subtitle),
            icon = Icons.Default.LiveTv,
            height = 240.dp
        )
        Spacer(Modifier.height(NuvioTheme.spacing.lg))
        Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
            HubActionButton(
                text = if (hasConfiguredAccounts) "Sources on this device" else stringResource(R.string.iptv_hub_add_provider),
                focusRequester = firstFocus,
                onClick = if (hasConfiguredAccounts) ({ com.nuvio.tv.core.sources.DeviceSources.showSettings.value = true }) else onAddProvider
            )
            if (hasConfiguredAccounts) HubActionButton(text = "Manage playlists", onClick = onAddProvider)
            else {
            // Typing on a TV is painful (and the TV may be signed out) — offer the phone-pairing
            // path as an equal-weight alternative right on the empty state (P5).
            HubActionButton(
                text = stringResource(R.string.iptv_pairing_entry_title),
                onClick = onPairFromPhone
            )
            // Step 2: a provider's setup code, right on the empty state.
            HubActionButton(
                text = stringResource(R.string.iptv_setup_entry_title),
                onClick = onEnterSetupCode
            )
            }
        }
    }
}

/** The app's standard button treatment (matches ErrorState's Retry): card fill, Primary on focus. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun HubActionButton(
    text: String,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null
) {
    Button(
        onClick = onClick,
        modifier = focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier,
        colors = ButtonDefaults.colors(
            containerColor = NuvioTheme.colors.BackgroundCard,
            contentColor = NuvioTheme.colors.TextPrimary,
            focusedContainerColor = NuvioTheme.colors.FocusBackground,
            focusedContentColor = NuvioTheme.colors.FocusContent
        ),
        shape = ButtonDefaults.shape(RoundedCornerShape(NuvioTheme.radii.md))
    ) {
        Text(text)
    }
}

private fun XtreamHubItem.toMetaPreview(): MetaPreview = MetaPreview(
    id = cardId,
    type = if (isLive) ContentType.TV else ContentType.MOVIE,
    name = name,
    poster = poster,
    posterShape = if (isLive) PosterShape.LANDSCAPE else PosterShape.POSTER,
    background = null, logo = null, description = null, releaseInfo = null,
    imdbRating = imdbRating, genres = emptyList(),
    tmdbId = tmdbId,
    posterImdbRating = posterImdbRating,
    posterTmdbRating = posterTmdbRating,
)

/**
 * Header control for the provider picker + section tabs. Section tabs switch on FOCUS
 * (TiViMate-style) — arrow onto a tab and it selects, no OK needed; OK/click still works.
 *
 * Speaks the sidebar's dialect ([SidebarNavigation]) rather than a header vocabulary of its own:
 * nothing is drawn at rest, the active section takes a soft neutral fill, and focus takes a solid
 * accent fill. No outlined capsules around idle controls and no underline bar — neither idiom
 * exists anywhere else in the app, and together they were what made this screen read as a
 * different product bolted on.
 *
 * Focus and selection stay visually distinct (hard product rule), and now differ by *surface*
 * rather than by alpha of the same colour — see [hubChipSurface].
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun HubChip(
    label: String,
    selected: Boolean,
    focusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    onFocusChanged: ((Boolean) -> Unit)? = null,
    leadingIcon: ImageVector? = null,
    showDropdownIcon: Boolean = false,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val latestOnFocusChanged by rememberUpdatedState(onFocusChanged)
    // The sidebar's nav-item radius, not a full pill: the hub is app navigation, so it should
    // look like the app's navigation.
    val chipShape = NuvioTheme.shapes.button
    val surface = hubChipSurface(selected = selected, focused = focused)
    val containerColor = when (surface) {
        HubChipSurface.AccentFill -> NuvioTheme.colors.Primary
        HubChipSurface.SoftFill -> NuvioTheme.colors.FocusBackground
        HubChipSurface.None -> Color.Transparent
    }
    val contentColor = when (surface) {
        HubChipSurface.AccentFill -> NuvioTheme.colors.OnPrimary
        HubChipSurface.SoftFill -> NuvioTheme.colors.TextPrimary
        HubChipSurface.None -> NuvioTheme.colors.TextSecondary
    }
    Card(
        onClick = onClick,
        modifier = Modifier
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .then(downFocusRequester?.let { req -> Modifier.focusProperties { down = req } } ?: Modifier)
            .onFocusChanged { state ->
                val nowFocused = state.isFocused
                if (nowFocused != focused) {
                    focused = nowFocused
                    latestOnFocusChanged?.invoke(nowFocused)
                }
            },
        shape = CardDefaults.shape(shape = chipShape),
        colors = CardDefaults.colors(
            containerColor = containerColor,
            focusedContainerColor = NuvioTheme.colors.Primary
        ),
        border = CardDefaults.border(
            border = Border.None,
            focusedBorder = Border.None
        ),
        scale = CardDefaults.scale(focusedScale = 1.02f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = NuvioTheme.spacing.lg, vertical = NuvioTheme.spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = contentColor
            )
            if (showDropdownIcon) {
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(NuvioTheme.spacing.lg)
                )
            }
        }
    }
}

// Modern home's rail metrics (ModernHomeRowsList/ModernHomeRows) — the hub mirrors them exactly.
private val HubRowStartPadding = 52.dp
private val HubRowTitleBottom = 14.dp
// Modern home's card-size derivation (ModernHomeContent): poster-size preference x catalog scale.
private const val HUB_PORTRAIT_CARD_SCALE = 0.84f * 1.08f
private const val HUB_LANDSCAPE_CARD_SCALE = 1.24f * 1.34f
private const val HUB_LANDSCAPE_CARD_ASPECT = 1.77f
private const val HUB_PLACEHOLDER_CARDS = 8
private const val HUB_SKELETON_ROWS = 3

/**
 * How many rows past the one that just composed get their items fetched early. Deliberately small:
 * category responses are large, so the win (rows arriving filled in) has to stay cheap. The hard
 * bounds live in XtreamHubViewModel, which caps concurrent fetches and drops prefetches once
 * enough are outstanding.
 */
private const val CATEGORY_PREFETCH_LOOKAHEAD = 3
