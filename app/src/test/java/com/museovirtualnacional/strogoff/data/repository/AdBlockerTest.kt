package com.museovirtualnacional.strogoff.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockerTest {

    @Test
    fun parseDomainFromLine_handlesHostsOisdAndEasyList() {
        assertEquals("ads.example.com", AdBlocker.parseDomainFromLine("0.0.0.0 ads.example.com"))
        assertEquals("tracker.site.net", AdBlocker.parseDomainFromLine("127.0.0.1 tracker.site.net # comment"))
        assertEquals("wild.ads.io", AdBlocker.parseDomainFromLine("*.wild.ads.io"))
        assertEquals("doubleclick.net", AdBlocker.parseDomainFromLine("||doubleclick.net^"))
        assertEquals("adserver.org", AdBlocker.parseDomainFromLine("||adserver.org^\$third-party"))
        assertNull(AdBlocker.parseDomainFromLine("# comment line"))
        assertNull(AdBlocker.parseDomainFromLine("@@||allowed.com^"))
        assertNull(AdBlocker.parseDomainFromLine("example.com##.ad-banner"))
        assertNull(AdBlocker.parseDomainFromLine("0.0.0.0 localhost"))
    }

    @Test
    fun isBlocked_blocksCommonAdsAndSubdomainsButNotMainFrame() {
        assertTrue(AdBlocker.isBlocked("https://securepubads.g.doubleclick.net/gampad/ads?iu=123", isMainFrame = false))
        assertTrue(AdBlocker.isBlocked("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js", isMainFrame = false))
        assertTrue(AdBlocker.isBlocked("https://cdn.taboola.com/libtrc/impl.js", isMainFrame = false))
        assertFalse(AdBlocker.isBlocked("https://elpais.com/internacional/2026/noticia.html", isMainFrame = false))
        assertFalse(AdBlocker.isBlocked("https://doubleclick.net/main", isMainFrame = true))
    }
}
