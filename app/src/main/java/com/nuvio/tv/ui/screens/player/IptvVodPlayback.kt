package com.nuvio.tv.ui.screens.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal fun PlayerRuntimeController.isIptvVodPlayback(): Boolean {
    if (isCatchUpPlayback || isLiveContent()) return false
    val id = refreshableIptvVideoId()
    if (id != null && livePlayback.classifier.isLiveId(id)) return false
    // TMDB/IMDb playback retains the public title ID when the viewer switches editions.
    // Older player routes may carry only the IPTV catalog ID.
    return currentDeviceSourceKind?.let { it == "iptv" } ?: (id != null)
}

internal fun isIptvVodRefusal(iptvVod: Boolean, status: Int?): Boolean =
    iptvVod && status == 458

/** The UI previews each key press immediately. Commit only the last target to the network. */
internal class IptvSeekDebouncer {
    private var pending: Job? = null

    fun schedule(scope: CoroutineScope, commit: () -> Unit) {
        cancel()
        pending = scope.launch {
            delay(250L)
            pending = null
            commit()
        }
    }

    fun cancel() {
        pending?.cancel()
        pending = null
    }
}
