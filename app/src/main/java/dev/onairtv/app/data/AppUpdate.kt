package dev.onairtv.app.data

import org.json.JSONException
import org.json.JSONObject

/** How long a release check is trusted before GitHub is asked again. */
internal const val UPDATE_CHECK_MILLIS = 24L * 60 * 60 * 1000

/** A published release of this app, and where its APK is. */
data class AppUpdate(
    /** `X.Y.Z`, without the tag's `v`. */
    val version: String,
    val apkUrl: String,
    /** Size of the APK in bytes, or null if GitHub didn't say. */
    val size: Long?,
    /** SHA-256 of the APK in lowercase hex, or null if GitHub didn't say. */
    val sha256: String?,
)

/** Reads GitHub's "latest release" reply. Null if it has no `vX.Y.Z` tag or no APK. */
internal fun parseRelease(json: String): AppUpdate? {
    try {
        val release = JSONObject(json)
        val version = release.getString("tag_name").removePrefix("v")
        if (versionParts(version) == null) return null
        val assets = release.getJSONArray("assets")
        val apk = (0 until assets.length()).map(assets::getJSONObject)
            .firstOrNull { it.getString("name").endsWith(".apk") } ?: return null
        return AppUpdate(
            version = version,
            apkUrl = apk.getString("browser_download_url"),
            size = apk.optLong("size").takeIf { it > 0 },
            sha256 = apk.optString("digest").takeIf { it.startsWith("sha256:") }
                ?.removePrefix("sha256:")?.lowercase(),
        )
    } catch (e: JSONException) {
        return null
    }
}

/**
 * Whether [candidate] is a later version than [current]. Never for a build without a real version
 * (`dev`): it's signed with another key, so Android would refuse the release anyway.
 */
internal fun isNewerVersion(candidate: String, current: String): Boolean {
    val new = versionParts(candidate) ?: return false
    val old = versionParts(current) ?: return false
    val difference = new.zip(old) { a, b -> a.compareTo(b) }.firstOrNull { it != 0 }
    return difference != null && difference > 0
}

/** Whether the last check is too old, or in the future because the TV's clock was wrong. */
internal fun isUpdateCheckDue(lastCheck: Long, now: Long): Boolean =
    now - lastCheck !in 0 until UPDATE_CHECK_MILLIS

private fun versionParts(version: String): List<Int>? =
    version.split(".").map { it.toIntOrNull() ?: return null }.takeIf { it.size == 3 }
