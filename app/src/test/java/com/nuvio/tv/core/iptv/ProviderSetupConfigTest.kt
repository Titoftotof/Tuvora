package com.nuvio.tv.core.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Security L4: never fall back or send tokens to official tuvora.co; M6: store flavours skip add-ons. */
class ProviderSetupConfigTest {

    @Test
    fun `official tuvora host is always rejected and default is disabled`() {
        assertEquals("http://10.0.2.2:3000", ProviderSetupConfig.resolveBase("http://10.0.2.2:3000/", isDebug = true))
        assertEquals("cleartext rejected in release", "", ProviderSetupConfig.resolveBase("http://10.0.2.2:3000", isDebug = false))
        assertEquals("official host rejected in release", "", ProviderSetupConfig.resolveBase("https://tuvora.co", isDebug = false))
        assertEquals("official host rejected in debug", "", ProviderSetupConfig.resolveBase("https://tuvora.co/", isDebug = true))
        assertEquals("official subdomain rejected", "", ProviderSetupConfig.resolveBase("https://api.tuvora.co", isDebug = false))
        assertEquals("https://selfhosted.example", ProviderSetupConfig.resolveBase("https://selfhosted.example/", isDebug = false))
        assertEquals("", ProviderSetupConfig.resolveBase("", isDebug = true))
    }

    @Test
    fun `the token never goes to official tuvora or blank hosts`() {
        assertFalse("official host", ProviderSetupConfig.sendsToken(true, "https://tuvora.co", isDebug = false))
        assertFalse("blank base", ProviderSetupConfig.sendsToken(true, "", isDebug = false))
        assertFalse("another backend", ProviderSetupConfig.sendsToken(false, "https://selfhosted.example", isDebug = false))
        assertFalse("cleartext in release", ProviderSetupConfig.sendsToken(true, "http://10.0.0.5", isDebug = false))
        assertTrue("self-hosted https", ProviderSetupConfig.sendsToken(true, "https://selfhosted.example", isDebug = false))
        assertTrue("local test stack", ProviderSetupConfig.sendsToken(true, "http://10.0.2.2:3000", isDebug = true))
    }

    @Test
    fun `store flavours skip the package add-ons on redeem, full builds do not`() {
        assertTrue(RedeemAddonsPolicy.skipAddons(addonsEnabled = false))
        assertFalse(RedeemAddonsPolicy.skipAddons(addonsEnabled = true))
    }
}
