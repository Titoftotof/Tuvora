package com.nuvio.tv.ui.screens.iptv

import com.nuvio.tv.playback.core.DeliveryType
import com.nuvio.tv.playback.core.ProviderSourceType

/**
 * Decides how an IPTV catch-up seek executes.
 *
 * HLS (`.m3u8`) replays and in-buffer seeks use the player's native `seekTo`.
 *
 * Raw MPEG-TS (`.ts`) Xtream timeshift servers commonly advertise `Accept-Ranges: bytes` and return
 * `206 Partial Content` with byte-exact `Content-Range` headers while actually snapping the stream
 * payload to coarse archive chunk boundaries (e.g. 4-minute segments). Out-of-buffer byte-range
 * binary search then stalls for 20-60 seconds in interpolation probes and/or multi-minute software
 * decode catches. Re-tuning the Xtream `/timeshift/` URL at the requested whole minute starts
 * playback at the new position in ~1-2 seconds with zero byte-range probing.
 */
internal sealed interface ReplaySeekDecision {
    /** Seek within the active engine stream at [localPositionMs] (relative to the current stream start). */
    data class NativeSeek(val localPositionMs: Long) : ReplaySeekDecision

    /** Re-tune the Xtream timeshift stream starting at [newBaseOffsetMs] from programme start. */
    data class TimeshiftRetune(val newBaseOffsetMs: Long) : ReplaySeekDecision
}

internal object ReplaySeekPolicy {
    const val MINUTE_MS = 60_000L
    private const val HALF_MINUTE_MS = 30_000L
    const val IN_BUFFER_SAFETY_MARGIN_MS = 2_000L

    fun decide(
        targetMs: Long,
        currentPositionMs: Long,
        baseOffsetMs: Long,
        localBufferedPositionMs: Long,
        ceilingMs: Long,
        windowDurationMs: Long,
        sourceType: ProviderSourceType,
        delivery: DeliveryType?,
    ): ReplaySeekDecision {
        val localTargetMs = (targetMs - baseOffsetMs).coerceAtLeast(0L)
        if (sourceType != ProviderSourceType.XTREAM || delivery != DeliveryType.RAW_TRANSPORT_STREAM) {
            return ReplaySeekDecision.NativeSeek(localTargetMs)
        }

        val localCurrentMs = (currentPositionMs - baseOffsetMs).coerceAtLeast(0L)
        val insideForwardBuffer =
            targetMs >= currentPositionMs &&
                localTargetMs >= localCurrentMs &&
                localBufferedPositionMs > IN_BUFFER_SAFETY_MARGIN_MS &&
                localTargetMs <= localBufferedPositionMs - IN_BUFFER_SAFETY_MARGIN_MS
        if (insideForwardBuffer) {
            return ReplaySeekDecision.NativeSeek(localTargetMs)
        }

        // Leave at least one minute of archive remaining for the Xtream `duration` parameter.
        val maxBaseOffsetMs =
            ((minOf(ceilingMs, windowDurationMs - MINUTE_MS)) / MINUTE_MS).coerceAtLeast(0L) * MINUTE_MS
        if (maxBaseOffsetMs <= 0L) {
            return ReplaySeekDecision.NativeSeek(localTargetMs)
        }

        var snapped = ((targetMs + HALF_MINUTE_MS) / MINUTE_MS) * MINUTE_MS
        if (targetMs > currentPositionMs && snapped <= currentPositionMs) {
            snapped = ((currentPositionMs / MINUTE_MS) + 1L) * MINUTE_MS
        } else if (targetMs < currentPositionMs && snapped >= currentPositionMs) {
            snapped = (targetMs / MINUTE_MS) * MINUTE_MS
        }
        snapped = snapped.coerceIn(0L, maxBaseOffsetMs)

        if (snapped == baseOffsetMs) {
            return when {
                targetMs <= baseOffsetMs || targetMs < currentPositionMs ->
                    ReplaySeekDecision.NativeSeek(0L)
                targetMs > currentPositionMs && snapped + MINUTE_MS <= maxBaseOffsetMs ->
                    ReplaySeekDecision.TimeshiftRetune(snapped + MINUTE_MS)
                else ->
                    ReplaySeekDecision.NativeSeek(localTargetMs)
            }
        }
        return ReplaySeekDecision.TimeshiftRetune(snapped)
    }
}
