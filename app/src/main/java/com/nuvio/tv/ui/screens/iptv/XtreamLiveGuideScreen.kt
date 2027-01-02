package com.nuvio.tv.ui.screens.iptv


import com.nuvio.tv.core.picture.VideoZoom
import com.nuvio.tv.core.picture.VideoZoomPolicy
import com.nuvio.tv.core.picture.aspectModeLabel
import com.nuvio.tv.core.picture.nextAspectMode
import com.nuvio.tv.ui.components.player.VideoZoomDialog
import com.nuvio.tv.ui.screens.player.clean.live.LiveAspectIndicator
import androidx.activity.compose.BackHandler
import android.widget.FrameLayout
import com.nuvio.tv.playback.core.ContentType
import com.nuvio.tv.playback.core.ProviderCatchUpWindow
import com.nuvio.tv.playback.core.ProviderPlaybackSelection
import com.nuvio.tv.playback.core.ProviderSelectionId
import com.nuvio.tv.playback.core.ProviderSourceType
import com.nuvio.tv.playback.core.VideoDimensions
import com.nuvio.tv.playback.live.LiveZapDirection
import com.nuvio.tv.playback.ui.LivePlaybackUiErrorCode
import com.nuvio.tv.playback.core.PlaybackTrackCatalog
import com.nuvio.tv.playback.ui.LivePlaybackUiStatusCode
import com.nuvio.tv.ui.components.player.PlayerControlsTiming
import com.nuvio.tv.ui.screens.player.clean.live.LiveControlsOverlay
import com.nuvio.tv.ui.screens.player.PlayerScrubRates
import com.nuvio.tv.ui.screens.player.clean.live.LiveControlsPolicy
import com.nuvio.tv.ui.screens.player.clean.live.LiveOkPressGate
import com.nuvio.tv.ui.screens.player.clean.live.LiveOverlayActions
import com.nuvio.tv.ui.screens.player.clean.live.LiveOverlayInfo
import com.nuvio.tv.ui.screens.player.clean.live.LivePanel
import com.nuvio.tv.ui.screens.player.clean.live.LiveStreamInfoDialog
import com.nuvio.tv.ui.screens.player.clean.live.LiveTrackChoices
import com.nuvio.tv.ui.screens.player.clean.live.LiveTrackDialog
import com.nuvio.tv.ui.util.findActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.rememberCoroutineScope
import com.nuvio.tv.core.iptv.GuideDisplayPreferences
import com.nuvio.tv.core.iptv.GuideLayoutPreset
import com.nuvio.tv.core.iptv.LoadStatus
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.annotation.StringRes
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nuvio.tv.R
import com.nuvio.tv.core.iptv.XtreamAccount
import com.nuvio.tv.core.iptv.XtreamItemRegistry
import com.nuvio.tv.core.iptv.XtreamProgram
import com.nuvio.tv.ui.components.EmptyScreenState
import com.nuvio.tv.ui.components.ErrorState
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.components.NuvioUndoToast
import com.nuvio.tv.ui.components.placeholderCardShimmer
import com.nuvio.tv.ui.components.rememberPlaceholderShimmerOffsetState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.CircularProgressIndicator
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.screens.player.clean.CleanLivePlayerUiPolicy
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

/**
 * TiViMate-style catalogue/EPG guide rendered around one clean live host. Compose passes stable
 * content ids only; the clean owner controls playback, recovery, surfaces, and profile changes.
 */
