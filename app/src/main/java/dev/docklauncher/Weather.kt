package dev.docklauncher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder
import kotlin.math.roundToInt

/** Current weather from Open-Meteo (no account needed). Only the city name and its coordinates are sent. */
object Weather {
    suspend fun fetch(prefs: Prefs): String? = withContext(Dispatchers.IO) {
        val city = prefs.city.trim()
        if (city.isEmpty()) return@withContext null
        try {
            if (prefs.geoKey != city || prefs.geoLat.isEmpty()) {
                val q = URLEncoder.encode(city, "UTF-8")
                val g = JSONObject(Net.get("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=1&language=en&format=json"))
                val r = g.optJSONArray("results")?.optJSONObject(0) ?: return@withContext "City not found"
                prefs.geoLat = r.getDouble("latitude").toString()
                prefs.geoLon = r.getDouble("longitude").toString()
                prefs.geoKey = city
            }
            val w = JSONObject(
                Net.get("https://api.open-meteo.com/v1/forecast?latitude=${prefs.geoLat}&longitude=${prefs.geoLon}&current=temperature_2m,weather_code&timezone=auto")
            ).getJSONObject("current")
            val t = w.getDouble("temperature_2m").roundToInt()
            val d = describe(w.getInt("weather_code"))
            val text = if (d.isEmpty()) "$t°" else "$t° · $d"
            prefs.weatherText = text
            prefs.weatherAt = System.currentTimeMillis()
            text
        } catch (e: Exception) {
            prefs.weatherText.ifEmpty { null }
        }
    }

    private fun describe(code: Int) = when (code) {
        0 -> "clear"
        1, 2 -> "partly cloudy"
        3 -> "cloudy"
        45, 48 -> "fog"
        in 51..57 -> "drizzle"
        in 61..67 -> "rain"
        in 71..77 -> "snow"
        in 80..82 -> "showers"
        85, 86 -> "snow showers"
        in 95..99 -> "thunderstorm"
        else -> ""
    }
}
