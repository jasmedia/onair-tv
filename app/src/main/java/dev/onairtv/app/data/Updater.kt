package dev.onairtv.app.data

import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.IntentCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

private const val LATEST_RELEASE = "https://api.github.com/repos/jasmedia/onair-tv/releases/latest"

/** Finds newer releases of this app on GitHub and installs them. */
class Updater(
    private val context: Context,
    private val releaseUrl: String = LATEST_RELEASE,
    private val currentVersion: String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty(),
) {
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    /**
     * The latest release if it's newer than this app. GitHub is asked at most once a day; in between
     * its last reply is used, so an update stays on offer. Null instead of an error: no one asked for
     * this check, and the next launch tries again.
     */
    suspend fun check(now: Long = System.currentTimeMillis()): AppUpdate? = withContext(Dispatchers.IO) {
        if (!isNewerVersion("${Int.MAX_VALUE}.0.0", currentVersion)) return@withContext null // a dev build
        if (isUpdateCheckDue(prefs.getLong(KEY_CHECKED, 0), now)) {
            try {
                val reply = get(releaseUrl) { it.string() }
                prefs.edit().putString(KEY_RELEASE, reply).putLong(KEY_CHECKED, now).apply()
            } catch (e: IOException) {
                // Offline, or GitHub is: go by the last reply.
            }
        }
        prefs.getString(KEY_RELEASE, null)?.let(::parseRelease)
            ?.takeIf { isNewerVersion(it.version, currentVersion) }
    }

    /** Whether the user has let this app install apps. Before Android 8 the installer asks by itself. */
    fun canInstall(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    /** Opens the setting behind [canInstall]. False if this TV has no such screen. */
    fun openInstallSetting(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            false
        }
    }

    /**
     * Downloads [update] into Android's installer and installs it. If that works without asking the
     * user, Android ends this process, so this never returns. It returns once Android has been left to
     * ask the user, and throws if the update can't be downloaded or installed.
     */
    suspend fun install(update: AppUpdate, onProgress: (percent: Int) -> Unit, onDownloaded: () -> Unit) {
        val installer = context.packageManager.packageInstaller
        val id = withContext(Dispatchers.IO) {
            // Left over from an update that was never confirmed; each holds a whole APK.
            installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
            val id = installer.createSession(sessionParams(update))
            try {
                installer.openSession(id).use { session ->
                    session.openWrite("onair-tv.apk", 0, update.size ?: -1).use { out ->
                        download(update, out, onProgress)
                        session.fsync(out)
                    }
                    withContext(Dispatchers.Main) { onDownloaded() }
                    session.commit(resultSender(id))
                }
            } catch (e: Throwable) {
                runCatching { installer.abandonSession(id) }
                throw e
            }
            id
        }
        val result = InstallResultReceiver.results.first { it.sessionId == id }
        when (result.status) {
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                context.startActivity(
                    (result.confirm ?: throw IOException("Android didn't show the installer"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            else -> throw IOException(result.message ?: "Android refused the update")
        }
    }

    /** Streams the APK to [out], and throws if it isn't the file GitHub described. */
    internal suspend fun download(update: AppUpdate, out: OutputStream, onProgress: (percent: Int) -> Unit) {
        val digest = MessageDigest.getInstance("SHA-256")
        get(update.apkUrl) { body ->
            val total = update.size ?: body.contentLength()
            val input = body.byteStream()
            val buffer = ByteArray(64 * 1024)
            var done = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                digest.update(buffer, 0, read)
                done += read
                if (total > 0) onProgress((done * 100 / total).toInt().coerceAtMost(100))
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (update.sha256 != null && actual != update.sha256) throw IOException("The download was damaged")
    }

    private inline fun <T> get(url: String, read: (okhttp3.ResponseBody) -> T): T {
        val request = Request.Builder().url(url).header("User-Agent", DEFAULT_USER_AGENT).build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Server returned HTTP ${response.code}")
            read(response.body)
        }
    }

    private fun sessionParams(update: AppUpdate) =
        PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            update.size?.let(::setSize)
            // An app may update itself without a prompt from Android 12. It's only a request: Android
            // still asks when it wants to.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }

    private fun resultSender(sessionId: Int) = PendingIntent.getBroadcast(
        context,
        sessionId,
        Intent(context, InstallResultReceiver::class.java),
        // Mutable, as the installer adds the result to it.
        PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0,
    ).intentSender

    private companion object {
        const val KEY_CHECKED = "checked_at"
        const val KEY_RELEASE = "latest_release"
    }
}

/** What Android's installer said about a session. */
internal class InstallResult(
    val sessionId: Int,
    val status: Int,
    val message: String?,
    /** The screen that asks the user, for [PackageInstaller.STATUS_PENDING_USER_ACTION]. */
    val confirm: Intent?,
)

/** Hands the installer's answers to [Updater.install]. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        results.tryEmit(
            InstallResult(
                sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1),
                status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE),
                message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE),
                confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java),
            ),
        )
    }

    internal companion object {
        /** Replays, as an answer can come before [Updater.install] starts waiting for it. */
        val results = MutableSharedFlow<InstallResult>(replay = 8)
    }
}