@Composable
fun LiveGuide(
    account: XtreamAccount,
    fullscreen: Boolean,
    onFullscreenChange: (Boolean) -> Unit,
    selectedTabRequester: FocusRequester? = null,
    /**
     * Launches a catch-up replay in the full player. Catch-up does NOT play in the guide's preview
     * surface: the three behaviours a recording must not have (channel zapping, live-edge resume,
     * channel-zap recovery) and the scrub bar all live in PlayerScreen, so the flag that turns them
     * off has to be carried there.
     */
    onPlayCatchUp: (url: String, title: String, contentId: String, startMs: Long, endMs: Long) -> Unit = { _, _, _, _, _ -> },
    /** F03: an All-favorites channel of another playlist was chosen — switch the guide to [accountId]. */
    onSwitchAccount: (accountId: String) -> Unit = {},
    visibleAccountIds: List<String>? = null,
    accountName: String = "",
    showAccountHeader: Boolean = false,
    onOpenAccountPicker: (() -> Unit)? = null,
    autoFocusCategories: Boolean = false,
    externalCategoryFocus: FocusRequester? = null,
    showInlineSearchChip: Boolean = false,
    externalSearchFocusRequester: FocusRequester? = null,
    searchTriggerToken: Int = 0,
    onSearchQueryChange: (String) -> Unit = {},
    suppressFocusSideEffects: Boolean = false,
    sidebarRestoreToken: Int = 0,
    onSidebarRestoreHandled: () -> Unit = {},
    viewModel: XtreamLiveGuideViewModel = hiltViewModel(),
) {
    val playbackViewModel: CleanLiveGuidePlaybackViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val favoriteIds by viewModel.favoriteLiveIds.collectAsStateWithLifecycle()
    val guideDirectFullscreen by viewModel.guideDirectFullscreen.collectAsStateWithLifecycle()
    val appContext = LocalContext.current.applicationContext
    val displayPreferences = remember(appContext) { GuideDisplayPreferences(appContext) }
    val guideLayout by displayPreferences.layout.collectAsStateWithLifecycle(initialValue = GuideLayoutPreset.DEFAULT)
    val displayScope = rememberCoroutineScope()
    var layoutPickerOpen by remember { mutableStateOf(false) }
    val previewPaneHeight = guideLayout.previewHeightDp.dp

    // Keyed on the whole account (not just id) so option edits (category selections) re-filter.
    LaunchedEffect(account, displayPreferences) {
        displayPreferences.hiddenCategories.collect { hidden ->
            viewModel.setHiddenShortcutCategories(hidden)
            viewModel.setAccount(account)
        }
    }
    LaunchedEffect(visibleAccountIds) {
        viewModel.setVisibleAccountIds(visibleAccountIds)
    }

    // Minute tick drives the now-progress bar and rolls the timeline window at half-hour marks.
    val nowMs by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(60_000)
            value = System.currentTimeMillis()
        }
    }
    LaunchedEffect(nowMs) { viewModel.onMinuteTick(nowMs) }
    val windowStartMs = uiState.windowStartMs

    // RIGHT from a category must land on the channel list — without this, focus search looks
    // rightward at the (non-focusable) preview pane and jumps up to the tabs instead.
    val channelListFocus = remember { FocusRequester() }

    // Moving right off the category list hands the whole width to the guide: the category column
    // collapses instantaneously (zero per-frame relayout jank on constrained Fire TV hardware) and
    // the timeline gains roughly two more half-hour columns. LEFT brings it back.
    // Keep categoryListState and per-category FocusRequesters hoisted outside `if (!inCategory)`
    // so collapsing/re-expanding the column preserves scroll position and returns focus to the
    // exact active category instead of resetting to row 0.
    val categoryListFocus = remember { FocusRequester() }
    val categoryListState = rememberLazyListState()
    val sidebarFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    var expandedAccountIds by remember { mutableStateOf(setOf(account.id)) }
    LaunchedEffect(account.id, visibleAccountIds) {
        val pruned = visibleAccountIds?.let { allowed -> expandedAccountIds.filterTo(HashSet()) { it in allowed } }
            ?: expandedAccountIds
        expandedAccountIds = pruned + account.id
    }
    var inCategory by remember(uiState.selectedCategoryId) { mutableStateOf(false) }
    var pendingCategoryFocus by remember { mutableStateOf(false) }
    val categoryColWidth = if (inCategory) 0.dp else CATEGORY_COL_WIDTH
    val sidebarCategories = remember(uiState.categories) {
        uiState.categories.filter { it.special != GuideSpecial.SEARCH }
    }
    val isMultiPlaylistLive = remember(uiState.playlistSections, account.id) {
        uiState.playlistSections.size > 1 && uiState.playlistSections.any { it.accountId == account.id }
    }
    val liveSidebarEntries = remember(isMultiPlaylistLive, uiState.playlistSections, sidebarCategories, expandedAccountIds, account.id) {
        if (!isMultiPlaylistLive) {
            emptyList()
        } else {
            buildList<LiveSidebarEntry> {
                sidebarCategories.firstOrNull { it.special == GuideSpecial.ALL_FAVORITES }?.let { allFav ->
                    add(LiveSidebarEntry.TopShortcut(allFav))
                }
                uiState.playlistSections.forEach { section ->
                    val isActive = section.accountId == account.id
                    val expanded = section.accountId in expandedAccountIds
                    add(LiveSidebarEntry.PlaylistHeader(section = section, isActive = isActive, expanded = expanded))
                    if (expanded) {
                        if (section.categories.isNotEmpty()) {
                            section.categories.forEach { cat ->
                                add(
                                    LiveSidebarEntry.CategoryItem(
                                        accountId = section.accountId,
                                        category = cat,
                                        isActiveAccount = isActive,
                                    ),
                                )
                            }
                        } else if (!isActive && (section.loadStatus is LoadStatus.Loading || section.loadStatus is LoadStatus.Failed)) {
                            add(LiveSidebarEntry.StatusRow(accountId = section.accountId, loadStatus = section.loadStatus))
                        }
                    }
                }
            }
        }
    }
    val selectedSidebarKey = remember(isMultiPlaylistLive, uiState.selectedCategoryId, account.id) {
        val selectedId = uiState.selectedCategoryId?.takeIf { it != XtreamLiveGuideViewModel.SEARCH_ID }
        if (!isMultiPlaylistLive) {
            selectedId
        } else {
            when (selectedId) {
                XtreamLiveGuideViewModel.ALL_FAVORITES_ID -> "top:$selectedId"
                null -> "hdr:${account.id}"
                else -> "cat:${account.id}:$selectedId"
            }
        }
    }
    fun requestSelectedCategoryFocus(): Boolean {
        val primary = selectedSidebarKey?.let { sidebarFocusRequesters[it] }
        val fallback = if (isMultiPlaylistLive) {
            sidebarFocusRequesters["hdr:${account.id}"]
                ?: liveSidebarEntries.firstOrNull()?.itemKey?.let { sidebarFocusRequesters[it] }
        } else {
            sidebarCategories.firstOrNull()?.id?.let { sidebarFocusRequesters[it] }
        }
        return (primary != null && primary.requestFocusOrFalse()) ||
            (fallback != null && fallback.requestFocusOrFalse()) ||
            categoryListFocus.requestFocusOrFalse()
    }
    val latestOnSidebarRestoreHandled by rememberUpdatedState(onSidebarRestoreHandled)
    LaunchedEffect(
        pendingCategoryFocus,
        inCategory,
        selectedSidebarKey,
        isMultiPlaylistLive,
        liveSidebarEntries.size,
        sidebarCategories.size,
    ) {
        val hasItems = if (isMultiPlaylistLive) liveSidebarEntries.isNotEmpty() else sidebarCategories.isNotEmpty()
        if (!pendingCategoryFocus || inCategory || !hasItems) return@LaunchedEffect
        val targetIndex = if (isMultiPlaylistLive) {
            liveSidebarEntries.indexOfFirst { it.itemKey == selectedSidebarKey }.coerceAtLeast(0)
        } else {
            sidebarCategories.indexOfFirst { it.id == uiState.selectedCategoryId }.coerceAtLeast(0)
        }
        withFrameNanos { }
        if (categoryListState.layoutInfo.visibleItemsInfo.none { it.index == targetIndex }) {
            categoryListState.scrollToItem(targetIndex)
        }
        GuideFocusRequestLoop.requestUntilLanded {
            requestSelectedCategoryFocus()
        }
        pendingCategoryFocus = false
        latestOnSidebarRestoreHandled()
    }
    fun exitCategory() {
        inCategory = false
        pendingCategoryFocus = true
    }
    // focusRestorer with no saved child fails the enter and focus wanders — fall back to row 1.
    val firstChannelFocus = remember { FocusRequester() }
    val returnToNowFocus = remember { FocusRequester() }
    val channelListState = rememberLazyListState()
    // Requester identity belongs to the channel, not to whichever row is currently focused.
    // Rebinding it during the Undo handoff can make LazyColumn restore its fallback row.
    val channelRowRequesters = remember(account.id) { mutableMapOf<String, FocusRequester>() }
    fun requestFocusedChannel(): Boolean = uiState.focusedChannel?.entityId
        ?.let { channelRowRequesters[it]?.requestFocusOrFalse() } == true
    val distinctChannels = remember(uiState.channels) { uiState.channels.distinctBy { it.contentId } }
    val channelById = remember(distinctChannels) { distinctChannels.associateBy { it.contentId } }
    var lastHandledSidebarRestoreToken by remember { mutableIntStateOf(sidebarRestoreToken) }
    LaunchedEffect(sidebarRestoreToken) {
        if (sidebarRestoreToken == lastHandledSidebarRestoreToken) return@LaunchedEffect
        lastHandledSidebarRestoreToken = sidebarRestoreToken
        if (fullscreen) {
            latestOnSidebarRestoreHandled()
        } else if (inCategory) {
            val focusedEntityId = uiState.focusedChannel?.entityId
            withFrameNanos { }
            if (focusedEntityId != null) {
                val index = distinctChannels.indexOfFirst { it.entityId == focusedEntityId }
                if (index >= 0 && channelListState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
                    channelListState.scrollToItem(index)
                }
            }
            GuideFocusRequestLoop.requestUntilLanded {
                requestFocusedChannel() || firstChannelFocus.requestFocusOrFalse() || channelListFocus.requestFocusOrFalse()
            }
            latestOnSidebarRestoreHandled()
        } else {
            pendingCategoryFocus = true
        }
    }
    var pendingRestoreEntityId by remember(account.id, uiState.selectedCategoryId) { mutableStateOf<String?>(null) }
    LaunchedEffect(pendingRestoreEntityId, distinctChannels) {
        val origin = pendingRestoreEntityId ?: return@LaunchedEffect
        val index = distinctChannels.indexOfFirst { it.entityId == origin }
        if (index < 0) return@LaunchedEffect // The overlay projection has not restored it yet.
        channelListState.scrollToItem(index)
        // Let the removed toast and restored lazy item settle before retiring the intent.
        // The permanent requester survives the intent being cleared. Keep asking until the row
        // really takes focus (a slow stick needs more than a few frames); if it never does, the
        // channel list takes it so focus does not rest on the group pill.
        val landed = GuideFocusRequestLoop.requestUntilLanded {
            channelRowRequesters[origin]?.requestFocusOrFalse() == true
        }
        if (!landed) channelListFocus.requestFocusOrFalse()
        pendingRestoreEntityId = null
    }

    // Focus inside the timeline: which channel's cells the cursor is in, and which edge to restore
    // to after the window scrolls (the cell that was focused no longer exists once it rebuilds).
    var timelineChannelId by remember { mutableStateOf<String?>(null) }
    var inspectedProgramme by remember { mutableStateOf<XtreamProgram?>(null) }
    val awayFromNow = !GuideTimeTravel.isAtLiveEdge(windowStartMs, nowMs)
    LaunchedEffect(uiState.focusedChannelId, windowStartMs) { inspectedProgramme = null }
    var pendingEdgeFocus by remember { mutableStateOf(0) }
    // The window that page left from: the landing waits until the window has actually moved off it
    // (it arrives from the ViewModel a frame or more after the key).
    var pendingEdgeFromWindowMs by remember { mutableStateOf<Long?>(null) }
    val leadingCellFocus = remember { FocusRequester() }
    val trailingCellFocus = remember { FocusRequester() }
    // The timeline row's own strip: where the cursor waits when the window holds nothing to press
    // (the future, or the past of a channel with no archive), so LEFT/RIGHT keep travelling (B114).
    val timelineStripFocus = remember { FocusRequester() }
    // Shown only for the airing programme on an archive channel — the one state with two
    // reasonable destinations (see GuideCellIntent).
    var startOverSelection by remember(account.id) { mutableStateOf<Pair<GuideChannel, XtreamProgram>?>(null) }
    var replayCategoryId by remember(account.id) { mutableStateOf<String?>(null) }
    // F03: MENU on a favourite or a pinned channel: Move up / Move down / Remove or Hide.
    var channelMenuAsk by remember { mutableStateOf<Pair<GuideChannel, List<GuideChannelMenuPolicy.Action>>?>(null) }
    // F01: the channel-search keyboard dialog.
    var searchDialogOpen by remember { mutableStateOf(false) }
    var pendingSearchResultsFocus by remember { mutableStateOf(false) }
    val guideSearchFocus = remember { FocusRequester() }
    var lastHandledSearchTriggerToken by remember { mutableIntStateOf(searchTriggerToken) }
    LaunchedEffect(searchTriggerToken) {
        if (searchTriggerToken == lastHandledSearchTriggerToken) return@LaunchedEffect
        lastHandledSearchTriggerToken = searchTriggerToken
        searchDialogOpen = true
    }
    val latestOnSearchQueryChange by rememberUpdatedState(onSearchQueryChange)
    LaunchedEffect(uiState.searchQuery) {
        latestOnSearchQueryChange(uiState.searchQuery)
    }
    LaunchedEffect(pendingSearchResultsFocus, uiState.selectedCategoryId, uiState.channels, uiState.channelsLoad) {
        if (!pendingSearchResultsFocus) return@LaunchedEffect
        if (uiState.selectedCategoryId != XtreamLiveGuideViewModel.SEARCH_ID) {
            pendingSearchResultsFocus = false
            return@LaunchedEffect
        }
        if (uiState.channelsLoad is com.nuvio.tv.core.iptv.LoadStatus.Loading) return@LaunchedEffect
        if (uiState.channels.isNotEmpty()) {
            withFrameNanos { }
            if (channelListFocus.requestFocusOrFalse()) {
                inCategory = true
            }
        }
        pendingSearchResultsFocus = false
    }

    // The replay player is a separate destination, so its return target must survive disposal.
    var replayOriginChannelId by rememberSaveable(account.id) { mutableStateOf<String?>(null) }
    var returningFromReplay by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        returningFromReplay = replayOriginChannelId != null
    }
    LaunchedEffect(returningFromReplay, uiState.channels, uiState.channelsLoad) {
        if (!returningFromReplay) return@LaunchedEffect
        val origin = replayOriginChannelId ?: return@LaunchedEffect
        val channel = uiState.channels.firstOrNull { it.contentId == origin }
        val entityId = channel?.entityId?.takeIf { it.isNotBlank() }
        if (entityId != null) {
            pendingRestoreEntityId = entityId
        } else if (uiState.channelsLoad == com.nuvio.tv.core.iptv.LoadStatus.Loaded ||
            uiState.channelsLoad == com.nuvio.tv.core.iptv.LoadStatus.Empty
        ) {
            channelListFocus.requestFocusOrFalse()
        } else {
            return@LaunchedEffect
        }
        returningFromReplay = false
        replayOriginChannelId = null
    }

    val replayLaunch = uiState.replayLaunch
    LaunchedEffect(replayLaunch) {
        val launch = replayLaunch ?: return@LaunchedEffect
        replayOriginChannelId = launch.originChannelContentId
        viewModel.consumeReplayLaunch()
        onPlayCatchUp(launch.url, launch.title, launch.contentId, launch.programmeStartMs, launch.programmeEndMs)
    }

    // Restore the cursor to the window's new edge after travelling, so holding LEFT keeps going.
    LaunchedEffect(windowStartMs, pendingEdgeFocus) {
        // Run on the OLD window, this refocused the departing cell, which then left with the window
        // and dropped the cursor on row 1 (Onn). See GuideTimelineNavPolicy.landingDue.
        if (!GuideTimelineNavPolicy.landingDue(pendingEdgeFocus, pendingEdgeFromWindowMs, windowStartMs)) {
            return@LaunchedEffect
        }
        val target = if (pendingEdgeFocus < 0) leadingCellFocus else trailingCellFocus
        // The new window can hold nothing actionable (the future, or the past of a channel with no
        // archive). The cursor then holds the row's strip and stays in time, so the next LEFT/RIGHT
        // keeps travelling — dropping it on the channel row made the next RIGHT reset the guide to
        // now, which is how travel read as impossible (B114). See GuideTimelineNavPolicy.
        if (!target.requestFocusOrFalse() && !timelineStripFocus.requestFocusOrFalse()) {
            requestFocusedChannel()
            timelineChannelId = null
        }
        pendingEdgeFocus = 0
        pendingEdgeFromWindowMs = null
    }

    // BACK leaves the timeline (and returns the guide to now) before it collapses fullscreen or
    // exits the guide — LEFT/RIGHT are spent on travelling, so BACK is the way out.
    fun leaveTimelineToNow() {
        timelineChannelId = null
        inspectedProgramme = null
        startOverSelection = null
        viewModel.resetWindowToLive()
        if (!requestFocusedChannel()) {
            firstChannelFocus.requestFocusOrFalse()
        }
    }
    // The timeline's cells answer BACK themselves (Compose turns a BACK on a cell into
    // FocusDirection.Exit before any BackHandler sees it); this covers the cursor on the row itself.
    BackHandler(enabled = !fullscreen && (timelineChannelId != null || awayFromNow)) { leaveTimelineToNow() }

    // ...and then BACK unwinds the category depth before it leaves the guide. Entering a category
    // is now a navigation step (the column collapses), so BACK has to undo that step rather than
    // exiting the screen from underneath it. Guarded against the timeline handler above (and
    // against fullscreen, whose own handler collapses the video) so exactly one is ever enabled.
    BackHandler(enabled = !fullscreen && timelineChannelId == null && !awayFromNow && inCategory) {
        exitCategory()
    }

    // Moving off the row (DOWN out of the timeline lands on the next channel) leaves the old row's
    // cells focusable behind the cursor — clear the timeline when the focused channel changes.
    LaunchedEffect(uiState.focusedChannelId) {
        if (timelineChannelId != null && timelineChannelId != uiState.focusedChannelId) {
            timelineChannelId = null
        }
    }

    val playbackState by playbackViewModel.state.collectAsStateWithLifecycle()
    val readyPlayback = playbackState as? CleanLiveGuidePlaybackState.Ready
    val playbackUi = readyPlayback?.presentation
    val isReplayPlaying = readyPlayback?.target?.selection?.contentType == ContentType.CATCH_UP
    com.nuvio.tv.ui.screens.ambient.AmbientPlaybackEffect(
        active = fullscreen || playbackUi?.playWhenReady == true
    )
    val playingContentId = readyPlayback?.target?.contentId?.value
    var requestedContentId by remember(account.id) { mutableStateOf<String?>(null) }
    val pendingSelection by playbackViewModel.pendingSelection.collectAsStateWithLifecycle()
    val pendingContentId = pendingSelection?.value
    val playbackError = playbackErrorText(playbackState, playbackUi?.bottomErrorCode)
    val errorChannelId = if (pendingContentId != null && pendingContentId != playingContentId) null
        else playingContentId ?: requestedContentId
    val context = LocalContext.current
    val activity = context.findActivity()
    val lifecycleOwner = LocalLifecycleOwner.current
    val surfaceOwner = remember(context) { FrameLayout(context) }
    val density = LocalDensity.current
    val previewViewport = remember(density, previewPaneHeight) {
        val heightPx = with(density) { previewPaneHeight.roundToPx() }
        VideoDimensions(width = heightPx * 16 / 9, height = heightPx)
    }
    var playbackAccountId by remember { mutableStateOf<String?>(null) }

    // Invalidate the old provider immediately when switching accounts in single-playlist mode.
    // In multi-playlist mode, browsing categories across stacked playlists keeps the miniature
    // preview playing until the user explicitly selects another channel.
    LaunchedEffect(account.id, isMultiPlaylistLive) {
        if (playbackAccountId != null && playbackAccountId != account.id && !isMultiPlaylistLive) {
            playbackViewModel.requestProviderOwnershipChange()
        }
        playbackAccountId = account.id
    }
    fun commitPreview(contentId: String) {
        val selection = ProviderSelectionId(contentId)
        val hostActivity = activity ?: return
        requestedContentId = contentId
        if (readyPlayback == null) {
            playbackViewModel.attachGuide(
                initialContentId = selection,
                activity = hostActivity,
                lifecycle = lifecycleOwner.lifecycle,
                surfaceOwner = surfaceOwner,
                previewViewport = previewViewport,
            )
        } else {
            playbackViewModel.requestTune(selection)
        }
    }
    fun selectChannel(contentId: String) {
        when (GuidePlaybackInteractionPolicy.click(
            channelId = contentId,
            playingId = playingContentId,
            pendingId = pendingContentId,
            fullscreenEnabled = playbackUi?.openFullscreenEnabled == true,
            directFullscreen = guideDirectFullscreen,
        )) {
            GuidePlaybackInteractionPolicy.Click.TUNE -> commitPreview(contentId)
            GuidePlaybackInteractionPolicy.Click.TUNE_AND_FULLSCREEN -> {
                commitPreview(contentId)
                onFullscreenChange(true)
            }
            GuidePlaybackInteractionPolicy.Click.FULLSCREEN -> onFullscreenChange(true)
            GuidePlaybackInteractionPolicy.Click.RETRY -> playbackViewModel.requestRetry()
        }
    }
    fun playReplayInGuide(channel: GuideChannel, programme: XtreamProgram) {
        val catchUpSelection = ProviderPlaybackSelection(
            sourceType = ProviderSourceType.XTREAM,
            accountId = ProviderSelectionId(account.id),
            itemId = ProviderSelectionId(channel.streamId.toString()),
            contentKey = ProviderSelectionId(channel.contentId),
            contentType = ContentType.CATCH_UP,
            catchUpWindow = ProviderCatchUpWindow(
                startEpochMs = programme.startMs,
                endEpochMs = programme.endMs,
            ),
            providerConnectionLimit = 1,
        )
        val hostActivity = activity ?: return
        requestedContentId = channel.contentId
        replayCategoryId = uiState.selectedCategoryId
        playbackViewModel.requestTuneCatchUp(
            selection = catchUpSelection,
            title = "${channel.name} · ${programme.title}",
            logo = channel.logo,
            activity = hostActivity,
            lifecycle = lifecycleOwner.lifecycle,
            surfaceOwner = surfaceOwner,
            previewViewport = previewViewport,
        )
        onFullscreenChange(true)
    }
    LaunchedEffect(playbackViewModel, account.id, activity, surfaceOwner) {
        val hostActivity = activity ?: return@LaunchedEffect
        if (isMultiPlaylistLive && readyPlayback != null) return@LaunchedEffect
        val resuming = playbackViewModel.restoreGuide(
            account.id, hostActivity, lifecycleOwner.lifecycle, surfaceOwner, previewViewport,
        )
        // Navigation away clears playback intent; a saved fullscreen flag alone must not open
        // an empty player when returning to the guide.
        if (!resuming) onFullscreenChange(false)
    }
    DisposableEffect(playbackViewModel, activity) {
        onDispose {
            playbackViewModel.detachGuide(clearResume = activity?.isChangingConfigurations != true)
        }
    }

    LaunchedEffect(fullscreen) {
        if (fullscreen) playbackViewModel.requestPromote() else playbackViewModel.requestCollapse()
    }

    val okPressGate = remember { LiveOkPressGate() }
    var backKeyDown by remember { mutableStateOf(false) }
    var backLongPressed by remember { mutableStateOf(false) }
    var backPressJob by remember { mutableStateOf<Job?>(null) }
    val guideCoroutineScope = rememberCoroutineScope()
    var controlsVisible by remember { mutableStateOf(false) }
    var controlsTick by remember { mutableStateOf(0) }
    // F08: the channel list over fullscreen video, and the previous channel for the LAST key.
    var channelListOpen by remember { mutableStateOf(false) }
    val fullscreenAnchor = remember { FocusRequester() }
    var browsingOrigin by remember(account.id) { mutableStateOf<String?>(null) }
    var wasFullscreen by remember(account.id) { mutableStateOf(false) }
    var restoreAfterFullscreen by remember(account.id) { mutableStateOf(false) }
    // F28: the shared live overlay's own state — the "More" row and the open picker.
    var moreOpen by remember { mutableStateOf(false) }
    var livePanel by remember { mutableStateOf<LivePanel?>(null) }
    val controlsPrimaryFocus = remember { FocusRequester() }
    // F28: the live picture (aspect + zoom) of the channel on screen, and the mode just chosen.
    val livePicture by playbackViewModel.picture.collectAsStateWithLifecycle()
    var aspectLabel by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(aspectLabel) { if (aspectLabel != null) { delay(1_500); aspectLabel = null } }
    LaunchedEffect(fullscreen) {
        if (fullscreen) {
            browsingOrigin = uiState.focusedChannel?.entityId
            wasFullscreen = true
            fullscreenAnchor.requestFocusOrFalse()
        } else if (wasFullscreen) {
            wasFullscreen = false
            channelListOpen = false
            restoreAfterFullscreen = true
        }
    }
    LaunchedEffect(restoreAfterFullscreen, fullscreen, uiState.selectedCategoryId, uiState.channels, uiState.channelsLoad) {
        if (!restoreAfterFullscreen || fullscreen) return@LaunchedEffect
        val playing = uiState.channels.firstOrNull { it.contentId == playingContentId }
        val replayCategory = replayCategoryId
        if (isReplayPlaying && replayCategory != null &&
            replayCategory != uiState.selectedCategoryId && uiState.categories.any { it.id == replayCategory }
        ) {
            viewModel.selectCategory(replayCategory)
            return@LaunchedEffect
        }
        if (uiState.channels.isEmpty() && uiState.channelsLoad is com.nuvio.tv.core.iptv.LoadStatus.Loading) {
            return@LaunchedEffect
        }
        if (isReplayPlaying && playing != null) {
            inCategory = true
            viewModel.focusChannel(playing.contentId)
        }
        pendingRestoreEntityId = GuideFocusRestorePolicy.target(
            playing = playing?.entityId,
            origin = browsingOrigin,
            visibleIds = uiState.channels.map { it.entityId },
        )
        restoreAfterFullscreen = false
    }
    var zapBack by remember(account.id) { mutableStateOf(LiveZapBack()) }
    LaunchedEffect(playingContentId) { playingContentId?.let { zapBack = zapBack.onSettled(it) } }
    // The controls on screen came from a zap and nothing else has touched them since (LiveControlsPolicy).
    var zapReveal by remember { mutableStateOf(false) }
    fun showControls() { controlsVisible = true; controlsTick++ }
    fun togglePause() {
        if (playbackUi?.isPaused == true) playbackViewModel.requestResume()
        else playbackViewModel.requestPause()
        showControls()
    }
    val liveChrome = playbackUi?.let { CleanLivePlayerUiPolicy.present(it) }
    val liveFailed = playbackUi?.bottomErrorCode != null || playbackState is CleanLiveGuidePlaybackState.Rejected
    val livePanelOpen = channelListOpen || livePanel != null || channelMenuAsk != null || layoutPickerOpen || uiState.hideNotice != null || uiState.favoriteNotice != null
    // A zap retunes: the aimed channel isn't the playing one yet, or the spinner is up.
    val liveTuning = playbackUi?.spinnerVisible == true ||
        (uiState.focusedChannel?.let { it.contentId != playingContentId } == true)
    fun hideControls() {
        controlsVisible = false
        zapReveal = false
        moreOpen = false
        // The buttons leave composition: focus waits behind the video for the next key.
        fullscreenAnchor.requestFocusOrFalse()
    }
    // T10: a failed tune or a reconnect shows the overlay (and its reason) without waiting for OK.
    val liveReconnecting = playbackUi?.bottomStatusCode == LivePlaybackUiStatusCode.RECONNECTING ||
        playbackUi?.bottomStatusCode == LivePlaybackUiStatusCode.RECOVERING
    LaunchedEffect(fullscreen, liveFailed, liveReconnecting) {
        if (fullscreen && LiveControlsPolicy.revealForTrouble(liveFailed, liveReconnecting, controlsVisible, livePanelOpen)) {
            showControls()
        }
    }
    // F28: one auto-hide delay shared with VOD; never while paused, on an error, or with a panel open.
    LaunchedEffect(fullscreen, controlsTick, playbackUi?.isPaused, liveFailed, livePanelOpen, liveTuning) {
        if (fullscreen && LiveControlsPolicy.mayAutoHide(controlsVisible, playbackUi?.isPaused == true, liveFailed, livePanelOpen, tuning = liveTuning)) {
            delay(PlayerControlsTiming.AUTO_HIDE_MS)
            hideControls()
        }
    }
    // Shown controls take the D-pad, starting on Retry (when offered) or play/pause.
    val replaySeekable = isReplayPlaying && readyPlayback?.snapshot?.seekable == true && !liveFailed
    // Seekable replay controls open on the bar: assume it holds focus until a button takes it, so
    // a held LEFT/RIGHT repeating before the focus request lands still seeks instead of reaching
    // the guide row that is locked behind fullscreen.
    var replayBarFocused by remember(fullscreen, controlsVisible, replaySeekable) { mutableStateOf(replaySeekable) }
    LaunchedEffect(fullscreen, controlsVisible, livePanelOpen, replaySeekable) {
        if (fullscreen && controlsVisible && !livePanelOpen) controlsPrimaryFocus.requestFocusOrFalse()
    }
    LaunchedEffect(fullscreen) { if (!fullscreen) { controlsVisible = false; zapReveal = false; moreOpen = false; livePanel = null } }
    fun collapseFullscreen() {
        if (isReplayPlaying) {
            timelineChannelId = null
            inspectedProgramme = null
            restoreAfterFullscreen = true
        }
        playbackViewModel.requestCollapse()
        onFullscreenChange(false)
    }

    BackHandler(enabled = fullscreen && !livePanelOpen) {
        if (controlsVisible && !isReplayPlaying) hideControls() else collapseFullscreen()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(if (fullscreen) Color.Black else TiviMateStyle.Background)
            // Fullscreen key handling. Focus stays locked on the (hidden) channel row, so keys
            // arrive there — intercept them in the preview phase before the row's clickable.
            // BACK is NOT consumed (BackHandler collapses). UP/DOWN zap channels.
            .onPreviewKeyEvent { event ->
                val hasPlayback = readyPlayback != null || playingContentId != null || pendingContentId != null
                if (event.key == Key.Back) {
                    if (startOverSelection != null) return@onPreviewKeyEvent false
                    if (backLongPressed) {
                        val newPress = event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0
                        if (newPress || event.type == KeyEventType.KeyUp) {
                            backLongPressed = false
                            backKeyDown = false
                            backPressJob?.cancel()
                        }
                        // The previous key-up may be lost when fullscreen takes focus.
                        if (!newPress) return@onPreviewKeyEvent true
                    }
                    if (fullscreen && !livePanelOpen && (isReplayPlaying || controlsVisible)) {
                        if (event.type == KeyEventType.KeyUp) {
                            if (isReplayPlaying) collapseFullscreen() else hideControls()
                        }
                        return@onPreviewKeyEvent true
                    }
                    if (!fullscreen) {
                        if (event.type == KeyEventType.KeyDown) {
                            val native = event.nativeKeyEvent
                            val isRepeatOrLong = native.isLongPress || native.repeatCount >= 1
                            if (isRepeatOrLong) {
                                backPressJob?.cancel()
                                if (GuidePlaybackInteractionPolicy.shouldReturnToFullscreenOnBack(fullscreen, hasPlayback, true)) {
                                    if (!backLongPressed) {
                                        backLongPressed = true
                                        onFullscreenChange(true)
                                    }
                                    return@onPreviewKeyEvent true
                                }
                            } else if (!backKeyDown) {
                                backKeyDown = true
                                backLongPressed = false
                                backPressJob?.cancel()
                                if (hasPlayback) {
                                    backPressJob = guideCoroutineScope.launch {
                                        delay(400)
                                        if (backKeyDown && !fullscreen) {
                                            backLongPressed = true
                                            onFullscreenChange(true)
                                        }
                                    }
                                }
                            }
                        } else if (event.type == KeyEventType.KeyUp) {
                            backKeyDown = false
                            backPressJob?.cancel()
                            if (backLongPressed) {
                                backLongPressed = false
                                return@onPreviewKeyEvent true
                            }
                        }
                    }
                } else if (!fullscreen && (event.key == Key.MediaPlay || event.key == Key.MediaPlayPause)) {
                    if (event.type == KeyEventType.KeyDown &&
                        GuidePlaybackInteractionPolicy.shouldReturnToFullscreenOnPlay(fullscreen, hasPlayback)) {
                        onFullscreenChange(true)
                        return@onPreviewKeyEvent true
                    }
                }
                // Observe the guide's press before promotion too: its remaining events must not
                // become a click on the fullscreen controls after focus moves.
                val proposed = if (fullscreen) LiveControlsPolicy.keyAction(
                    key = event.key,
                    isKeyDown = event.type == KeyEventType.KeyDown,
                    controlsVisible = controlsVisible,
                    paused = playbackUi?.isPaused == true,
                    panelOpen = livePanelOpen,
                    isRepeat = event.nativeKeyEvent.repeatCount > 0,
                    hasLineup = true,
                    zapReveal = zapReveal,
                    isReplay = isReplayPlaying,
                    canSeekReplay = replaySeekable,
                    replayBarFocused = replayBarFocused && !moreOpen,
                ) else LiveControlsPolicy.KeyAction.PASS
                when (okPressGate.keyAction(event, fullscreen, proposed)) {
                    LiveControlsPolicy.KeyAction.PASS -> return@onPreviewKeyEvent false
                    // The buttons own the D-pad while shown; each press keeps them up.
                    LiveControlsPolicy.KeyAction.PASS_AND_KEEP_ALIVE -> {
                        if (event.type == KeyEventType.KeyDown) { controlsTick++; zapReveal = false }
                        return@onPreviewKeyEvent false
                    }
                    // The KeyUp half of a handled key: consumed so the locked row never clicks.
                    LiveControlsPolicy.KeyAction.CONSUME -> Unit
                    LiveControlsPolicy.KeyAction.SHOW_CONTROLS -> { showControls(); zapReveal = false }
                    LiveControlsPolicy.KeyAction.TOGGLE_PAUSE -> { togglePause(); zapReveal = false }
                    LiveControlsPolicy.KeyAction.SEEK_FORWARD,
                    LiveControlsPolicy.KeyAction.SEEK_BACKWARD -> {
                        playbackViewModel.requestPreviewSeekBy(
                            PlayerScrubRates.deltaMsForKeyRepeat(
                                repeatCount = event.nativeKeyEvent.repeatCount,
                                forward = proposed == LiveControlsPolicy.KeyAction.SEEK_FORWARD,
                            ),
                        )
                        showControls()
                    }
                    LiveControlsPolicy.KeyAction.COMMIT_SEEK -> {
                        playbackViewModel.requestCommitPreviewSeek()
                        showControls()
                    }
                    // Menu opens labeled actions; entering it never changes the channel lineup.
                    LiveControlsPolicy.KeyAction.OPEN_CHANNEL_MENU -> uiState.focusedChannel?.let { channelMenuAsk = it to viewModel.channelMenu(it) }
                    LiveControlsPolicy.KeyAction.OPEN_CHANNEL_LIST -> { channelListOpen = true; controlsVisible = false; moreOpen = false }
                    // UP/DOWN (controls hidden) and CH+/CH- change channel; each press names the AIMED
                    // channel without stealing focus into the controls.
                    LiveControlsPolicy.KeyAction.ZAP_PREVIOUS -> {
                        viewModel.moveChannelFocus(LiveZapDirection.PREVIOUS)
                            ?.let(playbackViewModel::requestSettledTune)
                        if (!controlsVisible) showControls() else controlsTick++
                        zapReveal = true
                    }
                    LiveControlsPolicy.KeyAction.ZAP_NEXT -> {
                        viewModel.moveChannelFocus(LiveZapDirection.NEXT)
                            ?.let(playbackViewModel::requestSettledTune)
                        if (!controlsVisible) showControls() else controlsTick++
                        zapReveal = true
                    }
                    // F08: back to the channel watched before (LAST/RECALL), if it is in this lineup.
                    LiveControlsPolicy.KeyAction.ZAP_BACK -> {
                        // T4: LAST stays in the playing playlist too (All favorites mixes playlists).
                        zapBack.target(viewModel.zapLineup().map { it.contentId })
                            ?.let(viewModel::focusChannel)
                            ?.let(playbackViewModel::requestTune)
                        if (!controlsVisible) showControls() else controlsTick++
                        zapReveal = true
                    }
                }
                true
            }
    ) {
        val selectedCategoryLabel = uiState.categories
            .firstOrNull { it.id == uiState.selectedCategoryId }
            ?.let { cat -> cat.special?.labelRes?.let { stringResource(it) } ?: cat.name }
            .orEmpty()
        val activePlaylistName = com.nuvio.tv.core.iptv.PlaylistDisplayPolicy.displayName(account.name)
        val resolvedAccountName = accountName.ifBlank { activePlaylistName }
        var focusDrivenAccountSwitch by remember { mutableStateOf<String?>(null) }
        var initialCategoryFocusDone by remember(account.id, autoFocusCategories) {
            mutableStateOf(!autoFocusCategories || focusDrivenAccountSwitch == account.id)
        }
        LaunchedEffect(account.id) {
            if (focusDrivenAccountSwitch == account.id) {
                focusDrivenAccountSwitch = null
            }
        }
        LaunchedEffect(
            uiState.pendingCategoryEnter,
            uiState.accountId,
            uiState.selectedCategoryId,
            uiState.channelsLoad,
            uiState.channels.size,
        ) {
            val targetCat = uiState.pendingCategoryEnter ?: return@LaunchedEffect
            if (uiState.accountId != account.id || uiState.selectedCategoryId != targetCat) return@LaunchedEffect
            if (uiState.channelsLoad is LoadStatus.Loading || uiState.channelsLoad == LoadStatus.Idle) return@LaunchedEffect
            viewModel.consumePendingCategoryEnter()
            initialCategoryFocusDone = true
            if (uiState.channels.isNotEmpty()) {
                inCategory = true
                withFrameNanos { }
                GuideFocusRequestLoop.requestUntilLanded {
                    firstChannelFocus.requestFocusOrFalse() || channelListFocus.requestFocusOrFalse()
                }
            } else {
                inCategory = false
                pendingCategoryFocus = true
            }
        }
        LaunchedEffect(
            isMultiPlaylistLive,
            liveSidebarEntries.isNotEmpty(),
            sidebarCategories.isNotEmpty(),
            fullscreen,
            inCategory,
            autoFocusCategories,
            uiState.pendingCategoryEnter,
        ) {
            val hasItems = if (isMultiPlaylistLive) liveSidebarEntries.isNotEmpty() else sidebarCategories.isNotEmpty()
            if (autoFocusCategories && !initialCategoryFocusDone && uiState.pendingCategoryEnter == null && !fullscreen && !inCategory && hasItems) {
                val targetIndex = if (isMultiPlaylistLive) {
                    liveSidebarEntries.indexOfFirst { it.itemKey == selectedSidebarKey }.coerceAtLeast(0)
                } else {
                    sidebarCategories.indexOfFirst { it.id == uiState.selectedCategoryId }.coerceAtLeast(0)
                }
                if (categoryListState.layoutInfo.visibleItemsInfo.none { it.index == targetIndex }) {
                    categoryListState.scrollToItem(targetIndex)
                }
                if (GuideFocusRequestLoop.requestUntilLanded { requestSelectedCategoryFocus() }) {
                    initialCategoryFocusDone = true
                }
            }
        }

        Row(
            Modifier.fillMaxSize(),
        ) {
            // TiviMate-style Groups column — collapses instantaneously to 0dp once inside channels.
            if (!fullscreen && !inCategory) {
                Column(
                    modifier = Modifier
                        .width(CATEGORY_COL_WIDTH)
                        .fillMaxHeight()
                        .background(TiviMateStyle.PanelBackground),
                ) {
                    if (showAccountHeader && onOpenAccountPicker != null) {
                        GuidePlaylistHeader(
                            accountName = resolvedAccountName,
                            onClick = onOpenAccountPicker,
                        )
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(TiviMateStyle.Divider),
                        )
                    }
                    val selectedCategoryFocus = selectedSidebarKey?.let {
                        sidebarFocusRequesters.getOrPut(it) { FocusRequester() }
                    } ?: FocusRequester.Default
                    LazyColumn(
                        state = categoryListState,
                        modifier = Modifier
                            .fillMaxSize()
                            .focusRequester(categoryListFocus)
                            .then(externalCategoryFocus?.let { Modifier.focusRequester(it) } ?: Modifier)
                            .focusRestorer(selectedCategoryFocus),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (isMultiPlaylistLive) {
                            itemsIndexed(liveSidebarEntries, key = { _, it -> it.itemKey }) { index, entry ->
                                val upFocus = if (index == 0 && !(showAccountHeader && onOpenAccountPicker != null)) selectedTabRequester else null
                                when (entry) {
                                    is LiveSidebarEntry.TopShortcut -> {
                                        val cat = entry.category
                                        val requester = remember(entry.itemKey) {
                                            sidebarFocusRequesters.getOrPut(entry.itemKey) { FocusRequester() }
                                        }
                                        GuideCategoryRow(
                                            label = cat.special?.labelRes?.let { stringResource(it) } ?: cat.name,
                                            selected = cat.id == uiState.selectedCategoryId,
                                            focusRequester = requester,
                                            rightFocus = channelListFocus,
                                            upFocus = upFocus,
                                            leadingIcon = null,
                                            onFocused = {
                                                if (!fullscreen && !restoreAfterFullscreen &&
                                                    !suppressFocusSideEffects &&
                                                    pendingRestoreEntityId == null && replayOriginChannelId == null &&
                                                    (!pendingCategoryFocus || cat.id == uiState.selectedCategoryId)
                                                ) {
                                                    viewModel.selectCategory(cat.id)
                                                }
                                            },
                                            onMenu = null,
                                            onClick = null,
                                        )
                                    }

                                    is LiveSidebarEntry.PlaylistHeader -> {
                                        val section = entry.section
                                        val requester = remember(entry.itemKey) {
                                            sidebarFocusRequesters.getOrPut(entry.itemKey) { FocusRequester() }
                                        }
                                        val badge = when {
                                            section.loadStatus is LoadStatus.Loading -> "…"
                                            section.loadStatus is LoadStatus.Failed -> "!"
                                            section.categories.isNotEmpty() -> {
                                                val groupCount = section.categories.count {
                                                    it.special == null || it.special == GuideSpecial.GROUP
                                                }
                                                (if (groupCount > 0) groupCount else section.categories.size).toString()
                                            }
                                            else -> ""
                                        }
                                        GuidePlaylistSectionHeader(
                                            name = section.accountName,
                                            badge = badge,
                                            expanded = entry.expanded,
                                            isActive = entry.isActive,
                                            focusRequester = requester,
                                            upFocus = upFocus,
                                            topSpacing = index > 0,
                                            onToggle = {
                                                if (entry.expanded) {
                                                    expandedAccountIds = expandedAccountIds - section.accountId
                                                } else {
                                                    expandedAccountIds = expandedAccountIds + section.accountId
                                                    if (!entry.isActive) {
                                                        viewModel.loadPlaylistSectionCategories(section.accountId)
                                                    }
                                                }
                                            },
                                            onMoveRight = {
                                                if (entry.isActive) {
                                                    runCatching { channelListFocus.requestFocus() }
                                                } else if (!entry.expanded) {
                                                    expandedAccountIds = expandedAccountIds + section.accountId
                                                    viewModel.loadPlaylistSectionCategories(section.accountId)
                                                }
                                            },
                                        )
                                    }

                                    is LiveSidebarEntry.CategoryItem -> {
                                        val cat = entry.category
                                        val requester = remember(entry.itemKey) {
                                            sidebarFocusRequesters.getOrPut(entry.itemKey) { FocusRequester() }
                                        }
                                        GuideCategoryRow(
                                            label = cat.special?.labelRes?.let { stringResource(it) } ?: cat.name,
                                            selected = entry.isActiveAccount && cat.id == uiState.selectedCategoryId,
                                            focusRequester = requester,
                                            rightFocus = channelListFocus,
                                            upFocus = upFocus,
                                            leadingIcon = null,
                                            indented = true,
                                            onFocused = {
                                                if (!fullscreen && !restoreAfterFullscreen &&
                                                    !suppressFocusSideEffects &&
                                                    pendingRestoreEntityId == null && replayOriginChannelId == null &&
                                                    (!pendingCategoryFocus || (entry.isActiveAccount && cat.id == uiState.selectedCategoryId))
                                                ) {
                                                    if (entry.isActiveAccount) {
                                                        viewModel.selectCategory(cat.id)
                                                    } else {
                                                        focusDrivenAccountSwitch = entry.accountId
                                                        viewModel.focusCategoryInAccount(entry.accountId, cat.id)
                                                    }
                                                }
                                            },
                                            onRight = if (!entry.isActiveAccount) {
                                                { viewModel.openCategoryInAccount(entry.accountId, cat.id) }
                                            } else {
                                                null
                                            },
                                            onMenu = if (entry.isActiveAccount && cat.special == null) {
                                                { viewModel.hideCategory(cat) }
                                            } else {
                                                null
                                            },
                                            onClick = if (!entry.isActiveAccount) {
                                                { viewModel.openCategoryInAccount(entry.accountId, cat.id) }
                                            } else {
                                                null
                                            },
                                        )
                                    }

                                    is LiveSidebarEntry.StatusRow -> {
                                        GuidePlaylistStatusRow(
                                            loadStatus = entry.loadStatus,
                                            onRetry = {
                                                viewModel.loadPlaylistSectionCategories(entry.accountId, force = true)
                                            },
                                        )
                                    }
                                }
                            }
                        } else {
                            itemsIndexed(sidebarCategories, key = { _, it -> it.id }) { index, cat ->
                                val categoryRequester = remember(cat.id) {
                                    sidebarFocusRequesters.getOrPut(cat.id) { FocusRequester() }
                                }
                                GuideCategoryRow(
                                    label = cat.special?.labelRes?.let { stringResource(it) } ?: cat.name,
                                    selected = cat.id == uiState.selectedCategoryId,
                                    focusRequester = categoryRequester,
                                    rightFocus = channelListFocus,
                                    // First category routes UP back to the active tab so the tabs stay reachable.
                                    upFocus = if (index == 0 && !(showAccountHeader && onOpenAccountPicker != null)) selectedTabRequester else null,
                                    leadingIcon = null,
                                    onFocused = {
                                        // A category can regain focus while the guide is being revealed,
                                        // while the left sidebar is closing, or while focus is being
                                        // restored back to the active category.
                                        if (!fullscreen && !restoreAfterFullscreen &&
                                            !suppressFocusSideEffects &&
                                            pendingRestoreEntityId == null && replayOriginChannelId == null &&
                                            (!pendingCategoryFocus || cat.id == uiState.selectedCategoryId)
                                        ) {
                                            viewModel.selectCategory(cat.id)
                                        }
                                    },
                                    // MENU hides a provider category. Shortcut visibility is managed in IPTV settings.
                                    onMenu = if (cat.special == null) { { viewModel.hideCategory(cat) } } else null,
                                    onClick = null,
                                )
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

            // TiviMate-style right side: video (top-left slot, overlay below covers it) + program
            // info, then a sleek half-hour time header over the channel/EPG timeline grid.
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            start = GUIDE_PREVIEW_START_PADDING,
                            end = GUIDE_PREVIEW_END_PADDING,
                            top = GUIDE_PREVIEW_TOP_PADDING,
                            bottom = GUIDE_PREVIEW_BOTTOM_PADDING,
                        )
                        .height(previewPaneHeight),
                ) {
                    Spacer(Modifier.fillMaxHeight().aspectRatio(16f / 9f))
                    PreviewInfoPane(
                        channelName = uiState.focusedChannel?.name,
                        epg = uiState.focusedChannel?.let { uiState.epg[it.streamId] },
                        nowMs = nowMs,
                        inspectedProgramme = inspectedProgramme,
                        viewedTimeMs = if (awayFromNow) windowStartMs else null,
                        emptyGuideMessage = stringResource(when {
                            uiState.channels.isEmpty() && (uiState.selectedCategoryId == "__fav" || uiState.selectedCategoryId == "__allfav") -> R.string.iptv_guide_favorites_empty
                            awayFromNow -> R.string.iptv_guide_empty_window
                            else -> R.string.iptv_guide_data_unavailable
                        }),
                        // A playback notice (stopped / can't open / no recording) shows here beside the
                        // channel name instead of over the channel grid, so the list stays visible.
                        previewError = (playbackError.takeIf {
                            GuidePlaybackInteractionPolicy.showFocusedError(uiState.focusedChannelId, errorChannelId)
                        }) ?: uiState.actionError,
                        directFullscreen = guideDirectFullscreen,
                        playlistName = activePlaylistName,
                        groupName = selectedCategoryLabel,
                        showSearchChip = showInlineSearchChip && !fullscreen,
                        searchQuery = uiState.searchQuery,
                        searchFocusRequester = guideSearchFocus,
                        onSearchClick = { searchDialogOpen = true },
                        onSearchMoveDown = {
                            if (awayFromNow) returnToNowFocus.requestFocusOrFalse()
                            else if (!firstChannelFocus.requestFocusOrFalse()) channelListFocus.requestFocusOrFalse()
                        },
                        onSearchMoveLeft = { exitCategory() },
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }

                if (awayFromNow) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = NuvioTheme.spacing.md),
                        horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.iptv_guide_browsing_schedule),
                            style = MaterialTheme.typography.labelMedium, color = NuvioTheme.colors.TextSecondary)
                        Spacer(Modifier.width(NuvioTheme.spacing.md))
                        Button(onClick = { leaveTimelineToNow() }, modifier = Modifier
                            .focusRequester(returnToNowFocus)
                            .focusProperties {
                                down = firstChannelFocus
                                up = (if (showInlineSearchChip) guideSearchFocus else selectedTabRequester) ?: FocusRequester.Default
                            }) { Text(stringResource(R.string.iptv_guide_return_now)) }
                    }
                }
                GuideTimeHeaderWithDay(
                    windowStartMs = windowStartMs,
                    nowMs = nowMs,
                    labelWidth = guideLayout.channelWidthDp.dp,
                )

                // Both waits end at their own deadline even if the work never returns (BoundedLoad).
                val channelsStatus = rememberEffectiveLoadStatus(uiState.channelsLoad)
                val categoriesStatus = rememberEffectiveLoadStatus(uiState.categoriesLoad)
                when {
                    uiState.error != null -> ErrorState(
                        message = uiState.error!!,
                        // Retry = re-run what failed: the category column, else the current category.
                        onRetry = viewModel::retry
                    )
                    channelsStatus is com.nuvio.tv.core.iptv.LoadStatus.Failed ||
                        (categoriesStatus is com.nuvio.tv.core.iptv.LoadStatus.Failed && uiState.channels.isEmpty()) -> ErrorState(
                        message = stringResource(
                            if ((channelsStatus as? com.nuvio.tv.core.iptv.LoadStatus.Failed ?: categoriesStatus as? com.nuvio.tv.core.iptv.LoadStatus.Failed)?.timedOut == true) {
                                R.string.iptv_hub_error_timeout
                            } else {
                                R.string.iptv_hub_error_unreachable
                            }
                        ),
                        onRetry = viewModel::retry
                    )
                    channelsStatus is com.nuvio.tv.core.iptv.LoadStatus.Loading -> GuideChannelListSkeleton(guideLayout)
                    // Before the category column lands there is nothing selected yet: still loading, not empty.
                    categoriesStatus is com.nuvio.tv.core.iptv.LoadStatus.Loading && uiState.channels.isEmpty() -> GuideChannelListSkeleton(guideLayout)
                    uiState.selectedCategoryId == XtreamLiveGuideViewModel.SEARCH_ID && uiState.channels.isEmpty() -> EmptyScreenState(
                        title = if (uiState.searchQuery.isBlank()) stringResource(R.string.iptv_guide_search_channels)
                        else stringResource(R.string.iptv_guide_search_no_match, uiState.searchQuery),
                        subtitle = stringResource(R.string.iptv_guide_search_hint),
                        height = 280.dp
                    )
                    uiState.channels.isEmpty() -> EmptyScreenState(
                        // UX13: an empty Favorites view says how to fill it.
                        title = when (GuideEmptyStatePolicy.kind(
                            uiState.categories.firstOrNull { it.id == uiState.selectedCategoryId }?.special
                        )) {
                            GuideEmptyStatePolicy.Kind.FAVORITES_HINT -> stringResource(R.string.iptv_guide_favorites_empty)
                            GuideEmptyStatePolicy.Kind.NO_CHANNELS -> stringResource(R.string.iptv_guide_no_channels)
                        },
                        height = 280.dp
                    )
                    else -> {
                        val activeChannelFocus = uiState.focusedChannel?.entityId?.let {
                            channelRowRequesters.getOrPut(it) { FocusRequester() }
                        } ?: firstChannelFocus
                        LazyColumn(
                            state = channelListState,
                            modifier = Modifier.fillMaxSize()
                                .focusRequester(channelListFocus)
                                .then(
                                    if (inCategory) {
                                        externalCategoryFocus?.let { Modifier.focusRequester(it) } ?: Modifier
                                    } else {
                                        Modifier
                                    },
                                )
                                // Focus arriving anywhere in the guide means the viewer has committed
                                // to this category — give the grid the width.
                                .onFocusChanged {
                                    if (it.hasFocus && !inCategory && !pendingCategoryFocus && !suppressFocusSideEffects) {
                                        inCategory = true
                                    }
                                }
                                .focusRestorer(activeChannelFocus),
                            contentPadding = PaddingValues(bottom = NuvioTheme.spacing.xxl)
                        ) {
                        // Dedup once per channels list change so focus/EPG updates don't re-allocate O(N).
                        itemsIndexed(distinctChannels, key = { _, it -> it.contentId }) { index, ch ->
                            val isPlaying = ch.contentId == playingContentId
                            val isTimelineRow = timelineChannelId == ch.contentId
                            val rowFocusRequester = remember(ch.entityId) { channelRowRequesters.getOrPut(ch.entityId) { FocusRequester() } }
                            GuideChannelRow(
                                focusRequester = rowFocusRequester,
                                entryFocusRequester = if (index == 0) firstChannelFocus else null,
                                clampUp = index == 0,
                                upFocusRequester = if (index == 0) {
                                    when {
                                        awayFromNow -> returnToNowFocus
                                        showInlineSearchChip -> guideSearchFocus
                                        else -> externalSearchFocusRequester ?: selectedTabRequester
                                    }
                                } else {
                                    null
                                },
                                layout = guideLayout,
                                number = index + 1,
                                name = ch.name,
                                isPlaying = isPlaying,
                                logo = ch.logo,
                                epg = uiState.epg[ch.streamId],
                                windowStartMs = windowStartMs,
                                nowMs = nowMs,
                                isFavorite = ch.contentId in favoriteIds,
                                isPinned = ch.pinned,
                                // While fullscreen, focus is locked in place behind the video;
                                // keys are intercepted by the root onPreviewKeyEvent (controls
                                // overlay + play/pause + zapping), BACK collapses.
                                lockFocus = fullscreen,
                                // While fullscreen the aimed channel moves only by zapping/the channel
                                // list; a focus landing on a hidden row must not re-aim it (F08).
                                onFocused = {
                                    if (!fullscreen && !suppressFocusSideEffects && !pendingCategoryFocus) {
                                        viewModel.onChannelFocused(ch, index)
                                    }
                                },
                                // OK: tune the preview; OK on the tuned channel: go fullscreen.
                                onClick = {
                                    when {
                                        // F03: another playlist's favourite — the guide switches to it first.
                                        viewModel.requestCrossTune(ch) -> Unit
                                        else -> selectChannel(ch.contentId)
                                    }
                                },
                                onLongClick = { channelMenuAsk = ch to viewModel.channelMenu(ch) },
                                // MENU and long OK offer the same explicit actions as fullscreen —
                                // F03: on a favourite or a pinned channel it opens Move up / down first.
                                onHide = {
                                    val menu = viewModel.channelMenu(ch)
                                    channelMenuAsk = ch to menu
                                },
                                channel = ch,
                                catchUpSupported = uiState.catchUpSupported,
                                timelineActive = isTimelineRow,
                                // LEFT off any channel returns to the category list. Wired
                                // unconditionally (not `if (inCategory)`): the gated version left a
                                // gap where a channel row focused before inCategory flipped true
                                // carried a null handler, so LEFT fell through to spatial search,
                                // found the zero-width category column, and escaped up to the tab
                                // bar (Live TV -> Movies). exitCategory() is safe in both states.
                                onExitCategory = { exitCategory() },
                                // RIGHT steps off the channel into its timeline (the artifact's
                                // model); only the focused row's cells are focusable, so the tree
                                // never carries thousands of targets.
                                onEnterTimeline = { timelineChannelId = ch.contentId },
                                onLeaveTimeline = {
                                    timelineChannelId = null
                                    viewModel.resetWindowToLive()
                                },
                                onTravel = { slots ->
                                    val from = windowStartMs
                                    viewModel.travelWindow(slots).also { moved ->
                                        if (moved) {
                                            pendingEdgeFromWindowMs = from
                                            pendingEdgeFocus = slots
                                        }
                                    }
                                },
                                onBackOutOfTimeline = { leaveTimelineToNow() },
                                onProgrammeFocused = { inspectedProgramme = it },
                                onProgrammeClick = { programme ->
                                    when (GuideCellIntent.forAction(
                                        guideActionFor(programme, ch, nowMs, uiState.catchUpSupported)
                                    )) {
                                        GuideCellIntent.Intent.REPLAY -> playReplayInGuide(ch, programme)
                                        GuideCellIntent.Intent.OPEN_SHEET -> startOverSelection = ch to programme
                                        GuideCellIntent.Intent.PLAY_LIVE -> selectChannel(ch.contentId)
                                        GuideCellIntent.Intent.NONE -> Unit
                                    }
                                },
                                leadingEdgeFocus = leadingCellFocus,
                                trailingEdgeFocus = trailingCellFocus,
                                stripFocus = timelineStripFocus,
                                nowFraction = if (GuideTimeTravel.containsNow(windowStartMs, nowMs)) {
                                    GuideTimeTravel.nowFraction(windowStartMs, nowMs)
                                } else null,
                            )
                        }
                        }
                    }
                }
            }
        }

        // One persistent clean surface owner changes geometry only; GUIDE/FULLSCREEN never creates
        // a second player or moves provider transport through Compose.
        val dockedPreviewStart = (if (inCategory) 0.dp else categoryColWidth + 1.dp) + GUIDE_PREVIEW_START_PADDING
        Box(
            modifier = (
                if (fullscreen) Modifier.fillMaxSize()
                else Modifier
                    .align(Alignment.TopStart)
                    .padding(start = dockedPreviewStart, top = GUIDE_PREVIEW_TOP_PADDING)
                    .height(previewPaneHeight)
                    .aspectRatio(16f / 9f)
                    .clip(TiviMateStyle.ShapeXs)
                    .border(1.dp, TiviMateStyle.Divider, TiviMateStyle.ShapeXs)
                ).background(Color.Black)
        ) {
            // Hold the screen awake while video is actually playing (or tuning) — the same policy
            // the standalone player uses. Without this the Android TV screensaver fires mid-stream
            // in the guide's fullscreen, which the legacy player prevented on its player view.
            val keepScreenOn = playbackUi?.let { CleanLivePlayerUiPolicy.present(it).keepScreenOn } == true
            GuideVideoSurface(owner = surfaceOwner, keepScreenOn = keepScreenOn, modifier = Modifier.fillMaxSize())
            // F08: where focus waits behind fullscreen video once the channel list has had it. The
            // guide's own rows can't take it back: the aimed channel's row may not be composed, and
            // landing on another would re-aim the guide.
            Box(
                Modifier
                    .fillMaxSize()
                    .focusRequester(fullscreenAnchor)
                    .focusProperties { canFocus = fullscreen }
                    .focusable()
            )
            // Cover a retained decoder frame without removing the persistent surface owner.
            if (GuidePlaybackInteractionPolicy.coverFailedFrame(playbackError != null)) {
                Box(Modifier.fillMaxSize().background(Color.Black))
            }
            if (playbackUi?.spinnerVisible == true) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = TiviMateStyle.Accent,
                )
            }
            if (fullscreen && controlsVisible) {
                // The focused channel is the AIMED one during a settled zap; it converges with
                // the playing channel once the tune commits. Naming the aim (not the frame still
                // on screen) is what makes a multi-press zap legible.
                val overlayChannel = uiState.focusedChannel
                    ?: playingContentId?.let(channelById::get)
                val loadedOverlayEpg = overlayChannel?.let { uiState.epg[it.streamId] }
                val overlayEpg = remember(loadedOverlayEpg, nowMs) {
                    loadedOverlayEpg?.let { GuideWindowRows.atTime(it, nowMs) }
                }
                val catalog = readyPlayback?.snapshot?.trackCatalog
                // Same message the docked preview shows; without it a failed tune read "Live".
                val errorText = playbackErrorText(playbackState, playbackUi?.bottomErrorCode)
                val status = playbackUi?.bottomStatusCode
                val tuningNow = liveTuning
                val currentButtons = LiveControlsPolicy.buttons(
                    failed = liveChrome?.retryEnabled == true,
                    subtitleTracks = catalog?.subtitles?.size ?: 0,
                    audioTracks = catalog?.audio?.size ?: 0,
                    hasLineup = true,
                )
                // Zapping retunes every press: hold the track buttons steady until the stream settles.
                var settledButtons by remember { mutableStateOf<LiveControlsPolicy.Buttons?>(null) }
                if (!tuningNow) settledButtons = currentButtons
                LiveControlsOverlay(
                    info = LiveOverlayInfo(
                        channelName = overlayChannel?.name.orEmpty(),
                        logoUrl = overlayChannel?.logo,
                        reserveLogoSlot = true,
                        nowTitle = if (isReplayPlaying) {
                            readyPlayback?.target?.title
                        } else {
                            overlayEpg?.now?.let { "${timeRange(it)}  ${it.title}" }
                        },
                        nowStartMs = if (isReplayPlaying) {
                            readyPlayback?.target?.selection?.catchUpWindow?.startEpochMs
                        } else {
                            overlayEpg?.now?.startMs
                        },
                        nowEndMs = if (isReplayPlaying) {
                            readyPlayback?.target?.selection?.catchUpWindow?.endEpochMs
                        } else {
                            overlayEpg?.now?.endMs
                        },
                        nextLine = if (isReplayPlaying) null else {
                            overlayEpg?.next?.let { stringResource(R.string.iptv_guide_next_programme, timeRange(it), it.title) }
                        },
                        status = LiveControlsPolicy.status(
                            tuning = tuningNow,
                            reconnecting = status == LivePlaybackUiStatusCode.RECONNECTING ||
                                status == LivePlaybackUiStatusCode.RECOVERING,
                            paused = playbackUi?.isPaused == true,
                            failed = errorText != null,
                            isReplay = isReplayPlaying,
                        ),
                        errorText = errorText,
                    ),
                    nowMs = nowMs,
                    buttons = LiveControlsPolicy.holdWhileTuning(settledButtons, currentButtons, tuningNow),
                    paused = playbackUi?.isPaused == true,
                    favourite = overlayChannel?.contentId?.let { it in favoriteIds } == true,
                    moreOpen = moreOpen,
                    primaryFocus = controlsPrimaryFocus,
                    replayPosition = if (isReplayPlaying) playbackViewModel.replayPositionMs else null,
                    replayDurationMs = readyPlayback?.snapshot?.durationMs,
                    replaySeekable = replaySeekable,
                    onReplayFocus = { replayBarFocused = it },
                    actions = LiveOverlayActions(
                        onPlayPause = { togglePause() },
                        onZapPrevious = if (isReplayPlaying) null else {
                            {
                                viewModel.moveChannelFocus(LiveZapDirection.PREVIOUS)?.let(playbackViewModel::requestSettledTune)
                                controlsTick++
                            }
                        },
                        onZapNext = if (isReplayPlaying) null else {
                            {
                                viewModel.moveChannelFocus(LiveZapDirection.NEXT)?.let(playbackViewModel::requestSettledTune)
                                controlsTick++
                            }
                        },
                        onRetry = { playbackViewModel.requestRetry(); controlsTick++ },
                        onSubtitles = { livePanel = LivePanel.SUBTITLES },
                        onAudio = { livePanel = LivePanel.AUDIO },
                        // F28: lane F's picture model, per channel. One press = next aspect mode.
                        onAspect = {
                            val next = nextAspectMode(livePicture.aspectMode)
                            playbackViewModel.requestPictureChange { it.copy(aspectMode = next) }
                            aspectLabel = aspectModeLabel(next, context::getString)
                            controlsTick++
                        },
                        onZoom = { livePanel = LivePanel.ZOOM },
                        onChannelList = {
                            controlsVisible = false
                            moreOpen = false
                            channelListOpen = true
                        },
                        onToggleFavourite = overlayChannel?.let { ch -> { viewModel.toggleFavorite(ch); controlsTick += 1 } },
                        onStreamInfo = { livePanel = LivePanel.STREAM_INFO }.takeIf { readyPlayback != null },
                        onToggleMore = { moreOpen = !moreOpen; controlsTick++ },
                        onKeepAlive = { controlsTick++ },
                        onHide = { hideControls() },
                    ),
                )
            }
            when (livePanel.takeIf { fullscreen }) {
                LivePanel.SUBTITLES -> {
                    // T6: a direct-output picture can't draw subtitles — say so rather than accept a pick.
                    val drawable = LiveTrackChoices.canDrawSubtitles(readyPlayback?.snapshot?.graph)
                    LiveTrackDialog(
                        title = stringResource(R.string.cd_subtitles),
                        choices = LiveTrackChoices.subtitles(
                            readyPlayback?.snapshot?.trackCatalog ?: PlaybackTrackCatalog(),
                            stringResource(R.string.live_subtitles_off),
                            closedCaptionsLabel = stringResource(R.string.live_subtitles_closed_captions),
                            drawable = drawable,
                        ),
                        onPick = { playbackViewModel.requestSubtitleTrack(it); livePanel = null },
                        onDismiss = { livePanel = null },
                        note = stringResource(R.string.live_subtitles_cannot_draw).takeUnless { drawable },
                    )
                }
                LivePanel.AUDIO -> LiveTrackDialog(
                    title = stringResource(R.string.cd_audio_tracks),
                    choices = LiveTrackChoices.audio(readyPlayback?.snapshot?.trackCatalog ?: PlaybackTrackCatalog()),
                    onPick = { id -> id?.let(playbackViewModel::requestAudioTrack); livePanel = null },
                    onDismiss = { livePanel = null },
                )
                LivePanel.STREAM_INFO -> LiveStreamInfoDialog(
                    lines = readyPlayback?.snapshot?.let(LiveTrackChoices::streamInfo).orEmpty(),
                    onDismiss = { livePanel = null },
                )
                LivePanel.ZOOM -> VideoZoomDialog(
                    zoom = livePicture.zoom,
                    onAdjust = { axis, steps ->
                        playbackViewModel.requestPictureChange { it.copy(zoom = VideoZoomPolicy.adjust(it.zoom, axis, steps)) }
                    },
                    onReset = { playbackViewModel.requestPictureChange { it.copy(zoom = VideoZoom.IDENTITY) } },
                    onDismiss = { livePanel = null },
                )
                null -> Unit
            }
            aspectLabel?.takeIf { fullscreen }?.let { LiveAspectIndicator(it) }
            if (fullscreen && channelListOpen) {
                LiveChannelListOverlay(
                    // T4: the fullscreen list is the playing playlist's own lineup.
                    channels = viewModel.zapLineup(),
                    epg = uiState.epg,
                    playingContentId = playingContentId,
                    favoriteIds = favoriteIds,
                    // Browsing fetches the row's now/next but never tunes or moves the aimed channel.
                    onBrowse = { viewModel.ensureEpg(it.streamId) },
                    onPick = { picked ->
                        channelListOpen = false
                        viewModel.focusChannel(picked.contentId)?.let(playbackViewModel::requestTune)
                        fullscreenAnchor.requestFocusOrFalse()
                        showControls()
                    },
                    onClose = {
                        channelListOpen = false
                        // Focus back behind the video so the root handler gets the keys again.
                        fullscreenAnchor.requestFocusOrFalse()
                    },
                    playlistName = activePlaylistName,
                    categories = uiState.categories.filter { it.special != GuideSpecial.SEARCH },
                    selectedCategoryId = uiState.selectedCategoryId,
                    onSelectCategory = { viewModel.selectCategory(it) },
                    nowMs = nowMs,
                )
            }
        }

        // START_OVER is the only state with two destinations, so it is the only one that asks.
        val startOver = startOverSelection
        if (startOver != null && !fullscreen) {
            val (sheetChannel, sheet) = startOver
            BackHandler {
                startOverSelection = null
                leadingCellFocus.requestFocusOrFalse() || requestFocusedChannel()
            }
            GuideStartOverSheet(
                channelName = sheetChannel.name,
                programme = sheet,
                onStartOver = {
                    startOverSelection = null
                    playReplayInGuide(sheetChannel, sheet)
                },
                onWatchLive = {
                    startOverSelection = null
                    commitPreview(sheetChannel.contentId)
                },
            )
        }

        if (searchDialogOpen) {
            GuideSearchDialog(
                initialQuery = uiState.searchQuery,
                onSearch = { q ->
                    searchDialogOpen = false
                    pendingSearchResultsFocus = q.trim().isNotBlank()
                    viewModel.searchChannels(q)
                },
                onClear = {
                    searchDialogOpen = false
                    pendingSearchResultsFocus = false
                    viewModel.searchChannels("")
                },
                onDismiss = { searchDialogOpen = false },
            )
        }

        fun returnFromMenu() {
            channelMenuAsk = null
            if (fullscreen) fullscreenAnchor.requestFocusOrFalse()
            else pendingRestoreEntityId = uiState.focusedChannel?.entityId
        }
        channelMenuAsk?.let { (channel, actions) ->
            GuideChannelActionsDialog(
                channelName = channel.name,
                favorite = channel.contentId in favoriteIds,
                actions = actions,
                onFavorite = { returnFromMenu(); viewModel.toggleFavorite(channel) },
                onAction = { action ->
                    returnFromMenu()
                    when (action) {
                        GuideChannelMenuPolicy.Action.MOVE_UP -> viewModel.moveChannel(channel, -1)
                        GuideChannelMenuPolicy.Action.MOVE_DOWN -> viewModel.moveChannel(channel, +1)
                        GuideChannelMenuPolicy.Action.REMOVE_FAVORITE -> viewModel.toggleFavorite(channel)
                        GuideChannelMenuPolicy.Action.HIDE -> viewModel.hideChannel(channel)
                    }
                },
                onGuideSize = { channelMenuAsk = null; layoutPickerOpen = true },
                onDismiss = ::returnFromMenu,
            )
        }
        if (layoutPickerOpen) {
            GuideLayoutDialog(guideLayout, onSelect = { selected ->
                displayScope.launch { displayPreferences.setLayout(selected) }
                layoutPickerOpen = false
                returnFromMenu()
            }, onDismiss = { layoutPickerOpen = false; returnFromMenu() })
        }

        // F03: All favorites spans playlists — another playlist's channel switches the guide to that
        // playlist (the host owns the account), then tunes the channel once it is listed there.
        LaunchedEffect(uiState.switchAccountRequest) {
            val target = uiState.switchAccountRequest ?: return@LaunchedEffect
            viewModel.consumeSwitchAccountRequest()
            onSwitchAccount(target)
        }
        LaunchedEffect(uiState.pendingTune, uiState.channels, uiState.accountId) {
            val pending = uiState.pendingTune ?: return@LaunchedEffect
            if (uiState.channels.none { it.contentId == pending }) return@LaunchedEffect
            if (!pending.startsWith(XtreamItemRegistry.accountPrefix(uiState.accountId ?: return@LaunchedEffect))) return@LaunchedEffect
            viewModel.consumePendingTune()
            pendingRestoreEntityId = uiState.channels.firstOrNull { it.contentId == pending }?.entityId
            commitPreview(pending)
        }

        // F03 (owner 2026-10-04): a favourite toggle is confirmed with Undo, like a hide.
        uiState.favoriteNotice?.let { notice ->
            fun restoreFavoriteFocus() {
                if (fullscreen) fullscreenAnchor.requestFocusOrFalse()
                else if (!requestFocusedChannel() && !channelListFocus.requestFocusOrFalse()) {
                    requestSelectedCategoryFocus()
                }
            }
            NuvioUndoToast(
                message = stringResource(
                    if (notice.added) R.string.iptv_guide_favorite_added else R.string.iptv_guide_favorite_removed,
                    notice.channel.name,
                ),
                actionLabel = stringResource(R.string.iptv_guide_hidden_undo),
                onAction = {
                    restoreFavoriteFocus()
                    viewModel.undoFavorite()
                },
                onDismiss = {
                    restoreFavoriteFocus()
                    viewModel.dismissFavoriteNotice(notice)
                },
                durationMillis = GuideHideUndoPolicy.UNDO_WINDOW_MS,
                key = notice,
                modifier = Modifier
                    .align(if (fullscreen) Alignment.TopCenter else Alignment.BottomCenter)
                    .padding(vertical = NuvioTheme.spacing.xl, horizontal = NuvioTheme.spacing.xl),
            )
        }

        // UX36/UX73: a hide is confirmed with where to unhide it, and Undo. Undo takes focus (the row
        // that had it just left the list); leaving the notice puts focus back in the guide.
        uiState.hideNotice?.let { notice ->
            fun restoreGuideFocus() {
                when (notice.target) {
                    is GuideHideUndoPolicy.Target.Channel ->
                        if (!requestFocusedChannel()) {
                            channelListFocus.requestFocusOrFalse()
                        }
                    is GuideHideUndoPolicy.Target.Group -> requestSelectedCategoryFocus()
                }
            }
            NuvioUndoToast(
                message = when (notice.sentence) {
                    GuideHideUndoPolicy.Sentence.WITH_PLAYLIST ->
                        stringResource(R.string.iptv_guide_hidden_notice, notice.name, notice.playlistName.orEmpty())
                    GuideHideUndoPolicy.Sentence.GENERIC ->
                        stringResource(R.string.iptv_guide_hidden_notice_generic, notice.name)
                },
                actionLabel = stringResource(R.string.iptv_guide_hidden_undo),
                onAction = {
                    if (fullscreen) fullscreenAnchor.requestFocusOrFalse()
                    else when (val target = notice.target) {
                        is GuideHideUndoPolicy.Target.Channel -> pendingRestoreEntityId = target.entityId
                        is GuideHideUndoPolicy.Target.Group -> { exitCategory() }
                    }
                    viewModel.undoHide()
                },
                onDismiss = {
                    restoreGuideFocus()
                    viewModel.dismissHideNotice(notice)
                },
                durationMillis = GuideHideUndoPolicy.UNDO_WINDOW_MS,
                key = notice,
                // Fullscreen keeps the bottom for the channel/EPG overlay.
                modifier = Modifier
                    .align(if (fullscreen) Alignment.TopCenter else Alignment.BottomCenter)
                    .padding(vertical = NuvioTheme.spacing.xl, horizontal = NuvioTheme.spacing.xl),
            )
        }
    }
}

