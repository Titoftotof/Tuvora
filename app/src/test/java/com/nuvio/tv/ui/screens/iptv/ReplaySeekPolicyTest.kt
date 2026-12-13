package com.nuvio.tv.ui.screens.iptv

import com.nuvio.tv.playback.core.DeliveryType
import com.nuvio.tv.playback.core.ProviderSourceType
import org.junit.Assert.assertEquals
import org.junit.Test

class ReplaySeekPolicyTest {
    private val oneHourMs = 60 * 60_000L
    private val ceilingMs = oneHourMs - 5_000L

    @Test
    fun `HLS replay always uses native seek`() {
        val decision = ReplaySeekPolicy.decide(
            targetMs = 10 * 60_000L,
            currentPositionMs = 15_000L,
            baseOffsetMs = 0L,
            localBufferedPositionMs = 30_000L,
            ceilingMs = ceilingMs,
            windowDurationMs = oneHourMs,
            sourceType = ProviderSourceType.XTREAM,
            delivery = DeliveryType.HLS,
        )
        assertEquals(ReplaySeekDecision.NativeSeek(10 * 60_000L), decision)
    }

    @Test
    fun `raw TS forward seek inside buffer stays native and instant`() {
        val decision = ReplaySeekPolicy.decide(
            targetMs = 20_000L,
            currentPositionMs = 10_000L,
            baseOffsetMs = 0L,
            localBufferedPositionMs = 26_000L,
            ceilingMs = ceilingMs,
            windowDurationMs = oneHourMs,
            sourceType = ProviderSourceType.XTREAM,
            delivery = DeliveryType.RAW_TRANSPORT_STREAM,
        )
        assertEquals(ReplaySeekDecision.NativeSeek(20_000L), decision)
    }

    @Test
    fun `raw TS forward seek inside buffer accounts for base offset`() {
        val decision = ReplaySeekPolicy.decide(
            targetMs = 10 * 60_000L + 15_000L,
            currentPositionMs = 10 * 60_000L + 5_000L,
            baseOffsetMs = 10 * 60_000L,
            localBufferedPositionMs = 25_000L,
            ceilingMs = ceilingMs,
            windowDurationMs = oneHourMs,
            sourceType = ProviderSourceType.XTREAM,
            delivery = DeliveryType.RAW_TRANSPORT_STREAM,
        )
        assertEquals(ReplaySeekDecision.NativeSeek(15_000L), decision)
    }

    @Test
    fun `raw TS out-of-buffer forward jump retunes timeshift URL at nearest minute`() {
        val decision = ReplaySeekPolicy.decide(
            targetMs = 10 * 60_000L + 18_000L,
            currentPositionMs = 15_000L,
            baseOffsetMs = 0L,
            localBufferedPositionMs = 25_000L,
            ceilingMs = ceilingMs,
            windowDurationMs = oneHourMs,
            sourceType = ProviderSourceType.XTREAM,
            delivery = DeliveryType.RAW_TRANSPORT_STREAM,
        )
        assertEquals(ReplaySeekDecision.TimeshiftRetune(10 * 60_000L), decision)

        val roundUp = ReplaySeekPolicy.decide(
            targetMs = 10 * 60_000L + 42_000L,
            currentPositionMs = 15_000L,
            baseOffsetMs = 0L,
            localBufferedPositionMs = 25_000L,
            ceilingMs = ceilingMs,
            windowDurationMs = oneHourMs,
            sourceType = ProviderSourceType.XTREAM,
            delivery = DeliveryType.RAW_TRANSPORT_STREAM,
        )
        assertEquals(ReplaySeekDecision.TimeshiftRetune(11 * 60_000L), roundUp)
    }

    @Test
    fun `raw TS out-of-buffer forward seek never jumps backwards when rounding`() {
        val decision = ReplaySeekPolicy.decide(
            targetMs = 2 * 60_000L + 27_000L,
            currentPositionMs = 2 * 60_000L + 5_000L,
            baseOffsetMs = 2 * 60_000L,
            localBufferedPositionMs = 15_000L,
            ceilingMs = ceilingMs,
            windowDurationMs = oneHourMs,
            sourceType = ProviderSourceType.XTREAM,
            delivery = DeliveryType.RAW_TRANSPORT_STREAM,
        )
        assertEquals(ReplaySeekDecision.TimeshiftRetune(3 * 60_000L), decision)
    }

    @Test
    fun `raw TS backward seek retunes to earlier minute and never jumps forward`() {
        val backTenMin = ReplaySeekPolicy.decide(
            targetMs = 2 * 60_000L + 10_000L,
            currentPositionMs = 12 * 60_000L + 10_000L,
            baseOffsetMs = 12 * 60_000L,
            localBufferedPositionMs = 25_000L,
            ceilingMs = ceilingMs,
            windowDurationMs = oneHourMs,
            sourceType = ProviderSourceType.XTREAM,
            delivery = DeliveryType.RAW_TRANSPORT_STREAM,
        )
        assertEquals(ReplaySeekDecision.TimeshiftRetune(2 * 60_000L), backTenMin)

        val smallBack = ReplaySeekPolicy.decide(
            targetMs = 2 * 60_000L + 35_000L,
            currentPositionMs = 2 * 60_000L + 55_000L,
            baseOffsetMs = 2 * 60_000L,
            localBufferedPositionMs = 70_000L,
            ceilingMs = ceilingMs,
            windowDurationMs = oneHourMs,
            sourceType = ProviderSourceType.XTREAM,
            delivery = DeliveryType.RAW_TRANSPORT_STREAM,
        )
        // Same baseOffset (2m): rewinding to local 0 avoids binary search and socket reopen.
        assertEquals(ReplaySeekDecision.NativeSeek(0L), smallBack)
    }

    @Test
    fun `raw TS retune clamps to leave at least one minute of archive remaining`() {
        val decision = ReplaySeekPolicy.decide(
            targetMs = 59 * 60_000L + 50_000L,
            currentPositionMs = 10_000L,
            baseOffsetMs = 0L,
            localBufferedPositionMs = 25_000L,
            ceilingMs = ceilingMs,
            windowDurationMs = oneHourMs,
            sourceType = ProviderSourceType.XTREAM,
            delivery = DeliveryType.RAW_TRANSPORT_STREAM,
        )
        assertEquals(ReplaySeekDecision.TimeshiftRetune(59 * 60_000L), decision)
    }
}
