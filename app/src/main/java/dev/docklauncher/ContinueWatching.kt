package dev.docklauncher

import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

data class WnItem(
    val key: String,
    val title: String,
    val sub: String,
    val poster: String?,
    val progress: Float,
    val tall: Boolean,
    val intent: Intent?,
    val pkg: String?,
    /** Used when [poster] doesn't load. */
    val fallback: String? = null,
    /** Hiding the card stores this; a later episode of the same show gets a new key and shows up again. */
    val hideKey: String = key
)

/**
 * "Continue watching" from the Nuvio account, built with the same rules as Nuvio's home row:
 * an item counts as finished at 90 %; one card per show; when an episode was finished more recently
 * than the show's half-watched episode, the show's next episode ("next up") is shown instead.
 * Titles and pictures come from Stremio's public Cinemeta catalogue.
 */
object ContinueWatching {
    const val NUVIO_PKG = "com.nuvio.app"
    private const val TAG = "DockLauncher"
    private const val COMPLETED = 0.90
    private const val MAX_ITEMS = 20
    private const val MAX_NEXT_UP = 32
    private val metaCache = ConcurrentHashMap<String, JSONObject>()

    sealed class Result {
        object SignedOut : Result()
        data class Items(val items: List<WnItem>) : Result()
        data class Failed(val message: String) : Result()
    }

    private data class Seed(val contentId: String, val type: String, val season: Int, val episode: Int, val at: Long)

    /** A card before it gets its title and picture. */
    private sealed class Entry(val contentId: String, val type: String, val at: Long) {
        class Resume(val p: NuvioSync.Progress) : Entry(p.contentId, p.type, p.lastWatched)
        class NextUp(val seed: Seed) : Entry(seed.contentId, seed.type, seed.at)
    }

    private fun NuvioSync.Progress.ratio() = if (duration > 0) position.toDouble() / duration else 0.0
    private fun isSeries(type: String) = type != "movie"

    suspend fun load(ctx: Context, prefs: Prefs): Result = withContext(Dispatchers.IO) {
        if (!NuvioSync.configured || !NuvioSync.signedIn(prefs)) return@withContext Result.SignedOut
        try {
            val all = NuvioSync.pullProgress(prefs).sortedByDescending { it.lastWatched }.take(300)
            if (!NuvioSync.signedIn(prefs)) return@withContext Result.SignedOut
            val watched = NuvioSync.pullWatchedItems(prefs)

            // Half-watched: started and under 90 %, newest per show / movie.
            val inProgress = all
                .filter { (it.position > 0) && it.ratio() < COMPLETED }
                .groupBy { it.contentId }
                .map { (_, l) -> l.maxByOrNull { it.lastWatched }!! }

            // Finished episodes (from progress >= 90 % and from the watched list): newest per show.
            val seeds = (all
                .filter { isSeries(it.type) && it.season != null && it.episode != null && it.duration > 0 && it.ratio() >= COMPLETED }
                .map { Seed(it.contentId, it.type, it.season!!, it.episode!!, it.lastWatched) } +
                watched.filter { isSeries(it.type) }.map { Seed(it.contentId, it.type, it.season, it.episode, it.at) })
                .groupBy { it.contentId }
                .map { (_, l) -> l.maxWithOrNull(compareBy<Seed>({ it.at }, { it.season }, { it.episode }))!! }
                .sortedByDescending { it.at }
                .take(MAX_NEXT_UP)

            val entries = mutableListOf<Entry>()
            val seedById = seeds.associateBy { it.contentId }
            for (p in inProgress) {
                val seed = seedById[p.contentId]
                // A newer finished episode wins over an older half-watched one.
                if (seed != null && seed.at > p.lastWatched) continue
                entries += Entry.Resume(p)
            }
            val resumeIds = entries.map { it.contentId }.toSet()
            for (s in seeds) if (s.contentId !in resumeIds) entries += Entry.NextUp(s)

            // Fetch titles and pictures in parallel; drop next-up cards for finished shows.
            val items = coroutineScope {
                entries.sortedByDescending { it.at }.map { e -> async { try { toItem(ctx, e) } catch (_: Exception) { null } } }.awaitAll()
            }.filterNotNull()
                .filter { it.first.hideKey !in prefs.hiddenCards }
                .sortedByDescending { it.second }
                .take(MAX_ITEMS)
                .map { it.first }
            Result.Items(items)
        } catch (e: Exception) {
            Log.w(TAG, "Continue watching failed", e)
            Result.Failed(if (e is HttpException) "Nuvio answered ${e.code}" else "Couldn't reach Nuvio")
        }
    }

    private fun meta(type: String, contentId: String): JSONObject? {
        val t = if (type == "movie") "movie" else "series"
        val (host, id) = when {
            contentId.startsWith("tt") -> "https://v3-cinemeta.strem.io" to contentId.substringBefore(':')
            contentId.startsWith("kitsu:") -> "https://anime-kitsu.strem.fun" to "kitsu:" + contentId.removePrefix("kitsu:").substringBefore(':')
            else -> return null
        }
        metaCache["$t/$id"]?.let { return it }
        return try {
            JSONObject(Net.get("$host/meta/$t/$id.json")).optJSONObject("meta")
                ?.also { metaCache["$t/$id"] = it }
        } catch (_: Exception) { null }
    }

