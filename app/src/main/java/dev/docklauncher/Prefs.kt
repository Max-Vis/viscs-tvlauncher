package dev.docklauncher

import android.content.Context
import android.graphics.Color

class Prefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("dock", Context.MODE_PRIVATE)

    var city: String
        get() = p.getString("city", "") ?: ""
        set(v) { p.edit().putString("city", v).apply() }

    /** Wallhaven search term. */
    var topic: String
        get() = p.getString("topic", TOPICS[0]) ?: TOPICS[0]
        set(v) { p.edit().putString("topic", v).apply() }

    /** 0 = never change automatically. */
    var rotateMinutes: Int
        get() = p.getInt("rotate", 10)
        set(v) { p.edit().putInt("rotate", v).apply() }

    /** Wallpapers brighter than this (average luminance, percent) are skipped. */
    var maxBrightness: Int
        get() = p.getInt("maxBrightness", 25)
        set(v) { p.edit().putInt("maxBrightness", v).apply() }

    var accent: Int
        get() = p.getInt("accent", ACCENTS[0])
        set(v) { p.edit().putInt("accent", v).apply() }

    var pinned: List<String>
        get() = p.getString("pinned", null)?.split(",")?.filter { it.isNotBlank() } ?: DEFAULT_PINNED
        set(v) { p.edit().putString("pinned", v.joinToString(",")).apply() }

    var lastInputId: String?
        get() = p.getString("lastInput", null)
        set(v) { p.edit().putString("lastInput", v).apply() }

    // Weather cache
    var geoKey: String
        get() = p.getString("geoKey", "") ?: ""
        set(v) { p.edit().putString("geoKey", v).apply() }
    var geoLat: String
        get() = p.getString("geoLat", "") ?: ""
        set(v) { p.edit().putString("geoLat", v).apply() }
    var geoLon: String
        get() = p.getString("geoLon", "") ?: ""
        set(v) { p.edit().putString("geoLon", v).apply() }
    var weatherText: String
        get() = p.getString("weatherText", "") ?: ""
        set(v) { p.edit().putString("weatherText", v).apply() }
    var weatherAt: Long
        get() = p.getLong("weatherAt", 0)
        set(v) { p.edit().putLong("weatherAt", v).apply() }

    // Nuvio account session (the user's own sign-in)
    var nuvioAccess: String
        get() = p.getString("nuvioAccess", "") ?: ""
        set(v) { p.edit().putString("nuvioAccess", v).apply() }
    var nuvioRefresh: String
        get() = p.getString("nuvioRefresh", "") ?: ""
        set(v) { p.edit().putString("nuvioRefresh", v).apply() }
    var nuvioExpires: Long
        get() = p.getLong("nuvioExpires", 0)
        set(v) { p.edit().putLong("nuvioExpires", v).apply() }
    var nuvioUser: String
        get() = p.getString("nuvioUser", "") ?: ""
        set(v) { p.edit().putString("nuvioUser", v).apply() }
    var nuvioProfile: Int
        get() = p.getInt("nuvioProfile", 1)
        set(v) { p.edit().putInt("nuvioProfile", v).apply() }
    /** "1:Name|2:Other" */
    var nuvioProfiles: String
        get() = p.getString("nuvioProfiles", "") ?: ""
        set(v) { p.edit().putString("nuvioProfiles", v).apply() }

    /** Continue-watching cards the user hid ("contentId|season|episode"). */
    var hiddenCards: Set<String>
        get() = p.getStringSet("hiddenCards", emptySet())?.toSet() ?: emptySet()
        set(v) { p.edit().putStringSet("hiddenCards", v).apply() }

    /** Changes whenever a wallpaper-relevant setting changes. */
    val wallpaperKey: String get() = "$topic|$maxBrightness"

    companion object {
        val TOPICS = listOf("dark", "space", "minimalism", "landscape", "night city", "abstract")
        val ROTATIONS = listOf(0, 1, 10, 30, 60)
        val BRIGHTNESS = listOf(10, 15, 20, 25, 30, 40, 50)
        val ACCENTS = listOf(
            Color.parseColor("#E5484D"), Color.parseColor("#3E8BFF"),
            Color.parseColor("#F5A524"), Color.parseColor("#30C48D")
        )
        val DEFAULT_PINNED = listOf(
            "com.nuvio.app", "org.smarttube.beta", "org.xbmc.kodi",
            "com.spotify.tv.android", "com.valvesoftware.steamlink"
        )
    }
}
