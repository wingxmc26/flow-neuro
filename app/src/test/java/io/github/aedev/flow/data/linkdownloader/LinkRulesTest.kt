package io.github.aedev.flow.data.linkdownloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinkRulesTest {
    @Test
    fun `finds the link inside shared text`() {
        assertEquals("https://vm.tiktok.com/abc/", LinkRules.firstUrl("Watch this https://vm.tiktok.com/abc/ now"))
        assertEquals("https://fb.watch/x", LinkRules.firstUrl("(https://fb.watch/x)."))
    }

    @Test
    fun `rejects text without a web link`() {
        assertNull(LinkRules.firstUrl("file:///sdcard/a.mp4"))
        assertNull(LinkRules.firstUrl("hello"))
    }

    @Test
    fun `names vertical video by its short side`() {
        assertEquals(listOf(1080, 720), LinkRules.qualities(listOf(720 to 1280, 1080 to 1920, 1280 to 720, 0 to 0)))
    }

    @Test
    fun `caps the resolution only when one is chosen`() {
        assertEquals("res:720,vcodec:h264,ext:mp4:m4a", LinkRules.sortOrder(720))
        assertEquals("res,vcodec:h264,ext:mp4:m4a", LinkRules.sortOrder(0))
    }
}