    private data class Ep(val season: Int, val episode: Int, val id: String?, val title: String?, val thumb: String?, val released: Long?)

    private fun episodes(m: JSONObject?): List<Ep> {
        val vids = m?.optJSONArray("videos") ?: return emptyList()
        val out = mutableListOf<Ep>()
        for (i in 0 until vids.length()) {
            val v = vids.optJSONObject(i) ?: continue
            val s = v.optInt("season", -1)
            val e = v.optInt("episode", v.optInt("number", -1))
            if (s < 0 || e < 0) continue
            val released = v.optString("released").takeIf { it.isNotBlank() }?.let {
                try { Instant.parse(it).toEpochMilli() } catch (_: Exception) { null }
            }
            out += Ep(s, e, v.optString("id").takeIf { it.isNotBlank() },
                (v.optString("name").ifBlank { v.optString("title") }).takeIf { it.isNotBlank() },
                v.optString("thumbnail").takeIf { it.isNotBlank() }, released)
        }
        return out.sortedWith(compareBy({ it.season }, { it.episode }))
    }

    /** The card and the time it sorts by. */
    private fun toItem(ctx: Context, e: Entry): Pair<WnItem, Long>? {
        val m = meta(e.type, e.contentId)
        val name = m?.optString("name")?.takeIf { it.isNotBlank() } ?: e.contentId
        val background = m?.optString("background")?.takeIf { it.isNotBlank() }
        val poster = m?.optString("poster")?.takeIf { it.isNotBlank() }
        val eps = episodes(m)

        return when (e) {
            is Entry.Resume -> {
                val p = e.p
                val ep = if (p.season != null && p.episode != null) eps.firstOrNull { it.season == p.season && it.episode == p.episode } else null
                val sub = buildString {
                    if (p.season != null && p.episode != null) append("S${p.season} E${p.episode}")
                    ep?.title?.let { if (isNotEmpty()) append(" · "); append(it) }
                    if (isEmpty()) append("${((p.duration - p.position) / 60_000).coerceAtLeast(1)} min left")
                }
                val image = ep?.thumb ?: background ?: poster
                WnItem(
                    key = "r|${p.contentId}|${p.season}|${p.episode}|${p.lastWatched}",
                    title = name, sub = sub, poster = image,
                    progress = p.ratio().toFloat().coerceIn(0f, 1f),
                    tall = image != null && image == poster,
                    intent = nuvioIntent(ctx, p.contentId, p.type, p.videoId, name, poster, background, p.season, p.episode, ep?.title),
                    pkg = NUVIO_PKG,
                    fallback = listOfNotNull(background, poster).firstOrNull { it != image },
                    hideKey = "${p.contentId}|${p.season}|${p.episode}"
                ) to p.lastWatched
            }
            is Entry.NextUp -> {
                val s = e.seed
                val now = System.currentTimeMillis()
                val next = eps.firstOrNull { it.season > 0 && (it.season > s.season || (it.season == s.season && it.episode > s.episode)) }
                    ?: return null // show finished
                val rel = next.released
                val upcoming = rel != null && rel > now
                // Like Nuvio: an episode that came out after you finished the previous one, within 60 days,
                // sorts by its release time ("new episode"); otherwise by when you last watched.
                val releaseAlert = rel != null && !upcoming && rel > s.at && now - rel < 60L * 24 * 3600_000
                val sortAt = if (releaseAlert) rel!! else s.at
                val sub = when {
                    upcoming -> "S${next.season} E${next.episode} · out " +
                        java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(java.util.Date(rel!!))
                    releaseAlert -> "New: S${next.season} E${next.episode}" + (next.title?.let { " · $it" } ?: "")
                    else -> "Next: S${next.season} E${next.episode}" + (next.title?.let { " · $it" } ?: "")
                }
                val image = next.thumb ?: background ?: poster
                WnItem(
                    key = "n|${s.contentId}|${next.season}|${next.episode}|${s.at}",
                    title = name, sub = sub,
                    poster = image, progress = 0f,
                    tall = image != null && image == poster,
                    intent = nuvioIntent(ctx, s.contentId, s.type, next.id, name, poster, background, next.season, next.episode, next.title),
                    pkg = NUVIO_PKG,
                    fallback = listOfNotNull(background, poster).firstOrNull { it != image },
                    hideKey = "${s.contentId}|${next.season}|${next.episode}"
                ) to sortAt
            }
        }
    }

    /** Opens Nuvio straight at this title (the same extras Nuvio's own Android TV rows use). */
    private fun nuvioIntent(
        ctx: Context, contentId: String, type: String, videoId: String?, name: String,
        poster: String?, backdrop: String?, season: Int?, episode: Int?, epTitle: String?
    ): Intent? {
        val pm = ctx.packageManager
        val base = pm.getLeanbackLaunchIntentForPackage(NUVIO_PKG) ?: pm.getLaunchIntentForPackage(NUVIO_PKG) ?: return null
        return base.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            putExtra("contentId", contentId)
            putExtra("contentType", type)
            videoId?.let { putExtra("videoId", it) }
            putExtra("name", name)
            poster?.let { putExtra("poster", it) }
            backdrop?.let { putExtra("backdrop", it) }
            season?.let { putExtra("season", it) }
            episode?.let { putExtra("episode", it) }
            epTitle?.let { putExtra("episodeTitle", it) }
        }
    }
}