@Composable
private fun playbackErrorText(
    state: CleanLiveGuidePlaybackState,
    error: LivePlaybackUiErrorCode?,
): String? = LiveGuidePreviewErrorPolicy.messageRes(state, error)?.let { stringResource(it) }

/**
 * The guide preview's playback notice, as the same translated sentence the full player shows. It used
 * to print the raw error object (B50: Shield users saw "PreviewUnavailable(reasonCode=GUIDE_…)").
 */
internal object LiveGuidePreviewErrorPolicy {
    @StringRes
    fun messageRes(state: CleanLiveGuidePlaybackState, error: LivePlaybackUiErrorCode?): Int? = when {
        error != null -> CleanLivePlayerUiPolicy.errorMessageRes(error)
        state is CleanLiveGuidePlaybackState.Rejected -> rejectionMessageRes(state.reason)
        else -> null
    }

    @StringRes
    fun rejectionMessageRes(reason: CleanLiveGuideFailure): Int = when (reason) {
        CleanLiveGuideFailure.SELECTION_UNAVAILABLE,
        CleanLiveGuideFailure.INVALID_TARGET,
        -> R.string.clean_live_error_stream_no_graph
        CleanLiveGuideFailure.HOST_CREATION_FAILED -> R.string.clean_live_error_resources
        CleanLiveGuideFailure.RELEASE_FAILED -> R.string.clean_live_error_release
        CleanLiveGuideFailure.PROFILE_CHANGED,
        CleanLiveGuideFailure.TUNE_FAILED,
        CleanLiveGuideFailure.COMMAND_FAILED,
        -> R.string.clean_live_error_unknown
    }
}

