package dev.docklauncher

import android.os.Build
import android.util.Base64
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.SecureRandom

/**
 * Reads the user's own watch progress from their Nuvio account (Nuvio Sync, a Supabase backend),
 * using the same QR sign-in and sync calls as the Nuvio TV app. All calls are blocking: run them off the main thread.
 */
object NuvioSync {
    private const val TAG = "DockLauncher"
    private val base get() = BuildConfig.NUVIO_URL.trimEnd('/')
    private val key get() = BuildConfig.NUVIO_ANON_KEY
    val configured get() = base.isNotEmpty() && key.isNotEmpty()

    data class LoginStart(
        val deviceCode: String,
        val userCode: String,
        val verifyUri: String,
        val verifyUriComplete: String,
        val pollSeconds: Int,
        val nonce: String
    )

    data class Progress(
        val contentId: String,
        val type: String,
        val videoId: String?,
        val season: Int?,
        val episode: Int?,
        val position: Long,
        val duration: Long,
        val lastWatched: Long
    )

    private fun headers(token: String?) = mapOf(
        "apikey" to key,
        "Authorization" to "Bearer ${token ?: key}",
        "Content-Type" to "application/json",
        "Accept" to "application/json"
    )

    private fun rpc(name: String, body: JSONObject, token: String?): String =
        Net.post("$base/rest/v1/rpc/$name", body.toString(), headers(token))

    private fun firstRow(s: String): JSONObject? {
        val t = s.trim()
        return when {
            t.startsWith("[") -> JSONArray(t).optJSONObject(0)
            t.startsWith("{") -> JSONObject(t)
            else -> null
        }
    }

    // ------------------------------------------------------------ sign-in

    fun startLogin(): LoginStart {
        val bytes = ByteArray(24).also { SecureRandom().nextBytes(it) }
        val nonce = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        val body = JSONObject()
            .put("p_device_nonce", nonce)
            .put("p_redirect_base_url", "https://nuvio.tv/link")
            .put("p_device_type", "tv")
            .put("p_device_name", "Dock launcher (${Build.MODEL})")
        val r = firstRow(rpc("start_device_login_session", body, null)) ?: throw IOException("Nuvio returned no login session")
        return LoginStart(
            deviceCode = r.optString("device_code"),
            userCode = r.optString("user_code"),
            verifyUri = r.optString("verification_uri"),
            verifyUriComplete = r.optString("verification_uri_complete").ifEmpty { r.optString("verification_uri") },
            pollSeconds = r.optInt("poll_interval_seconds", 3).coerceAtLeast(2),
            nonce = nonce
        )
    }

    /** "pending", "approved", "expired", "used" or "cancelled". */
    fun poll(ls: LoginStart): String {
        val body = JSONObject().put("p_code", ls.deviceCode).put("p_device_nonce", ls.nonce)
        return firstRow(rpc("poll_tv_login_session", body, null))?.optString("status")?.lowercase() ?: "pending"
    }

    fun exchange(ls: LoginStart, prefs: Prefs) {
        val body = JSONObject().put("code", ls.deviceCode).put("device_nonce", ls.nonce)
        val j = JSONObject(Net.post("$base/functions/v1/tv-logins-exchange", body.toString(), headers(null)))
        saveTokens(j, prefs)
        prefs.nuvioUser = j.optJSONObject("user")?.optString("email").orEmpty()
        try { loadProfiles(prefs) } catch (e: Exception) { Log.w(TAG, "Profiles not loaded", e) }
    }

    private fun saveTokens(j: JSONObject, prefs: Prefs) {
        prefs.nuvioAccess = j.getString("access_token")
        j.optString("refresh_token").takeIf { it.isNotEmpty() }?.let { prefs.nuvioRefresh = it }
        prefs.nuvioExpires = System.currentTimeMillis() + j.optLong("expires_in", 3600) * 1000
    }

    fun signOut(prefs: Prefs) {
        prefs.nuvioAccess = ""
        prefs.nuvioRefresh = ""
        prefs.nuvioExpires = 0
        prefs.nuvioUser = ""
        prefs.nuvioProfiles = ""
    }

    fun signedIn(prefs: Prefs) = prefs.nuvioRefresh.isNotEmpty() || prefs.nuvioAccess.isNotEmpty()

