package dev.docklauncher

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder

data class Wall(val bitmap: Bitmap, val title: String, val source: String)

/**
 * Dark wallpapers from wallhaven.cc (public API, safe-for-work only, no account needed).
 * Candidates are pre-filtered by Wallhaven's dominant colour, then checked for real brightness.
 */
class Wallpapers(private val prefs: Prefs) {
    private val queue = ArrayDeque<Triple<String, String, String>>() // url, id, resolution
    private var loadedKey = ""
    private var page = 1
    var lastError: String? = null
        private set

    suspend fun next(): Wall? = withContext(Dispatchers.IO) {
        lastError = null
        try {
            val key = prefs.wallpaperKey
            if (key != loadedKey) { queue.clear(); page = 1; loadedKey = key }
            var tries = 0
            while (tries < 15) {
                if (queue.isEmpty()) {
                    if (!refill()) break
                }
                val (url, id, res) = queue.removeFirstOrNull() ?: break
                tries++
                val bmp = try { Images.decode(Net.bytes(url), 1920) } catch (_: Exception) { null } ?: continue
                if (Images.brightness(bmp) <= prefs.maxBrightness) {
                    return@withContext Wall(bmp, "Wallhaven · $res", "wallhaven: ${prefs.topic}")
                }
                bmp.recycle()
            }
            lastError = "no dark enough images found"
            null
        } catch (e: Exception) {
            Log.w("DockLauncher", "Wallpaper fetch failed", e)
            lastError = "couldn't reach Wallhaven"
            null
        }
    }

    /** Loads the next page of search results; false when there is nothing more. */
    private fun refill(): Boolean {
        if (page > 8) page = 1
        val q = URLEncoder.encode(prefs.topic, "UTF-8")
        val j = JSONObject(
            Net.get(
                "https://wallhaven.cc/api/v1/search?q=$q&categories=100&purity=100" +
                    "&atleast=1920x1080&ratios=16x9&sorting=toplist&topRange=1y&page=$page"
            )
        )
        page++
        val data = j.getJSONArray("data")
        val list = mutableListOf<Triple<String, String, String>>()
        for (i in 0 until data.length()) {
            val d = data.getJSONObject(i)
            if (d.optString("purity") != "sfw") continue
            if (d.optLong("file_size") > 8_000_000) continue
            val main = d.optJSONArray("colors")?.optString(0) ?: continue
            if (luminance(main) > 0.35) continue // dominant colour already too bright
            list += Triple(d.getString("path"), d.getString("id"), d.optString("resolution"))
        }
        list.shuffle()
        queue.addAll(list)
        return data.length() > 0
    }

    private fun luminance(hex: String): Double = try {
        val c = Color.parseColor(hex)
        (0.2126 * Color.red(c) + 0.7152 * Color.green(c) + 0.0722 * Color.blue(c)) / 255.0
    } catch (_: Exception) { 1.0 }

    companion object {
        /** Built-in dark backgrounds, used when Wallhaven can't be reached. */
        fun fallback(index: Int, width: Int): GradientDrawable {
            val sets = listOf(
                Triple(floatArrayOf(0.7f, 0.2f), "#1C2433", "#0B0E15"),
                Triple(floatArrayOf(0.25f, 0.7f), "#12241D", "#08110D"),
                Triple(floatArrayOf(0.5f, 1.0f), "#2A1C30", "#100B14"),
                Triple(floatArrayOf(0.8f, 0.8f), "#0F2230", "#081219")
            )
            val (c, a, b) = sets[Math.floorMod(index, sets.size)]
            return GradientDrawable().apply {
                gradientType = GradientDrawable.RADIAL_GRADIENT
                setGradientCenter(c[0], c[1])
                gradientRadius = width * 0.9f
                colors = intArrayOf(Color.parseColor(a), Color.parseColor(b), Color.parseColor("#050608"))
            }
        }

        val FALLBACK_NAMES = listOf("Night blue", "Deep forest", "Dusk violet", "Dark ocean")
    }
}
