package com.nuvio.tv.playback.media3

import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import com.nuvio.tv.playback.core.AudioMode
import com.nuvio.tv.playback.core.AudioOutputPreference
import com.nuvio.tv.playback.core.BufferingPreference
import com.nuvio.tv.playback.core.ContentType
import com.nuvio.tv.playback.core.DecoderMode
import com.nuvio.tv.playback.core.DecoderPreference
import com.nuvio.tv.playback.core.EngineType
import com.nuvio.tv.playback.core.FrameRatePreference
import com.nuvio.tv.playback.core.GraphOutputProfile
import com.nuvio.tv.playback.core.HdrPreference
import com.nuvio.tv.playback.core.PlaybackGraph
import com.nuvio.tv.playback.core.PlaybackRequest
import com.nuvio.tv.playback.core.PlaybackRequirements
import com.nuvio.tv.playback.core.ResourceBudget
import com.nuvio.tv.playback.core.SessionPriority
import com.nuvio.tv.playback.core.SessionProfile
import com.nuvio.tv.playback.core.StreamEvidence
import com.nuvio.tv.playback.core.SubtitleFidelity
import com.nuvio.tv.playback.core.SurfaceMode
import com.nuvio.tv.playback.core.VideoQualityIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@UnstableApi
class HardwareFirstLiveVideoTest {

    private data class FakeDecoder(
        val name: String,
        val software: Boolean,
        val supported: Boolean,
    )

    @Test
    fun `raw transport stream flags omit FLAG_DETECT_ACCESS_UNITS for MediaTek H264 stability`() {
        val flags = LiveTsExtractorFlags.rawTransportStream()
        assertEquals(
            "FLAG_DETECT_ACCESS_UNITS must not be set on live TS streams",
            0,
            flags and DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS,
        )
        assertTrue(flags and DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES != 0)
        assertTrue(flags and DefaultTsPayloadReaderFactory.FLAG_IGNORE_SPLICE_INFO_STREAM != 0)
    }

    @Test
    fun `software decoder names are detected case-insensitively`() {
        assertTrue(hasLiveSoftwareDecoderName("OMX.google.h264.decoder"))
        assertTrue(hasLiveSoftwareDecoderName("c2.android.hevc.decoder"))
        assertTrue(hasLiveSoftwareDecoderName("c2.google.av1.decoder"))
        assertTrue(hasLiveSoftwareDecoderName("OMX.ffmpeg.h264.decoder"))
        assertFalse(hasLiveSoftwareDecoderName("OMX.MTK.VIDEO.DECODER.AVC"))
        assertFalse(hasLiveSoftwareDecoderName("c2.mtk.avc.decoder"))
        assertFalse(hasLiveSoftwareDecoderName("c2.qti.avc.decoder"))
    }

    @Test
    fun `live video above 1080p threshold handles unknown and boundary sizes`() {
        assertFalse(isLiveVideoAbove1080p(-1, -1))
        assertFalse(isLiveVideoAbove1080p(1280, 720))
        assertFalse(isLiveVideoAbove1080p(1920, 1080))
        assertFalse(isLiveVideoAbove1080p(1920, 1088))
        assertTrue(isLiveVideoAbove1080p(2560, 1440))
        assertTrue(isLiveVideoAbove1080p(3840, 2160))
    }

    @Test
    fun `hardware decoders are preferred when a hardware decoder supports the format`() {
        val hw = FakeDecoder("c2.mtk.avc.decoder", software = false, supported = true)
        val sw = FakeDecoder("c2.android.avc.decoder", software = true, supported = true)

        val picked = hardwareFirstLiveVideoDecoders(
            mimeType = MimeTypes.VIDEO_H264,
            decoders = listOf(sw, hw),
            isSoftware = { it.software },
            supportsFormat = { it.supported },
            width = 1920,
            height = 1080,
            live = true,
        )

        assertEquals(listOf(hw), picked)
    }

    @Test
    fun `live UHD returns empty when no hardware decoder supports the format`() {
        val hw = FakeDecoder("c2.mtk.hevc.decoder", software = false, supported = false)
        val sw = FakeDecoder("c2.android.hevc.decoder", software = true, supported = true)

        val picked = hardwareFirstLiveVideoDecoders(
            mimeType = MimeTypes.VIDEO_H265,
            decoders = listOf(hw, sw),
            isSoftware = { it.software },
            supportsFormat = { it.supported },
            width = 3840,
            height = 2160,
            live = true,
        )

        assertTrue("live >1080p software decode must be blocked", picked.isEmpty())
    }

    @Test
    fun `1080p live and UHD VOD still allow software fallback when hardware cannot decode`() {
        val hw = FakeDecoder("c2.mtk.hevc.decoder", software = false, supported = false)
        val sw = FakeDecoder("c2.android.hevc.decoder", software = true, supported = true)

        val live1080p = hardwareFirstLiveVideoDecoders(
            mimeType = MimeTypes.VIDEO_H265,
            decoders = listOf(hw, sw),
            isSoftware = { it.software },
            supportsFormat = { it.supported },
            width = 1920,
            height = 1080,
            live = true,
        )
        assertEquals(listOf(hw, sw), live1080p)

        val vod4k = hardwareFirstLiveVideoDecoders(
            mimeType = MimeTypes.VIDEO_H265,
            decoders = listOf(hw, sw),
            isSoftware = { it.software },
            supportsFormat = { it.supported },
            width = 3840,
            height = 2160,
            live = false,
        )
        assertEquals(listOf(hw, sw), vod4k)
    }

    @Test
    fun `adapter plan flags live content accurately`() {
        val reqs = PlaybackRequirements(
            profile = SessionProfile.GUIDE,
            priority = SessionPriority.STARTUP_SPEED,
            qualityIntent = VideoQualityIntent.PREVIEW,
            displayModeSwitchAllowed = false,
            frameRatePreference = FrameRatePreference.OFF,
            hdrPreference = HdrPreference.AUTO,
            decoderPreference = DecoderPreference.AUTO,
            softwareDecodeFallbackAllowed = false,
            subtitleFidelity = SubtitleFidelity.COMPATIBLE,
            subtitlesEnabled = true,
            audioOutput = AudioOutputPreference.AUTO,
            pcmProcessingAllowed = true,
            buffering = BufferingPreference.RECOMMENDED,
            gpuRenderingAllowed = false,
            eligibleEngines = setOf(EngineType.MEDIA3),
            allowedSurfaceModes = setOf(SurfaceMode.SURFACE_VIEW),
            secureOutputRequired = false,
            resourceBudget = ResourceBudget(),
        )
        val graph = PlaybackGraph(
            id = "media3",
            engine = EngineType.MEDIA3,
            outputProfile = GraphOutputProfile.MEDIA3_STANDARD,
            decoderMode = DecoderMode.HARDWARE,
            audioMode = AudioMode.DECODE,
            surfaceMode = SurfaceMode.SURFACE_VIEW,
        )

        val livePlan = Media3AdapterPlanFactory.create(
            PlaybackRequest("https://example.test/live.ts", contentType = ContentType.LIVE),
            StreamEvidence(),
            graph,
            reqs,
        )
        val vodPlan = Media3AdapterPlanFactory.create(
            PlaybackRequest("https://example.test/movie.mp4", contentType = ContentType.VOD),
            StreamEvidence(),
            graph,
            reqs,
        )

        assertTrue(livePlan.live)
        assertFalse(vodPlan.live)
    }
}