    /** A valid access token, refreshed when needed; null when signed out or the session ended. */
    private fun token(prefs: Prefs): String? {
        if (!signedIn(prefs)) return null
        if (prefs.nuvioAccess.isNotEmpty() && System.currentTimeMillis() < prefs.nuvioExpires - 60_000) return prefs.nuvioAccess
        if (prefs.nuvioRefresh.isEmpty()) return null
        return try {
            val j = JSONObject(
                Net.post(
                    "$base/auth/v1/token?grant_type=refresh_token",
                    JSONObject().put("refresh_token", prefs.nuvioRefresh).toString(),
                    mapOf("apikey" to key, "Content-Type" to "application/json")
                )
            )
            saveTokens(j, prefs)
            prefs.nuvioAccess
        } catch (e: HttpException) {
            Log.w(TAG, "Nuvio session refresh refused (${e.code}); signing out")
            if (e.code in 400..401) signOut(prefs)
            null
        }
    }

    // ------------------------------------------------------------ data

    /** Profile index -> name, stored as "1:Name|2:Other". */
    fun loadProfiles(prefs: Prefs) {
        val t = token(prefs) ?: return
        val s = rpc("sync_pull_profiles", JSONObject(), t).trim()
        if (!s.startsWith("[")) return
        val arr = JSONArray(s)
        val parts = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val idx = o.optInt("profile_index", o.optInt("id", i + 1))
            val name = o.optString("name").replace("|", " ").replace(":", " ").ifBlank { "Profile $idx" }
            parts += "$idx:$name"
        }
        prefs.nuvioProfiles = parts.joinToString("|")
    }

    data class Watched(val contentId: String, val type: String, val season: Int, val episode: Int, val at: Long)

    /** Episodes marked as watched (Nuvio uses them as "next up" seeds). Empty if the call isn't available. */
    fun pullWatchedItems(prefs: Prefs): List<Watched> {
        val t = token(prefs) ?: return emptyList()
        val s = try {
            rpc("sync_pull_watched_items", JSONObject().put("p_profile_id", prefs.nuvioProfile), t)
        } catch (e: HttpException) {
            Log.w(TAG, "watched items unavailable: ${e.code} ${e.body.take(200)}")
            return emptyList()
        }
        val arr = try { JSONArray(s.trim()) } catch (_: Exception) { return emptyList() }
        val out = mutableListOf<Watched>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.isNull("season") || o.isNull("episode")) continue
            val at = listOf("watched_at", "last_watched", "updated_at", "created_at")
                .firstNotNullOfOrNull { k -> if (o.has(k) && !o.isNull(k)) parseTime(o.get(k)) else null } ?: 0L
            out += Watched(o.optString("content_id"), o.optString("content_type"), o.optInt("season"), o.optInt("episode"), at)
        }
        return out
    }

    private fun parseTime(v: Any): Long? = when (v) {
        is Number -> v.toLong().let { if (it < 100_000_000_000L) it * 1000 else it }
        is String -> v.toLongOrNull()?.let { if (it < 100_000_000_000L) it * 1000 else it } ?: try {
            java.time.OffsetDateTime.parse(v).toInstant().toEpochMilli()
        } catch (_: Exception) { null }
        else -> null
    }

    fun pullProgress(prefs: Prefs): List<Progress> {
        val t = token(prefs) ?: return emptyList()
        val s = try {
            rpc("sync_pull_watch_progress", JSONObject().put("p_profile_id", prefs.nuvioProfile), t)
        } catch (e: HttpException) {
            if (e.code != 404 && e.code != 400) throw e
            // Older/newer server signature: include the optional limit.
            rpc("sync_pull_watch_progress", JSONObject().put("p_profile_id", prefs.nuvioProfile).put("p_limit", 500), t)
        }
        val arr = JSONArray(s.trim().ifEmpty { "[]" })
        val out = mutableListOf<Progress>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out += Progress(
                contentId = o.optString("content_id"),
                type = o.optString("content_type"),
                videoId = o.optString("video_id").takeIf { it.isNotEmpty() && it != "null" },
                season = if (o.isNull("season")) null else o.optInt("season"),
                episode = if (o.isNull("episode")) null else o.optInt("episode"),
                position = o.optLong("position"),
                duration = o.optLong("duration"),
                lastWatched = o.optLong("last_watched")
            )
        }
        return out
    }
}
