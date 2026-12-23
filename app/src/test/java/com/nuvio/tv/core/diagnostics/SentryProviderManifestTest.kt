package com.nuvio.tv.core.diagnostics

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SentryProviderManifestTest {

    @Test
    fun sentryPerformanceProviderIsRemovedFromTheMergedManifest() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val provider = Regex("""<provider\b[^>]*>""").findAll(manifest)
            .map { it.value }
            .firstOrNull { "io.sentry.android.core.SentryPerformanceProvider" in it }
        assertTrue("SentryPerformanceProvider entry missing from the main manifest", provider != null)
        assertTrue("SentryPerformanceProvider must carry tools:node=\"remove\"", "tools:node=\"remove\"" in provider!!)
    }
}
