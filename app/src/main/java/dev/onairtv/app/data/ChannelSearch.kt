package dev.onairtv.app.data

import java.text.Normalizer

/** A programme a search found, and the channel showing it. */
data class ProgrammeHit(val channel: Channel, val programme: Programme)

/**
 * Channel and programme search. Case- and accent-insensitive, and every word of the query must appear
 * somewhere in the name, in any order: "news bbc" finds "BBC World News".
 */
object ChannelSearch {

    private val combiningMarks = Regex("\\p{Mn}+")
    private val whitespace = Regex("\\s+")

    fun filter(channels: List<Channel>, query: String): List<Channel> {
        val terms = normalize(query).split(whitespace).filter { it.isNotEmpty() }
        if (terms.isEmpty()) return channels
        return channels.filter { channel ->
            val name = normalize(channel.name)
            terms.all { it in name }
        }
    }

    /**
     * Programmes with a matching title that are on at [atMillis] or later, soonest first. A single
     * letter finds nothing: it would match most of the guide.
     */
    fun programmes(
        channels: List<Channel>,
        guide: EpgGuide,
        query: String,
        atMillis: Long,
        limit: Int = 30,
    ): List<ProgrammeHit> {
        val terms = normalize(query).split(whitespace).filter { it.isNotEmpty() }
        if (terms.sumOf { it.length } < 2) return emptyList()
        return channels.asSequence()
            .flatMap { channel ->
                guide.programmes(channel).asSequence()
                    .filter { it.stop > atMillis }
                    .filter { programme ->
                        val title = normalize(programme.title)
                        terms.all { it in title }
                    }
                    .map { ProgrammeHit(channel, it) }
            }
            .sortedBy { it.programme.start }
            .take(limit)
            .toList()
    }

    private fun normalize(text: String): String =
        // Nothing to strip from plain ASCII, which is most of what a guide holds.
        if (text.all { it.code < 128 }) text.lowercase()
        else Normalizer.normalize(text, Normalizer.Form.NFD).replace(combiningMarks, "").lowercase()
}
