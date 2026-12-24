package dev.openrplayer.mobile.player

import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val VIDEO = "content://videos/a%20video.mkv"
private const val DAY = 24L * 60 * 60 * 1000

class HistoryStoreTest {
    private val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "history-test")
        .apply { deleteRecursively(); mkdirs() }
    private val file = File(dir, "history.json")
    private val thumbnails = File(dir, "thumbnails")
    private var time = 100 * DAY

    private fun load() = HistoryStore(file, thumbnails) { time }

    @After
    fun clean() {
        dir.deleteRecursively()
    }

    // The cases of the desktop test in ../src/history.rs.
    @Test
    fun survivesReloadAndForgetsFinishedVideos() {
        val history = load()
        history.opened(VIDEO, "a video.mkv", "MKV", 3)
        history.savePosition(VIDEO, 2.0, 100.0)
        assertNull("below 5%", history.resumePosition(VIDEO, 3))
        history.savePosition(VIDEO, 5.0, 100.0)
        assertNull("exactly 5%", history.resumePosition(VIDEO, 3))
        history.savePosition(VIDEO, 50.0, 100.0)
        history.flush()
        assertEquals(50.0, load().resumePosition(VIDEO, 3)!!, 0.0)
        assertNull("file replaced", load().resumePosition(VIDEO, 14))

        history.savePosition(VIDEO, 0.0, 100.0)
        history.savePosition(VIDEO, 60.0, 0.0)
        assertEquals("nothing known yet keeps the old one", 50.0, history.resumePosition(VIDEO, 3)!!, 0.0)
        history.savePosition(VIDEO, 95.0, 100.0)
        assertNull("exactly 95%", history.resumePosition(VIDEO, 3))
        history.savePosition(VIDEO, 99.0, 100.0)
        history.flush()
        assertNull("finished", load().resumePosition(VIDEO, 3))
        assertEquals("but still listed", 1, load().recent.value.size)
    }

    @Test
    fun newestFirstForThirtyDays() {
        val history = load()
        history.opened("https://x.test/1", "1", "", 0)
        time += DAY
        history.opened("https://x.test/2", "2", "", 0)
        history.savePosition("https://x.test/1", 30.0, 100.0)
        time += DAY
        history.opened("https://x.test/1", "1", "", 0)
        assertEquals(listOf("1", "2"), history.recent.value.map { it.title })
        assertEquals("reopening keeps the position", 30.0, history.recent.value[0].position!!, 0.0)
        history.flush()

        time += 29 * DAY + 1
        assertEquals(listOf("1"), load().recent.value.map { it.title })
        time += DAY
        assertEquals(0, load().recent.value.size)
    }

    @Test
    fun removingAndClearingDeleteThumbnails() {
        val history = load()
        val picture = Bitmap.createBitmap(32, 18, Bitmap.Config.ARGB_8888)
        history.opened("https://x.test/1", "1", "", 0)
        history.opened("https://x.test/2", "2", "", 0)
        history.setThumbnail("https://x.test/1", picture)
        history.setThumbnail("https://x.test/2", picture)
        history.setThumbnail("https://x.test/2", picture)
        history.setThumbnail("https://x.test/unknown", picture)
        history.flush()
        history.flush()
        assertEquals(2, thumbnails.list()!!.size)
        assertTrue(load().recent.value.all { it.thumbnail!!.length() > 0 })

        history.remove("https://x.test/2")
        history.flush()
        assertEquals(1, thumbnails.list()!!.size)
        history.savePosition("https://x.test/2", 30.0, 100.0)
        assertEquals("a removed video stays removed", 1, history.recent.value.size)
        history.clear()
        history.flush()
        assertEquals(0, thumbnails.list()!!.size)
        assertEquals(0, load().recent.value.size)
    }

    @Test
    fun corruptFileIsAnEmptyHistory() {
        for (text in listOf("", "{", "[1]", "[{\"uri\":\"https://x.test/1\"}]", "null")) {
            file.writeText(text)
            assertEquals(text, 0, load().recent.value.size)
        }
        val history = load()
        history.opened("https://x.test/1", "1", "", 0)
        history.flush()
        assertEquals(1, load().recent.value.size)
    }

    @Test
    fun unplayableEntriesInTheFileAreDropped() {
        file.writeText(
            "[{\"uri\":\"edl://x\",\"title\":\"x\",\"detail\":\"\",\"size\":0,\"duration\":0,\"openedAt\":$time}]",
        )
        assertEquals(0, load().recent.value.size)
    }
}