/** Shimmer stand-in for the channel list while a category loads — same row geometry as
 *  [GuideChannelRow] (label block + timeline cells) so the real rows land without a shift. */
@Composable
private fun GuideChannelListSkeleton(layout: GuideLayoutPreset) {
    val shimmerOffsetState = rememberPlaceholderShimmerOffsetState(label = "guideChannelSkeleton")
    Column(Modifier.fillMaxSize()) {
        repeat(GUIDE_SKELETON_ROW_COUNT) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(layout.rowHeightDp.dp)
                    .padding(horizontal = NuvioTheme.spacing.md, vertical = 1.dp)
                    .padding(horizontal = NuvioTheme.spacing.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.width(layout.channelWidthDp.dp).fillMaxHeight(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
                ) {
                    GuideSkeletonBlock(width = 30.dp, height = 12.dp, shimmerOffsetState = shimmerOffsetState)
                    GuideSkeletonBlock(
                        width = 30.dp, height = 30.dp,
                        cornerRadius = NuvioTheme.radii.xs,
                        shimmerOffsetState = shimmerOffsetState
                    )
                    GuideSkeletonBlock(width = 140.dp, height = 12.dp, shimmerOffsetState = shimmerOffsetState)
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(start = NuvioTheme.spacing.sm, top = 3.dp, bottom = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    listOf(1f, 1.6f, 1.2f).forEach { cellWeight ->
                        Box(
                            modifier = Modifier
                                .weight(cellWeight)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(NuvioTheme.radii.xs))
                                .placeholderCardShimmer(
                                    shimmerOffsetState = shimmerOffsetState,
                                    backgroundColor = NuvioTheme.colors.BackgroundElevated.copy(alpha = 0.4f)
                                )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GuideSkeletonBlock(
    width: Dp,
    height: Dp,
    shimmerOffsetState: androidx.compose.runtime.State<Float>,
    cornerRadius: Dp = NuvioTheme.radii.xxs
) {
    Box(
        modifier = Modifier
            .width(width)
            .height(height)
            .clip(RoundedCornerShape(cornerRadius))
            .placeholderCardShimmer(
                shimmerOffsetState = shimmerOffsetState,
                backgroundColor = NuvioTheme.colors.SurfaceVariant
            )
    )
}

@Composable
private fun GuidePlaylistHeader(
    accountName: String,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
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
            imageVector = Icons.Default.LiveTv,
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

private sealed interface LiveSidebarEntry {
    val itemKey: String

    data class TopShortcut(val category: GuideCategory) : LiveSidebarEntry {
        override val itemKey: String = "top:${category.id}"
    }

    data class PlaylistHeader(
        val section: GuidePlaylistSection,
        val isActive: Boolean,
        val expanded: Boolean,
    ) : LiveSidebarEntry {
        override val itemKey: String = "hdr:${section.accountId}"
    }

    data class CategoryItem(
        val accountId: String,
        val category: GuideCategory,
        val isActiveAccount: Boolean,
    ) : LiveSidebarEntry {
        override val itemKey: String = "cat:$accountId:${category.id}"
    }

    data class StatusRow(
        val accountId: String,
        val loadStatus: LoadStatus,
    ) : LiveSidebarEntry {
        override val itemKey: String = "status:$accountId"
    }
}

@Composable
internal fun GuidePlaylistSectionHeader(
    name: String,
    badge: String,
    expanded: Boolean,
    isActive: Boolean,
    focusRequester: FocusRequester,
    upFocus: FocusRequester?,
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
                    isActive -> TiviMateStyle.HeaderBackground
                    else -> TiviMateStyle.HeaderBackground.copy(alpha = 0.65f)
                },
            )
            .focusRequester(focusRequester)
            .then(
                upFocus?.let { req ->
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
                isActive -> TiviMateStyle.TextPrimary
                else -> TiviMateStyle.Accent
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (badge.isNotEmpty()) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelSmall,
                color = if (focused) TiviMateStyle.FocusContent else TiviMateStyle.TextMuted,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun GuidePlaylistStatusRow(
    loadStatus: LoadStatus,
    onRetry: () -> Unit,
) {
    if (loadStatus is LoadStatus.Failed) {
        var focused by remember { mutableStateOf(false) }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(TiviMateStyle.ShapeSm)
                .background(if (focused) TiviMateStyle.FocusSurface else Color.Transparent)
                .onFocusChanged { focused = it.isFocused }
                .clickable(onClick = onRetry)
                .padding(start = 18.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.iptv_hub_row_failed),
                style = MaterialTheme.typography.bodySmall,
                color = if (focused) TiviMateStyle.FocusContent else TiviMateStyle.Accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .padding(start = 18.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.discover_loading),
                style = MaterialTheme.typography.bodySmall,
                color = TiviMateStyle.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun GuideCategoryRow(
    label: String,
    selected: Boolean,
    focusRequester: FocusRequester,
    rightFocus: FocusRequester,
    upFocus: FocusRequester? = null,
    leadingIcon: ImageVector? = null,
    indented: Boolean = false,
    onFocused: () -> Unit,
    onRight: (() -> Unit)? = null,
    onMenu: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val latestOnFocused by rememberUpdatedState(onFocused)
    val latestOnRight by rememberUpdatedState(onRight)
    LaunchedEffect(focused) { if (focused) latestOnFocused() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .focusRequester(focusRequester)
            .focusProperties {
                if (onRight == null) right = rightFocus
                if (upFocus != null) up = upFocus
            }
            .clip(TiviMateStyle.ShapeSm)
            .background(
                when {
                    focused -> TiviMateStyle.FocusSurface
                    selected -> TiviMateStyle.SelectedSurface
                    else -> Color.Transparent
                }
            )
            // ponytail: onFocusChanged MUST precede the focus target to observe it. And use
            // clickable (not plain focusable) — plain focusable() didn't reliably take D-pad focus
            // in this LazyColumn, so the category never highlighted and selectCategory never fired
            // (stayed on "All channels"). clickable focuses reliably; Enter selects, and moving
            // focus selects via the LaunchedEffect above. Matches GuideChannelRow.
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                when (event.key) {
                    Key.DirectionRight -> {
                        val rightAction = latestOnRight ?: return@onPreviewKeyEvent false
                        if (event.type == KeyEventType.KeyDown) rightAction()
                        true
                    }
                    Key.Menu -> {
                        if (onMenu == null) return@onPreviewKeyEvent false
                        if (event.type == KeyEventType.KeyDown) onMenu()
                        true
                    }
                    else -> false
                }
            }
            // OK enters the category, the same as RIGHT. Selection already happened on focus, so
            // re-running it was a no-op — pressing OK on a category appeared to do nothing at all.
            .clickable {
                if (onClick != null) {
                    onClick()
                } else {
                    latestOnFocused()
                    runCatching { rightFocus.requestFocus() }
                }
            }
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

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun GuideChannelRow(
    number: Int,
    name: String,
    isPlaying: Boolean,
    logo: String?,
    epg: GuideEpg?,
    windowStartMs: Long,
    nowMs: Long,
    isFavorite: Boolean,
    isPinned: Boolean,
    lockFocus: Boolean,
    clampUp: Boolean = false,
    upFocusRequester: FocusRequester? = null,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    /** MENU on the focused row opens explicit channel actions. */
    onHide: () -> Unit,
    focusRequester: FocusRequester? = null,
    entryFocusRequester: FocusRequester? = null,
    channel: GuideChannel,
    catchUpSupported: Boolean,
    timelineActive: Boolean,
    onEnterTimeline: () -> Unit,
    /** LEFT off any channel returns to the category list (re-expanding it when collapsed). */
    onExitCategory: (() -> Unit)? = null,
    onLeaveTimeline: () -> Unit,
    onTravel: (Int) -> Boolean,
    /** BACK from inside the timeline: leave it and return the guide to now, in one press (B114). */
    onBackOutOfTimeline: () -> Unit,
    onProgrammeClick: (XtreamProgram) -> Unit,
    onProgrammeFocused: (XtreamProgram) -> Unit = {},
    leadingEdgeFocus: FocusRequester? = null,
    trailingEdgeFocus: FocusRequester? = null,
    /** The timeline strip's requester — where entering lands when no cell is actionable (B114). */
    stripFocus: FocusRequester? = null,
    nowFraction: Float? = null,
    layout: GuideLayoutPreset = GuideLayoutPreset.STANDARD,
) {
    var isFocused by remember { mutableStateOf(false) }
    val latestOnFocused by rememberUpdatedState(onFocused)
    LaunchedEffect(isFocused) { if (isFocused) latestOnFocused() }
    // The cells only become focus targets once the viewer steps into the timeline, so the request
    // has to wait for that recomposition.
    LaunchedEffect(timelineActive) {
        if (timelineActive) {
            leadingEdgeFocus?.let { requester ->
                // Nothing actionable in this window: hold the strip rather than leaving (which
                // reset the guide to now and made travel impossible on a no-archive channel).
                if (!requester.requestFocusOrFalse() && stripFocus?.requestFocusOrFalse() != true) {
                    onLeaveTimeline()
                }
            }
        }
    }
    val logoContext = LocalContext.current
    val logoDensity = LocalDensity.current
    val logoPx = remember(logoDensity) { with(logoDensity) { 28.dp.roundToPx() }.coerceAtLeast(1) }
    val logoRequest = remember(logo, logoPx) {
        logo?.takeIf { it.isNotBlank() }?.let { url ->
            ImageRequest.Builder(logoContext)
                .data(url)
                .size(logoPx, logoPx)
                .memoryCacheKey("${url}_${logoPx}x${logoPx}")
                .crossfade(false)
                .build()
        }
    }
    val playingAccent = GuidePlayingAccent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(layout.rowHeightDp.dp)
            .padding(horizontal = 8.dp, vertical = 1.dp)
            .clip(TiviMateStyle.ShapeXs)
            .background(if (isFocused) TiviMateStyle.SelectedSurface else Color.Transparent)
            .border(
                if (isFocused) 1.5.dp else 0.dp,
                if (isFocused) TiviMateStyle.FocusSurface else Color.Transparent,
                TiviMateStyle.ShapeXs
            )
            .drawWithContent {
                drawContent()
                if (isPlaying) {
                    val markerWidth = 3.dp.toPx()
                    val start = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width - markerWidth
                    drawRect(
                        color = playingAccent,
                        topLeft = Offset(start, 0f),
                        size = Size(markerWidth, size.height),
                    )
                }
            }
            .then(entryFocusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .focusProperties {
                if (lockFocus) {
                    left = FocusRequester.Cancel
                    right = FocusRequester.Cancel
                    up = FocusRequester.Cancel
                    down = FocusRequester.Cancel
                } else if (clampUp) {
                    // In travelled time, the explicit recovery action is one Up from row one.
                    up = upFocusRequester ?: FocusRequester.Cancel
                }
            }
            .onFocusChanged { isFocused = it.isFocused }
            .onPreviewKeyEvent { event ->
                // The decision lives in GuideChannelRowKeyPolicy (B106: MENU used to do nothing here).
                when (
                    GuideChannelRowKeyPolicy.actionFor(
                        key = event.key,
                        isKeyDown = event.type == KeyEventType.KeyDown,
                        rowFocused = isFocused,
                        lockFocus = lockFocus,
                        timelineActive = timelineActive,
                        canExitCategory = onExitCategory != null,
                    )
                ) {
                    GuideChannelRowKeyPolicy.Action.PASS -> false
                    GuideChannelRowKeyPolicy.Action.CONSUME -> true
                    GuideChannelRowKeyPolicy.Action.ENTER_TIMELINE -> { onEnterTimeline(); true }
                    GuideChannelRowKeyPolicy.Action.EXIT_CATEGORY -> { onExitCategory?.invoke(); true }
                    GuideChannelRowKeyPolicy.Action.OPEN_CHANNEL_MENU -> { onHide(); true }
                }
            }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Fixed TiviMate channel identity block. Focused channel block gets crisp light highlight!
        Row(
            modifier = Modifier
                .width(layout.channelWidthDp.dp)
                .fillMaxHeight()
                .padding(vertical = 2.dp)
                .clip(TiviMateStyle.ShapeXs)
                .background(if (isFocused) TiviMateStyle.FocusSurface else Color.Transparent)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = number.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = when {
                    isFocused -> TiviMateStyle.FocusSubContent
                    isPlaying -> GuidePlayingAccent
                    else -> TiviMateStyle.TextMuted
                },
                fontWeight = if (isPlaying || isFocused) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.width(26.dp),
                maxLines = 1
            )
            AsyncImage(
                model = logoRequest,
                contentDescription = null,
                modifier = Modifier.size(28.dp).clip(TiviMateStyle.ShapeXs)
            )
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isFocused) TiviMateStyle.FocusContent else TiviMateStyle.TextPrimary,
                    fontWeight = if (isFocused || isPlaying) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (isPlaying) {
                    GuidePlayingIndicator(color = if (isFocused) TiviMateStyle.FocusContent else GuidePlayingAccent)
                }
            }
            // The pin and favorite markers stay at the trailing edge of the channel label.
            if (isPinned) {
                Icon(
                    imageVector = Icons.Default.PushPin,
                    contentDescription = null,
                    tint = if (isFocused) TiviMateStyle.FocusContent else TiviMateStyle.Accent,
                    modifier = Modifier.size(12.dp)
                )
            }
            if (isFavorite) {
                Icon(
                    imageVector = Icons.Default.Star,
                    contentDescription = null,
                    tint = if (isFocused) TiviMateStyle.FocusContent else TiviMateStyle.Accent,
                    modifier = Modifier.size(12.dp)
                )
            }
        }
        GuideProgrammeCells(
            programmes = epg?.programmes ?: emptyList(),
            channel = channel,
            windowStartMs = windowStartMs,
            nowMs = nowMs,
            catchUpSupported = catchUpSupported,
            interactive = timelineActive,
            onProgrammeClick = onProgrammeClick,
            onProgrammeFocused = onProgrammeFocused,
            onTravel = onTravel,
            leadingEdgeFocus = leadingEdgeFocus,
            trailingEdgeFocus = trailingEdgeFocus,
            stripFocus = stripFocus,
            nowFraction = nowFraction,
            onExitTimeline = onBackOutOfTimeline,
        )
    }
}

/** Right of the video: focused channel's current programme, TiviMate-style — title, time range
 *  with a progress bar, minutes remaining, Playlist • Group breadcrumb, then description. */
@Composable
internal fun PreviewInfoPane(
    channelName: String?,
    epg: GuideEpg?,
    nowMs: Long,
    previewError: String?,
    modifier: Modifier = Modifier,
    inspectedProgramme: XtreamProgram? = null,
    viewedTimeMs: Long? = null,
    emptyGuideMessage: String? = null,
    directFullscreen: Boolean = false,
    playlistName: String = "",
    groupName: String = "",
    showSearchChip: Boolean = false,
    searchQuery: String = "",
    searchFocusRequester: FocusRequester? = null,
    onSearchClick: () -> Unit = {},
    onSearchMoveDown: () -> Unit = {},
    onSearchMoveLeft: () -> Unit = {},
) {
    Column(
        modifier = modifier.padding(start = 18.dp, end = 6.dp, top = 2.dp, bottom = 2.dp)
    ) {
        val currentEpg = remember(epg, nowMs, viewedTimeMs) { epg?.let { GuideWindowRows.atTime(it, viewedTimeMs ?: nowMs) } }
        val now = inspectedProgramme ?: currentEpg?.now
        val airingNow = now != null && nowMs in now.startMs until now.endMs
        val breadcrumb = remember(channelName, groupName, playlistName) {
            listOfNotNull(
                channelName?.takeIf { it.isNotBlank() },
                groupName.takeIf { it.isNotBlank() },
                playlistName.takeIf { it.isNotBlank() },
            ).joinToString("  •  ")
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = now?.title ?: channelName.orEmpty(),
                style = MaterialTheme.typography.titleLarge,
                color = TiviMateStyle.TextPrimary,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (showSearchChip && searchFocusRequester != null) {
                GuideSearchChip(
                    query = searchQuery,
                    focusRequester = searchFocusRequester,
                    onMoveDown = onSearchMoveDown,
                    onMoveLeft = onSearchMoveLeft,
                    onClick = onSearchClick,
                )
            }
        }
        if (previewError != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = previewError,
                style = MaterialTheme.typography.bodySmall,
                color = NuvioTheme.colors.Error,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
        } else if (now != null) {
            Spacer(Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = timeRange(now),
                    style = MaterialTheme.typography.labelMedium,
                    color = TiviMateStyle.TextPrimary,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
                if (airingNow) {
                    val durationMs = (now.endMs - now.startMs).coerceAtLeast(1L)
                    val progress = ((nowMs - now.startMs).toFloat() / durationMs).coerceIn(0f, 1f)
                    Box(
                        Modifier
                            .width(54.dp)
                            .height(3.dp)
                            .clip(TiviMateStyle.ShapePill)
                            .background(TiviMateStyle.Divider)
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(progress)
                                .fillMaxHeight()
                                .background(TiviMateStyle.Accent)
                        )
                    }
                    val remainingMin = ((now.endMs - nowMs) / 60_000L).coerceAtLeast(0L)
                    Text(
                        text = stringResource(R.string.iptv_guide_min_left, remainingMin),
                        style = MaterialTheme.typography.labelMedium,
                        color = TiviMateStyle.TextSecondary,
                        maxLines = 1
                    )
                }
                if (breadcrumb.isNotBlank()) {
                    Text(
                        text = breadcrumb,
                        style = MaterialTheme.typography.labelSmall,
                        color = TiviMateStyle.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
            if (now.description.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = now.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = TiviMateStyle.TextSecondary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            if (breadcrumb.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = breadcrumb,
                    style = MaterialTheme.typography.labelSmall,
                    color = TiviMateStyle.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = emptyGuideMessage ?: stringResource(R.string.iptv_guide_no_information),
                style = MaterialTheme.typography.bodySmall,
                color = TiviMateStyle.TextSecondary
            )
        }
        Spacer(Modifier.weight(1f))
        val nextProgramme = if (inspectedProgramme != null) {
            epg?.programmes?.filter { it.startMs >= inspectedProgramme.endMs }?.minByOrNull { it.startMs }
        } else currentEpg?.next
        nextProgramme?.let { next ->
            Text(
                text = stringResource(R.string.iptv_guide_next_programme, timeRange(next), next.title),
                style = MaterialTheme.typography.labelSmall,
                color = TiviMateStyle.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = stringResource(
                if (directFullscreen) R.string.iptv_guide_remote_hint_direct
                else R.string.iptv_guide_remote_hint
            ),
            style = MaterialTheme.typography.labelSmall,
            color = TiviMateStyle.TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun timeRange(p: XtreamProgram): String = "${guideHhMm(p.startMs)} – ${guideHhMm(p.endMs)}"

private val CATEGORY_COL_WIDTH = 216.dp
private val GUIDE_PREVIEW_START_PADDING = 14.dp
private val GUIDE_PREVIEW_END_PADDING = 14.dp
private val GUIDE_PREVIEW_TOP_PADDING = 10.dp
private val GUIDE_PREVIEW_BOTTOM_PADDING = 8.dp
private const val GUIDE_SKELETON_ROW_COUNT = 10

private val GuidePlayingAccent: Color
    @Composable @ReadOnlyComposable get() = TiviMateStyle.PlayingAccent

@Composable
private fun GuidePlayingIndicator(color: Color = GuidePlayingAccent) {
    Canvas(Modifier.size(11.dp)) {
        val barWidth = 2.dp.toPx()
        val barSpacing = 3.5.dp.toPx()

        fun drawBar(index: Int, heightFraction: Float) {
            val height = size.height * heightFraction
            drawRect(
                color = color,
                topLeft = Offset(index * barSpacing, size.height - height),
                size = Size(barWidth, height),
            )
        }

        drawBar(0, 0.55f)
        drawBar(1, 0.9f)
        drawBar(2, 0.7f)
    }
}

@Composable
private fun GuideSearchChip(
    query: String,
    focusRequester: FocusRequester,
    onMoveDown: () -> Unit,
    onMoveLeft: () -> Unit,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val latestOnMoveDown by rememberUpdatedState(onMoveDown)
    val latestOnMoveLeft by rememberUpdatedState(onMoveLeft)
    val hasQuery = query.isNotBlank()
    val label = if (hasQuery) query else stringResource(R.string.nav_search)
    Row(
        modifier = Modifier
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

/** F01: type a channel name for the guide's Search row. The keyboard opens with the dialog. */
@Composable
private fun GuideSearchDialog(
    initialQuery: String,
    onSearch: (String) -> Unit,
    onClear: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initialQuery) }
    val fieldFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fieldFocus.requestFocus() } }
    NuvioDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.iptv_guide_search_channels),
        subtitle = stringResource(R.string.iptv_guide_search_description),
        width = 520.dp
    ) {
        androidx.compose.material3.OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().focusRequester(fieldFocus),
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
        Button(onClick = { onSearch(text) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.iptv_guide_search_action)) }
        if (initialQuery.isNotBlank()) {
            Button(onClick = onClear, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.iptv_vod_search_clear)) }
        }
        Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_cancel)) }
    }
}
