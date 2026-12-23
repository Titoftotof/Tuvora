package com.nuvio.tv.playback

import java.io.File
import java.util.zip.ZipFile
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards against Sentry TUVORA-ANDROID-TV-24: FFmpeg's ARMv5TE TrueHD filter
 * (`ff_mlp_filter_channel_arm`) runs past its buffers when a damaged block leaves
 * the block size at 0, causing SIGSEGV on 32-bit `armeabi-v7a` devices (e.g. Fire TV Stick).
 *
 * The shipped 32-bit `libffmpegJNI.so` must be built with `--disable-armv5te` while keeping
 * TrueHD decoding and AC-3 encoding intact across ARM ABIs.
 */
class FfmpegDecoderLibraryTest {

    private fun aar(): File {
        val root = generateSequence(File(System.getProperty("user.dir")!!).absoluteFile) { it.parentFile }
            .first { File(it, "settings.gradle.kts").exists() }
        return File(root, "app/libs/lib-decoder-ffmpeg-release.aar")
    }

    private fun library(abi: String): String = ZipFile(aar()).use { zip ->
        val entry = zip.getEntry("jni/$abi/libffmpegJNI.so")
        assertNotNull("Missing $abi libffmpegJNI.so in AAR", entry)
        String(zip.getInputStream(entry!!).use { it.readBytes() }, Charsets.ISO_8859_1)
    }

    @Test
    fun the32BitDecoderHasNoArmv5teTrueHdCode() {
        val so = library("armeabi-v7a")
        assertFalse("armeabi-v7a must not ship vulnerable ff_mlp_filter_channel_arm", so.contains("ff_mlp_filter_channel_arm"))
        assertFalse("armeabi-v7a must not ship ff_mlp_rematrix_channel_arm", so.contains("ff_mlp_rematrix_channel_arm"))
    }

    @Test
    fun everyArmAbiStillDecodesTrueHdAndEncodesAc3() {
        for (abi in listOf("armeabi-v7a", "arm64-v8a")) {
            val so = library(abi)
            assertTrue("$abi must still contain ff_truehd_decoder", so.contains("ff_truehd_decoder"))
            assertTrue("$abi must still contain ff_ac3_encoder", so.contains("ff_ac3_encoder"))
        }
    }
}
