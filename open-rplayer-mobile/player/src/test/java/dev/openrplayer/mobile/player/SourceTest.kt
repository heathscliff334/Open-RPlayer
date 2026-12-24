package dev.openrplayer.mobile.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SourceTest {
    @Test
    fun playsOnlyContentAndWebAddresses() {
        assertEquals("HTTPS://x.test/v.mp4", playableUri(" HTTPS://x.test/v.mp4 "))
        assertEquals("http://x.test/v.mp4?t=1", playableUri("http://x.test/v.mp4?t=1\n"))
        assertEquals("Content://media/external/video/1", playableUri("Content://media/external/video/1"))
        for (refused in listOf(
            "", "  ", "https://", "/sdcard/a.mkv", "a.mkv", "file:///sdcard/a.mkv", "edl://whatever",
            "av://lavfi:testsrc", "fd://3", "fdclose://3", "lavf://x", "memory://x", "smb://host/a",
            "httpx://x.test", " edl://https://x.test", "lavf:https://x.test", "https:/x.test",
            "https://a.test/v\nedl://x",
        )) {
            assertNull(refused, playableUri(refused))
        }
    }

    @Test
    fun webAddressesLeaveOutContent() {
        assertEquals("http://x.test/a", webUri("http://x.test/a"))
        assertNull(webUri("content://x/a"))
    }
}
