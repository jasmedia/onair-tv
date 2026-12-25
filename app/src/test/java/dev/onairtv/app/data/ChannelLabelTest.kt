package dev.onairtv.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ChannelLabelTest {

    private fun check(name: String, title: String, vararg tags: String) =
        assertEquals(ChannelLabel(title, tags.toList()), channelLabel(name))

    @Test
    fun splitsOffTrailingNotesInOrder() {
        check("Kairali News (720p)", "Kairali News", "720p")
        check("3Cat Exclusiu 1 (1080p) [Geo-blocked]", "3Cat Exclusiu 1", "1080p", "Geo-blocked")
        check("RTL (1080i) [Geo-blocked] [Not 24/7]", "RTL", "1080i", "Geo-blocked", "Not 24/7")
        check("Extra (576P)  ", "Extra", "576p")
    }

    @Test
    fun leavesEverythingElseInTheName() {
        check("BBC One", "BBC One")
        check("Rai 3 (Italy)", "Rai 3 (Italy)")
        check("[adult swim] East", "[adult swim] East")
        check("[adult swim]", "[adult swim]")
        check("(720p)", "(720p)")
        check("", "")
    }
}
