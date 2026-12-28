package dev.onairtv.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class UpdaterTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val now = 1_789_905_600_000L
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun updater(version: String = "0.1.3") =
        Updater(context, server.url("/latest").toString(), version)

    private fun release(tag: String, asset: String = "onair-tv.apk") = """
        {"tag_name": "$tag", "assets": [
          {"name": "notes.txt", "browser_download_url": "https://example.com/notes.txt"},
          {"name": "$asset", "size": 5, "digest": "sha256:ABC", "browser_download_url": "https://example.com/a"}
        ]}
    """

    private fun reply(body: String) = server.enqueue(MockResponse().setBody(body))

    @Test
    fun readsTheReleaseAndItsApk() {
        assertEquals(
            AppUpdate("0.1.4", "https://example.com/a", 5, "abc"),
            parseRelease(release("v0.1.4")),
        )
    }

    @Test
    fun ignoresRepliesWithoutAVersionOrAnApk() {
        assertNull(parseRelease(release("nightly")))
        assertNull(parseRelease(release("v0.1.4", asset = "source.zip")))
        assertNull(parseRelease("""{"message": "Not Found"}"""))
        assertNull(parseRelease("<html>"))
    }

    @Test
    fun comparesVersionsByNumber() {
        assertTrue(isNewerVersion("0.1.10", "0.1.9"))
        assertTrue(isNewerVersion("1.0.0", "0.9.9"))
        assertFalse(isNewerVersion("0.1.3", "0.1.3"))
        assertFalse(isNewerVersion("0.1.3", "0.2.0"))
        assertFalse(isNewerVersion("0.1.3", "dev"))
    }

    @Test
    fun checkIsDueAfterADayOrWhenTheClockWentBack() {
        assertFalse(isUpdateCheckDue(now, now + UPDATE_CHECK_MILLIS - 1))
        assertTrue(isUpdateCheckDue(now, now + UPDATE_CHECK_MILLIS))
        assertTrue(isUpdateCheckDue(now, now - 1))
    }

    @Test
    fun offersANewerReleaseAndAsksOnlyOnceADay() = runTest {
        reply(release("v0.1.4"))
        reply(release("v0.1.5"))
        assertEquals("0.1.4", updater().check(now)?.version)
        assertEquals("0.1.4", updater().check(now + 1)?.version)
        assertEquals(1, server.requestCount)
        assertEquals("0.1.5", updater().check(now + UPDATE_CHECK_MILLIS)?.version)
    }

    @Test
    fun offersNothingOnceUpdated() = runTest {
        reply(release("v0.1.4"))
        updater().check(now)
        assertNull(updater("0.1.4").check(now + 1))
    }

    @Test
    fun aFailedCheckKeepsTheLastReplyAndIsTriedAgain() = runTest {
        reply(release("v0.1.4"))
        updater().check(now)
        val later = now + UPDATE_CHECK_MILLIS
        server.enqueue(MockResponse().setResponseCode(503))
        assertEquals("0.1.4", updater().check(later)?.version)
        reply(release("v0.1.5"))
        assertEquals("0.1.5", updater().check(later + 1)?.version)
    }

    @Test
    fun devBuildsNeverAsk() = runTest {
        assertNull(updater("dev").check(now))
        assertEquals(0, server.requestCount)
    }

    private fun apk(sha256: String?) = AppUpdate("0.1.4", server.url("/apk").toString(), 5, sha256)

    @Test
    fun downloadsTheApkAndReportsProgress() = runTest {
        reply("hello")
        val out = ByteArrayOutputStream()
        val progress = mutableListOf<Int>()
        val sha256 = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
        updater().download(apk(sha256), out) { progress += it }
        assertEquals("hello", out.toString())
        assertEquals(100, progress.last())
    }

    @Test
    fun refusesADamagedDownload() = runTest {
        reply("jello")
        try {
            updater().download(apk("2cf24dba"), ByteArrayOutputStream()) {}
        } catch (e: IOException) {
            return@runTest
        }
        fail("accepted a file with the wrong checksum")
    }
}
