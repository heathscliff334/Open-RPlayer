package dev.openrplayer.mobile.player

// libmpv would also open edl://, av://, file:// and bare paths, so only these three ever reach it.
private val PLAYABLE = Regex("(?i)(content|https?)://.+")
private val WEB = Regex("(?i)https?://.+")

/** The trimmed address when it may be played, otherwise null. */
fun playableUri(text: String): String? = text.trim().takeIf(PLAYABLE::matches)

/** The trimmed address when it is a web stream, otherwise null. */
fun webUri(text: String): String? = text.trim().takeIf(WEB::matches)
