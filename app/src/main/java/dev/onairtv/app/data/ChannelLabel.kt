package dev.onairtv.app.data

/** A channel name split into the part to read and the notes around it, e.g. `1080p`, `Geo-blocked`. */
data class ChannelLabel(val title: String, val tags: List<String>)

/** One `(720p)` or `[Not 24/7]` at the end of a name, the way iptv-org lists write them. */
private val TRAILING_TAG = Regex("""\s*(?:\((\d{3,4}[pi])\)|\[([^\[\]]+)])\s*$""", RegexOption.IGNORE_CASE)

/** Only the end of the name is read, so `"[adult swim] East"` or `"Rai 3 (Italy)"` stay whole. */
fun channelLabel(name: String): ChannelLabel {
    var title = name.trim()
    val tags = ArrayDeque<String>()
    while (true) {
        val match = TRAILING_TAG.find(title) ?: break
        val rest = title.substring(0, match.range.first)
        if (rest.isBlank()) break // a channel called just "[adult swim]" keeps its name
        tags.addFirst(match.groupValues[1].lowercase().ifEmpty { match.groupValues[2].trim() })
        title = rest
    }
    return ChannelLabel(title, tags.toList())
}
