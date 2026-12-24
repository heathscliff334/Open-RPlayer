package dev.openrplayer.mobile.player

import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

// MKV files often carry the "bibliographic" ISO 639-2 codes, which Locale does not list.
private val BIBLIOGRAPHIC = mapOf(
    "alb" to "sq", "arm" to "hy", "baq" to "eu", "bur" to "my", "chi" to "zh", "cze" to "cs", "dut" to "nl",
    "fre" to "fr", "geo" to "ka", "ger" to "de", "gre" to "el", "ice" to "is", "mac" to "mk", "mao" to "mi",
    "may" to "ms", "per" to "fa", "rum" to "ro", "slo" to "sk", "tib" to "bo", "wel" to "cy",
)

private val THREE_LETTER by lazy {
    Locale.getISOLanguages().associateBy { runCatching { Locale(it).isO3Language }.getOrDefault(it) } + BIBLIOGRAPHIC
}

/** "eng", "en" or "pt-BR" to "English" or "Portuguese"; null for an unknown or missing code. */
internal fun languageName(code: String): String? {
    val primary = code.substringBefore('-').substringBefore('_').lowercase()
    if (primary.isEmpty() || primary == "und") return null
    val short = THREE_LETTER[primary] ?: primary
    val name = Locale(short).getDisplayLanguage(Locale.ENGLISH)
    return name.takeIf { it.isNotEmpty() && !it.equals(short, ignoreCase = true) }
}

private fun codecName(codec: String) = when {
    codec == "subrip" -> "SRT"
    codec == "ass" || codec == "ssa" -> "ASS"
    codec == "hdmv_pgs_subtitle" -> "PGS"
    codec == "dvd_subtitle" -> "VobSub"
    codec == "webvtt" -> "VTT"
    codec == "mov_text" -> "Text"
    codec == "eac3" -> "E-AC3"
    codec == "truehd" -> "TrueHD"
    codec == "opus" -> "Opus"
    codec == "vorbis" -> "Vorbis"
    codec.startsWith("pcm") -> "PCM"
    else -> codec.uppercase()
}

private fun channels(count: Int) = when (count) {
    0 -> ""
    1 -> "Mono"
    2 -> "Stereo"
    6 -> "5.1"
    8 -> "7.1"
    else -> "${count}ch"
}

/** Audio and subtitle tracks from mpv's `track-list` as JSON. */
internal fun parseTracks(json: String): Pair<List<Track>, List<Track>> {
    val array = runCatching { JSONArray(json) }.getOrDefault(JSONArray())
    val all = List(array.length()) { array.getJSONObject(it) }
    fun track(item: JSONObject): Track {
        val id = item.getInt("id")
        val external = item.optBoolean("external")
        val title = item.optString("title")
        // An external file is best known by its name, which is passed as its title.
        val label = title.takeIf { external && it.isNotEmpty() }
            ?: languageName(item.optString("lang"))
            ?: title.ifEmpty { "Track $id" }
        val detail = listOf(
            channels(item.optInt("demux-channel-count")),
            codecName(item.optString("codec")),
        ).filter { it.isNotEmpty() }.joinToString(" ")
        return Track(id, label, detail, item.optBoolean("selected"))
    }
    fun of(type: String) = all.filter { it.optString("type") == type }.map(::track)
    return of("audio") to of("sub")
}

internal fun resolutionName(width: Int, height: Int): String {
    val long = maxOf(width, height)
    val short = minOf(width, height)
    return when {
        long >= 3800 || short >= 2000 -> "4K"
        long >= 2500 || short >= 1400 -> "1440p"
        long >= 1900 || short >= 1000 -> "1080p"
        long >= 1270 || short >= 700 -> "720p"
        else -> ""
    }
}

internal fun joinDetail(vararg parts: String) = parts.filter { it.isNotEmpty() }.joinToString(" · ")
