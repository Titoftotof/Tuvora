package com.nuvio.tv.core.analytics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsConsentPolicyTest {

    /** Fork privacy policy: third-party diagnostics stay off by default on fresh installs. */
    @Test
    fun `an untouched install does not report by default`() {
        assertFalse(resolveDiagnosticsEnabled(stored = null))
    }

    /** An explicit no is a decision, and survives the change of default. */
    @Test
    fun `an explicit opt-out is preserved`() {
        assertFalse(resolveDiagnosticsEnabled(stored = false))
    }

    @Test
    fun `an explicit opt-in is preserved`() {
        assertTrue(resolveDiagnosticsEnabled(stored = true))
    }

    /** Only an absent value may be defaulted; a stored value is authoritative either way. */
    @Test
    fun `a stored value always wins over the default`() {
        assertEquals(false, resolveDiagnosticsEnabled(stored = false))
        assertEquals(true, resolveDiagnosticsEnabled(stored = true))
    }
}
