package dev.openrplayer.mobile.player

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

private const val MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000

/** Every video opened in the last 30 days and where to resume it, kept in one JSON file. */
class HistoryStore(
    private val file: File,
    private val thumbnails: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private data class Entry(
        val uri: String,
        val title: String,
        val detail: String,
        val size: Long,
        val position: Double?,
        val duration: Double,
        val openedAt: Long,
        val thumbnail: String?,
    )

    private val writer = Executors.newSingleThreadExecutor()
    private var entries = load()
    private val mutableRecent = MutableStateFlow(list())

    /** Newest first. */
    val recent: StateFlow<List<RecentVideo>> = mutableRecent.asStateFlow()

    @Synchronized
    fun opened(uri: String, title: String, detail: String, size: Long) {
        val old = find(uri)
        // A different size means the file was replaced, so its old position means nothing.
        val position = old?.position?.takeIf { old.size == size }
        val entry = Entry(uri, title, detail, size, position, old?.duration ?: 0.0, now(), old?.thumbnail)
        change(listOf(entry) + entries.filter { it.uri != uri })
    }

    /** Remembers a position between 5% and 95%; outside that range the video starts over. */
    @Synchronized
    fun savePosition(uri: String, position: Double, duration: Double) {
        if (duration <= 0 || position <= 0) return
        val old = find(uri) ?: return
        val progress = position / duration
        val kept = position.takeIf { progress > 0.05 && progress < 0.95 }
        if (kept == old.position && duration == old.duration) return
        replace(old.copy(position = kept, duration = duration))
    }

    @Synchronized
    fun resumePosition(uri: String, size: Long): Double? =
        find(uri)?.takeIf { it.size == size && it.openedAt >= now() - MAX_AGE_MS }?.position

    fun setThumbnail(uri: String, bitmap: Bitmap) {
        writer.execute {
            val name = "${uri.hashCode()}-${now()}.jpg"
            val written = runCatching {
                thumbnails.mkdirs()
                File(thumbnails, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it) }
            }.getOrDefault(false)
            synchronized(this) {
                val old = find(uri)
                if (written && old != null) replace(old.copy(thumbnail = name)) else File(thumbnails, name).delete()
            }
        }
    }

    @Synchronized
    fun remove(uri: String) = change(entries.filter { it.uri != uri })

    @Synchronized
    fun clear() = change(emptyList())

    /** Waits until everything so far is on disk. */
    fun flush() {
        writer.submit {}.get()
        writer.submit {}.get()
    }

    private fun find(uri: String) = entries.firstOrNull { it.uri == uri }

    private fun replace(entry: Entry) = change(entries.map { if (it.uri == entry.uri) entry else it })

    private fun change(changed: List<Entry>) {
        entries = changed.filter { it.openedAt >= now() - MAX_AGE_MS }.sortedByDescending { it.openedAt }
        mutableRecent.value = list()
        writer.execute(::write)
    }

    private fun list() = entries.map {
        val thumbnail = it.thumbnail?.let { name -> File(thumbnails, name) }?.takeIf(File::isFile)
        RecentVideo(it.uri, it.title, it.position, it.duration, it.openedAt, it.detail, thumbnail)
    }

    private fun load(): List<Entry> = runCatching {
        val array = JSONArray(file.readText())
        List(array.length()) { index ->
            val json = array.getJSONObject(index)
            Entry(
                uri = json.getString("uri"),
                title = json.getString("title"),
                detail = json.getString("detail"),
                size = json.getLong("size"),
                position = if (json.has("position")) json.getDouble("position") else null,
                duration = json.getDouble("duration"),
                openedAt = json.getLong("openedAt"),
                thumbnail = if (json.has("thumbnail")) json.getString("thumbnail") else null,
            )
        }.filter { playableUri(it.uri) != null && it.openedAt >= now() - MAX_AGE_MS }
            .sortedByDescending { it.openedAt }
    }.getOrDefault(emptyList())

    private fun write() {
        val snapshot = synchronized(this) { entries }
        runCatching {
            val array = JSONArray()
            for (entry in snapshot) {
                array.put(
                    JSONObject()
                        .put("uri", entry.uri)
                        .put("title", entry.title)
                        .put("detail", entry.detail)
                        .put("size", entry.size)
                        .put("position", entry.position)
                        .put("duration", entry.duration)
                        .put("openedAt", entry.openedAt)
                        .put("thumbnail", entry.thumbnail),
                )
            }
            file.parentFile?.mkdirs()
            // Rename so a crash mid-write cannot leave a truncated file.
            val partial = File(file.path + ".tmp")
            FileOutputStream(partial).use {
                it.write(array.toString().toByteArray())
                it.fd.sync()
            }
            check(partial.renameTo(file)) { "rename failed" }
        }.onFailure { Log.w("HistoryStore", "could not save history: ${it.javaClass.simpleName}") }
        // Thumbnails of videos that were removed, expired or given a newer one.
        val used = snapshot.mapNotNull { it.thumbnail }.toSet()
        thumbnails.listFiles()?.filter { it.name !in used }?.forEach { it.delete() }
    }

    companion object {
        private var instance: HistoryStore? = null

        /** The one store of the app, so that Home sees what the player saves. */
        @Synchronized
        fun get(context: Context): HistoryStore = instance ?: HistoryStore(
            File(context.applicationContext.filesDir, "history.json"),
            File(context.applicationContext.cacheDir, "thumbnails"),
        ).also { instance = it }
    }
}
