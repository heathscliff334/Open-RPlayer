package dev.openrplayer.mobile.player

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.media.ImageReader
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.PixelCopy
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

private const val WIDTH = 1280
private const val HEIGHT = 720

class PlayerTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val arguments = InstrumentationRegistry.getArguments()
    private val thread = HandlerThread("frames").apply { start() }
    private val reader = ImageReader.newInstance(WIDTH, HEIGHT, PixelFormat.RGBX_8888, 3)
    private var frames = 0
    private val players = mutableListOf<MpvPlayer>()

    @Before
    fun setUp() {
        for (name in listOf("tiny.mkv", "tiny.webm", "external.srt")) {
            instrumentation.context.assets.open(name).use { from ->
                File(context.filesDir, name).outputStream().use { from.copyTo(it) }
            }
        }
        File(context.filesDir, "garbage.mkv").writeText("this is not a video".repeat(100))
        // The frames are only counted and dropped, so that mpv is never left without a free buffer.
        reader.setOnImageAvailableListener({ source ->
            source.acquireLatestImage()?.use { synchronized(this) { frames++ } }
        }, Handler(thread.looper))
    }

    @After
    fun tearDown() {
        onMain { players.forEach { it.destroy() } }
        reader.close()
        thread.quitSafely()
    }

    private fun content(name: String) = "content://dev.openrplayer.mobile.player.test.files/$name"

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun open(uri: String, start: Double? = null, surface: Boolean = true) = onMain {
        MpvPlayer(context, uri).also {
            players.add(it)
            it.start { start }
            if (surface) it.attachSurface(reader.surface, WIDTH, HEIGHT)
        }
    }

    private fun await(what: String, seconds: Int = 15, done: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + seconds * 1000
        while (!done()) {
            assertTrue("timed out waiting for $what", SystemClock.uptimeMillis() < end)
            Thread.sleep(50)
        }
    }

    private fun MpvPlayer.awaitReady() {
        await("ready") { state.value.status != Status.Loading }
        assertEquals(state.value.error, Status.Ready, state.value.status)
    }

    /** The picture once it has stopped changing. */
    private fun picture(): Bitmap {
        Thread.sleep(800)
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        var result = -1
        val copied = CountDownLatch(1)
        PixelCopy.request(reader.surface, bitmap, { result = it; copied.countDown() }, Handler(thread.looper))
        assertTrue(copied.await(5, TimeUnit.SECONDS))
        assertEquals(PixelCopy.SUCCESS, result)
        return bitmap
    }

    private fun save(name: String, bitmap: Bitmap) {
        File(context.getExternalFilesDir(null), "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    /** Rows of the picture that differ between the two, as a range; null when they look the same. */
    private fun changedRows(a: Bitmap, b: Bitmap): IntRange? {
        val rows = (0 until HEIGHT).filter { y ->
            (0 until WIDTH step 2).count { x ->
                val p = a.getPixel(x, y)
                val q = b.getPixel(x, y)
                Math.abs(Color.red(p) - Color.red(q)) + Math.abs(Color.green(p) - Color.green(q)) > 80
            } > 4
        }
        return if (rows.isEmpty()) null else rows.first()..rows.last()
    }

    @Test
    fun playsContentWithItsTracks() {
        val player = open(content("tiny.mkv"))
        player.awaitReady()
        await("tracks") { player.state.value.audioTracks.size == 2 && player.videoSize.value != null }
        val state = player.state.value
        assertEquals("tiny.mkv", state.title)
        assertEquals(listOf("English" to "5.1 AC3", "Japanese" to "Stereo AAC"), state.audioTracks.map { it.label to it.detail })
        assertEquals(listOf("English" to "SRT", "Indonesian" to "ASS"), state.subtitleTracks.map { it.label to it.detail })
        assertEquals(12.0, state.duration, 0.2)
        assertEquals("MKV", player.detail)
        assertEquals(640, player.videoSize.value!!.width)
        assertEquals(File(context.filesDir, "tiny.mkv").length(), player.fileSize)
        await("position to move") { player.state.value.position > 1 }

        onMain { player.selectAudio(state.audioTracks[1].id) }
        await("japanese") { player.state.value.audioTracks[1].selected }
        onMain { player.selectSubtitle(null) }
        await("subtitles off") { player.state.value.subtitleTracks.none { it.selected } }
        onMain { player.setSpeed(1.5) }
        await("speed") { player.state.value.speed == 1.5 }
        onMain { player.setFilled(true) }
        assertTrue(player.state.value.filled)

        onMain { player.seekTo(100.0) }
        await("end") { player.state.value.status == Status.Ended }
        assertTrue("keep-open pauses on the last frame", player.state.value.paused)
        onMain { player.togglePause() }
        await("replay") { player.state.value.status == Status.Ready && player.state.value.position < 3 }
    }

    @Test
    fun publishesAboutFiveTimesASecond() {
        val player = open(content("tiny.mkv"))
        player.awaitReady()
        var changes = 0
        var last = player.state.value.position
        val end = SystemClock.uptimeMillis() + 3000
        while (SystemClock.uptimeMillis() < end) {
            val now = player.state.value.position
            if (now != last) changes++
            last = now
            Thread.sleep(10)
        }
        Log.i("PlayerTest", "position changes in 3 s: $changes")
        assertTrue("$changes", changes in 8..17)
    }

    @Test
    fun startsAtTheResumePosition() {
        val player = open(content("tiny.mkv"), start = 6.0)
        player.awaitReady()
        assertEquals(6.0, player.state.value.position, 0.5)
    }

    @Test
    fun drawsSrtAssAndExternalSubtitles() {
        val player = open(content("tiny.mkv"), start = 2.0)
        onMain { player.setPaused(true) }
        player.awaitReady()
        await("tracks") { player.state.value.subtitleTracks.size == 2 }
        val (srt, ass) = player.state.value.subtitleTracks
        fun shown(id: Int?): Bitmap {
            onMain { player.selectSubtitle(id) }
            return picture()
        }
        val off = shown(null)
        save("sub-off", off)

        val srtPicture = shown(srt.id)
        save("sub-srt", srtPicture)
        val srtRows = changedRows(off, srtPicture)
        val assPicture = shown(ass.id)
        save("sub-ass", assPicture)
        val assRows = changedRows(off, assPicture)
        onMain { player.selectSubtitle(srt.id); player.controlsShown(true) }
        val lifted = picture()
        save("sub-srt-lifted", lifted)
        val liftedRows = changedRows(off, lifted)
        onMain { player.selectSubtitle(ass.id) }
        val assLifted = changedRows(off, picture())
        onMain { player.controlsShown(false); player.selectSubtitle(null) }

        var added: Boolean? = null
        onMain { player.addSubtitle(Uri.parse(content("external.srt"))) { added = it } }
        await("external subtitle") { added != null }
        assertTrue(added!!)
        val external = player.state.value.subtitleTracks.last()
        assertEquals("external.srt" to true, external.label to external.selected)
        val externalPicture = picture()
        save("sub-external", externalPicture)

        Log.i("PlayerTest", "srt $srtRows ass $assRows srt lifted $liftedRows ass lifted $assLifted")
        assertNotNull("SRT drawn", srtRows)
        assertNotNull("ASS drawn", assRows)
        assertNotNull("external drawn", changedRows(off, externalPicture))
        assertTrue("SRT lifted", liftedRows!!.last < srtRows!!.last - 80)
        assertTrue("ASS lifted: $assLifted from $assRows", assLifted!!.last < assRows!!.last - 80)

        var refused: Boolean? = null
        onMain { player.addSubtitle(Uri.parse(content("garbage.mkv"))) { refused = it } }
        await("refusal") { refused != null }
        assertEquals(false, refused)
    }

    // VP9 goes through MediaCodec even on the emulator, H.264 through the software decoder there.
    @Test
    fun survivesLosingTheSurface() {
        for (name in listOf("tiny.mkv", "tiny.webm")) {
            val player = open(content(name))
            player.awaitReady()
            val start = synchronized(this) { frames }
            await("first frames of $name") { synchronized(this) { frames > start + 3 } }
            repeat(3) {
                onMain { player.detachSurface() }
                Thread.sleep(300)
                val before = synchronized(this) { frames }
                onMain { player.attachSurface(reader.surface, WIDTH, HEIGHT) }
                await("$name frames again") { synchronized(this) { frames > before + 3 } }
            }
            assertEquals(Status.Ready, player.state.value.status)
            // A new size must reach mpv.
            onMain { player.attachSurface(reader.surface, WIDTH, HEIGHT / 2) }
            Thread.sleep(500)
            assertEquals(Status.Ready, player.state.value.status)
            onMain { player.destroy() }
        }
    }

    @Test
    fun takesASmallPictureForTheHistory() {
        val player = open(content("tiny.mkv"))
        player.awaitReady()
        await("size") { player.videoSize.value != null }
        Thread.sleep(1000)
        var picture: Bitmap? = null
        onMain { player.thumbnail { picture = it } }
        await("thumbnail") { picture != null }
        save("thumbnail", picture!!)
        assertEquals(320 to 180, picture!!.width to picture!!.height)
        val middle = picture!!.getPixel(160, 60)
        assertTrue("the blue picture, got ${Integer.toHexString(middle)}", Color.blue(middle) in 60..100)
    }

    @Test
    fun closesItsFileExactlyOnce() {
        fun open() = File("/proc/self/fd").listFiles()!!.count {
            runCatching { it.canonicalPath.endsWith("/tiny.mkv") }.getOrDefault(false)
        }
        repeat(5) {
            val player = open(content("tiny.mkv"))
            player.awaitReady()
            assertEquals(1, open())
            val before = SystemClock.uptimeMillis()
            onMain { player.destroy(); player.destroy() }
            Log.i("PlayerTest", "destroy took ${SystemClock.uptimeMillis() - before} ms")
            assertEquals(0, open())
            // Calls after destroy do nothing.
            onMain {
                player.togglePause(); player.seekTo(1.0); player.setSpeed(2.0); player.selectSubtitle(null)
                player.controlsShown(true); player.setFilled(true); player.detachSurface()
                player.attachSurface(reader.surface, WIDTH, HEIGHT); player.thumbnail {}
            }
        }
        // Destroyed before anything was opened.
        val player = onMain { MpvPlayer(context, content("tiny.mkv")).also { it.start { null }; it.destroy() } }
        Thread.sleep(500)
        assertEquals(0, open())
        assertEquals(Status.Loading, player.state.value.status)
    }

    private fun assertFails(uri: String, seconds: Int = 30) {
        val started = SystemClock.uptimeMillis()
        val player = open(uri)
        await("an error for this address", seconds) { player.state.value.status != Status.Loading }
        Log.i("PlayerTest", "failed after ${SystemClock.uptimeMillis() - started} ms: ${player.state.value.error}")
        assertEquals(Status.Error, player.state.value.status)
        assertNotNull(player.state.value.error)
        onMain { player.destroy() }
    }

    @Test
    fun explainsWhatCannotBePlayed() {
        assertFails(content("garbage.mkv"))
        assertFails(content("missing.mkv"))
        assertFails("content://no.such.provider/video")
        assertFails("edl://whatever")
        assertFails("/system/etc/hosts")
        assertFails("http://127.0.0.1:1/video.mp4")
    }

    // The tests below need something outside the test app; each runs only when told where it is.

    /** `-e silent <url>`: a server that never answers. */
    @Test
    fun givesUpOnASilentServer() {
        val url = arguments.getString("silent")
        assumeTrue(url != null)
        // Leaving while it is still loading must not block the main thread.
        val left = open(url!!)
        Thread.sleep(3000)
        val before = SystemClock.uptimeMillis()
        onMain { left.destroy() }
        val took = SystemClock.uptimeMillis() - before
        assertTrue("destroy took $took ms", took < 2000)
        assertFails(url, 60)
    }

    /** `-e stall <url>`: a stream that stops answering after it has started. */
    @Test
    fun givesUpOnAStalledStream() {
        val url = arguments.getString("stall")
        assumeTrue(url != null)
        val player = open(url!!)
        player.awaitReady()
        await("an error after the stall", 90) { player.state.value.status != Status.Ready }
        Log.i("PlayerTest", "stall ended as ${player.state.value.status} at ${player.state.value.position}")
        assertEquals(Status.Error, player.state.value.status)
    }

    /** `-e good <urls>`: addresses that must play, separated by commas. */
    @Test
    fun playsWebVideo() {
        val urls = arguments.getString("good")
        assumeTrue(urls != null)
        for (url in urls!!.split(',')) {
            val player = open(url)
            await("web video", 40) { player.state.value.status != Status.Loading }
            assertEquals("$url: ${player.state.value.error}", Status.Ready, player.state.value.status)
            await("playing", 30) { player.state.value.position > 1 }
            onMain { player.destroy() }
        }
    }

    /** `-e bad <urls>`: addresses with a certificate that must be refused. */
    @Test
    fun refusesBadCertificates() {
        val urls = arguments.getString("bad")
        assumeTrue(urls != null)
        for (url in urls!!.split(',')) assertFails(url, 60)
    }

    /** Videos pushed to the app's external files folder: `-e samples 1`. */
    @Test
    fun playsEverySample() {
        assumeTrue(arguments.getString("samples") != null)
        for (name in listOf("multi.mkv", "small.mp4", "small.webm", "small.avi")) {
            File(context.getExternalFilesDir(null), name).copyTo(File(context.filesDir, name), overwrite = true)
            val player = open(content(name))
            player.awaitReady()
            await("playing $name") { player.state.value.position > 1.5 && player.videoSize.value != null }
            val state = player.state.value
            Log.i(
                "PlayerTest",
                "$name ${player.videoSize.value} '${state.badge}' '${player.detail}' " +
                    "audio=${state.audioTracks.map { "${it.label}/${it.detail}" }} " +
                    "subs=${state.subtitleTracks.map { "${it.label}/${it.detail}" }}",
            )
            var picture: Bitmap? = null
            onMain { player.thumbnail { picture = it } }
            await("thumbnail $name") { picture != null }
            save("thumb-$name", picture!!)
            onMain { player.destroy() }
        }
    }
}
