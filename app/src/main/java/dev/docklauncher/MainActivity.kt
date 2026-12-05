package dev.docklauncher

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MainActivity : Activity() {
    private val scope = MainScope()
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: Prefs
    private lateinit var wallpapers: Wallpapers

    private lateinit var wallA: ImageView
    private lateinit var wallB: ImageView
    private var showingA = true
    private lateinit var scrim: View
    private lateinit var weatherText: TextView
    private lateinit var inputLabel: TextView
    private lateinit var inputButton: View
    private lateinit var rowTitle: TextView
    private lateinit var row: LinearLayout
    private lateinit var rowEmpty: TextView
    private lateinit var creditTitle: TextView
    private lateinit var creditSub: TextView
    private lateinit var dock: LinearLayout

    private var fallbackIndex = 0
    private var shownWallKey: String? = null
    private var wallLoading = false
    private var inputPopup: PopupWindow? = null

    private var wallFailed = false
    private var networkCallback: android.net.ConnectivityManager.NetworkCallback? = null

    /** Keeps "Continue watching" current while the home screen is visible. */
    private val rowRefresh = object : Runnable {
        override fun run() {
            refreshWatchNext()
            handler.postDelayed(this, 5 * 60_000L)
        }
    }

    /** After boot the launcher starts before Wi-Fi: reload what failed once the network is up. */
    private fun watchNetwork() {
        val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return
        val cb = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) {
                handler.postDelayed({
                    refreshWatchNext()
                    refreshWeather()
                    if (wallFailed) nextWallpaper()
                }, 2_000)
            }
        }
        try { cm.registerDefaultNetworkCallback(cb); networkCallback = cb } catch (_: Exception) { }
    }

    private val rotate = object : Runnable {
        override fun run() {
            nextWallpaper()
            scheduleRotation()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        U.init(this)
        prefs = Prefs(this)
        wallpapers = Wallpapers(prefs)
        setContentView(buildUi())
        watchNetwork()
    }

    override fun onResume() {
        super.onResume()
        applyScrim()
        buildDock()
        handler.removeCallbacks(rowRefresh)
        rowRefresh.run()
        refreshWeather()
        if (shownWallKey != prefs.wallpaperKey) nextWallpaper()
        scheduleRotation()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(rotate)
        handler.removeCallbacks(rowRefresh)
        inputPopup?.dismiss()
    }

    override fun onDestroy() {
        networkCallback?.let { cb ->
            try { getSystemService(android.net.ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) } catch (_: Exception) { }
        }
        scope.cancel()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        // Home pressed while already home: jump back to the first tile.
        inputPopup?.dismiss()
        (row.getChildAt(0) ?: dock.getChildAt(0))?.requestFocus()
    }

    @Deprecated("Home screen ignores Back")
    override fun onBackPressed() { /* stay on the home screen */ }

    // ---------------------------------------------------------------- layout

    private fun buildUi(): View {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#07080B")) }

        wallA = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        wallB = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }
        scrim = View(this)
        root.addView(wallA, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addView(wallB, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addView(scrim, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(u(64), u(40), u(64), u(36))
            clipChildren = false
            clipToPadding = false
        }
        root.addView(content, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        content.addView(buildTopBar(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        rowTitle = TextView(this).apply {
            text = "CONTINUE WATCHING"
            style(15, C.muted, bold = true)
            letterSpacing = 0.14f
        }
        content.addView(rowTitle, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = u(28) })

        row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(u(10), u(14), u(10), u(10))
        }
        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            isFocusable = false
            addView(row)
        }
        content.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            leftMargin = -u(10); rightMargin = -u(10)
        })
        rowEmpty = TextView(this).apply {
            style(15, C.dim)
            visibility = View.GONE
        }
        content.addView(rowEmpty, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = u(12) })

        content.addView(View(this), LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        content.addView(buildBottom(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        return root
    }

    private fun buildTopBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
        }
        val clock = TextClock(this).apply {
            format24Hour = "HH:mm"
            format12Hour = "HH:mm"
            style(40, C.text, bold = true)
        }
        bar.addView(clock)
        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        weatherText = TextView(this).apply { style(17, C.muted) }
        bar.addView(weatherText, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { rightMargin = u(20) })

        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(C.glass, uf(22), C.stroke, u(1))
            setPadding(u(14), 0, u(16), 0)
            contentDescription = "Switch input"
            focusFx(uf(22), grow = 1.04f)
            setOnClickListener { showInputs(this) }
        }
        pill.addView(icon(R.drawable.ic_tv, 20))
        inputLabel = TextView(this).apply { style(15, C.text, bold = true); text = "Inputs" }
        pill.addView(inputLabel, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = u(10); rightMargin = u(10) })
        pill.addView(icon(R.drawable.ic_chevron, 14))
        inputButton = pill
        bar.addView(pill, LinearLayout.LayoutParams(WRAP_CONTENT, u(44)).apply { rightMargin = u(14) })

        val gear = FrameLayout(this).apply {
            background = rounded(C.glass, uf(22), C.stroke, u(1))
            contentDescription = "Settings (hold for Android settings)"
            focusFx(uf(22))
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
            setOnLongClickListener { launch(Intent(Settings.ACTION_SETTINGS)); true }
        }
        gear.addView(icon(R.drawable.ic_gear, 20), FrameLayout.LayoutParams(u(20), u(20), Gravity.CENTER))
        bar.addView(gear, LinearLayout.LayoutParams(u(44), u(44)))
        return bar
    }

    private fun buildBottom(): View {
        val frame = FrameLayout(this).apply { clipChildren = false }

        val chip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(C.glass, uf(22), C.strokeSoft, u(1))
            setPadding(u(14), u(6), u(6), u(6))
        }
        chip.addView(icon(R.drawable.ic_image, 16))
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        creditTitle = TextView(this).apply { style(12, C.text, bold = true).oneLine(); maxWidth = u(170) }
        creditSub = TextView(this).apply { style(12, C.muted).oneLine(); maxWidth = u(170) }
        texts.addView(creditTitle)
        texts.addView(creditSub, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = u(3) })
        chip.addView(texts, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = u(10); rightMargin = u(10) })
        val next = FrameLayout(this).apply {
            background = rounded(Color.parseColor("#1AFFFFFF"), uf(16))
            contentDescription = "Next wallpaper"
            focusFx(uf(16), grow = 1.1f)
            setOnClickListener { nextWallpaper(); scheduleRotation() }
        }
        next.addView(icon(R.drawable.ic_next, 16), FrameLayout.LayoutParams(u(16), u(16), Gravity.CENTER))
        chip.addView(next, LinearLayout.LayoutParams(u(32), u(32)))
        frame.addView(chip, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.START or Gravity.BOTTOM).apply { bottomMargin = u(6) })

        dock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(C.glassStrong, uf(28), C.stroke, u(1))
            setPadding(u(18), u(14), u(18), u(14))
            clipChildren = false
            clipToPadding = false
        }
        frame.addView(dock, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM))
        return frame
    }

    private fun icon(res: Int, sizeU: Int) = ImageView(this).apply {
        setImageResource(res)
        layoutParams = LinearLayout.LayoutParams(u(sizeU), u(sizeU))
    }

    // ---------------------------------------------------------------- dock

    private fun buildDock() {
        dock.removeAllViews()
        val pm = packageManager
        for (pkg in prefs.pinned) {
            val intent = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg) ?: continue
            val label = try { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() } catch (_: Exception) { pkg }
            val drawable = try { pm.getApplicationIcon(pkg) } catch (_: Exception) { null }
            dock.addView(dockItem(label, { iv -> iv.setImageDrawable(drawable) }) { launch(intent) })
        }
        dock.addView(View(this).apply { setBackgroundColor(Color.parseColor("#26FFFFFF")) },
            LinearLayout.LayoutParams(u(1), u(48)).apply { leftMargin = u(4); rightMargin = u(4) })
        dock.addView(dockItem("All apps", { iv ->
            iv.setImageResource(R.drawable.ic_more)
            iv.scaleType = ImageView.ScaleType.CENTER_INSIDE
            iv.setPadding(u(19), u(19), u(19), u(19))
            iv.background = rounded(Color.parseColor("#1AFFFFFF"), uf(18))
        }) { startActivity(Intent(this, AllAppsActivity::class.java)) })
    }

    private fun dockItem(label: String, setIcon: (ImageView) -> Unit, onClick: () -> Unit): View {
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            contentDescription = label
        }
        val box = FrameLayout(this)
        val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        setIcon(iv)
        box.addView(iv, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        box.clipRounded(uf(18))
        item.addView(box, LinearLayout.LayoutParams(u(64), u(64)))
        item.addView(TextView(this).apply { text = label; style(12, C.label).oneLine(); gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(u(84), WRAP_CONTENT).apply { topMargin = u(6) })
        item.focusFx(uf(18), grow = 1.1f, ringTarget = box)
        item.setOnClickListener { onClick() }
        item.layoutParams = LinearLayout.LayoutParams(u(84), WRAP_CONTENT).apply { leftMargin = u(7); rightMargin = u(7) }
        return item
    }

    // ---------------------------------------------------------------- continue watching

    private var shownRowKey: String? = null

    /** Set after a long press hid a card: OK is ignored until it is released, so one hold hides one card. */
    private var swallowOk = false

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (swallowOk) {
            val ok = event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER || event.keyCode == android.view.KeyEvent.KEYCODE_ENTER
            if (ok) {
                if (event.action == android.view.KeyEvent.ACTION_UP) swallowOk = false
                return true
            }
            swallowOk = false
        }
        return super.dispatchKeyEvent(event)
    }

    private fun refreshWatchNext() {
        scope.launch {
            when (val r = ContinueWatching.load(this@MainActivity, prefs)) {
                is ContinueWatching.Result.SignedOut -> showRowMessage("Sign in to your Nuvio account (gear icon, top right) to see what you're watching.")
                is ContinueWatching.Result.Failed -> if (row.childCount == 0) showRowMessage("Continue watching unavailable: ${r.message}")
                is ContinueWatching.Result.Items -> {
                    if (r.items.isEmpty()) { showRowMessage("Nothing to continue yet. Start something in Nuvio."); return@launch }
                    val key = r.items.joinToString(",") { it.key } + prefs.accent
                    if (key == shownRowKey) return@launch
                    val hadFocus = row.hasFocus()
                    row.removeAllViews()
                    rowEmpty.visibility = View.GONE
                    for (it in r.items) row.addView(posterTile(it, prefs.accent))
                    shownRowKey = key
                    if (hadFocus) row.getChildAt(0)?.requestFocus()
                }
            }
        }
    }

    private fun showRowMessage(text: String) {
        row.removeAllViews()
        shownRowKey = null
        rowEmpty.text = text
        rowEmpty.visibility = View.VISIBLE
    }

    private fun posterTile(item: WnItem, accent: Int): View {
        val w = if (item.tall) u(160) else u(320)
        val h = if (item.tall) u(240) else u(180)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            contentDescription = item.title
        }
        val tile = FrameLayout(this).apply { background = rounded(C.tile, uf(12)) }
        val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        tile.addView(iv, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        if (item.progress > 0f) {
            val track = FrameLayout(this).apply { background = rounded(Color.parseColor("#40FFFFFF"), uf(2)) }
            val fill = View(this).apply { background = rounded(accent, uf(2)) }
            track.addView(fill, FrameLayout.LayoutParams(((w - u(20)) * item.progress).toInt().coerceAtLeast(u(4)), u(4)))
            tile.addView(track, FrameLayout.LayoutParams(MATCH_PARENT, u(4), Gravity.BOTTOM).apply {
                leftMargin = u(10); rightMargin = u(10); bottomMargin = u(10)
            })
        }
        tile.clipRounded(uf(12))
        col.addView(tile, LinearLayout.LayoutParams(w, h))
        col.addView(TextView(this).apply { text = item.title; style(13, C.text, bold = true).oneLine() },
            LinearLayout.LayoutParams(w, WRAP_CONTENT).apply { topMargin = u(8) })
        if (item.sub.isNotEmpty()) {
            col.addView(TextView(this).apply { text = item.sub; style(12, C.label).oneLine() },
                LinearLayout.LayoutParams(w, WRAP_CONTENT).apply { topMargin = u(3) })
        }
        col.focusFx(uf(12), ringColor = accent, grow = 1.05f, ringTarget = tile)
        col.setOnClickListener {
            val fallback = item.pkg?.let { p -> packageManager.getLeanbackLaunchIntentForPackage(p) ?: packageManager.getLaunchIntentForPackage(p) }
            val i = item.intent ?: fallback
            if (i != null) {
                try { startActivity(i) } catch (_: Exception) { fallback?.let { launch(it) } }
            }
        }
        col.setOnLongClickListener {
            if (swallowOk) return@setOnLongClickListener true
            swallowOk = true // the OK button is still held: ignore it until released
            prefs.hiddenCards = prefs.hiddenCards + item.hideKey
            val idx = row.indexOfChild(col)
            row.removeView(col)
            shownRowKey = null
            Toast.makeText(this, "${item.title} hidden. Settings can show it again.", Toast.LENGTH_SHORT).show()
            (row.getChildAt(idx) ?: row.getChildAt(idx - 1))?.requestFocus() ?: dock.getChildAt(0)?.requestFocus()
            if (row.childCount == 0) showRowMessage("Nothing to continue right now.")
            true
        }
        // Some remotes signal "held" only with key repeats; treat that as a long press too.
        col.setOnKeyListener { _, keyCode, event ->
            val ok = keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER || keyCode == android.view.KeyEvent.KEYCODE_ENTER
            if (ok && event.action == android.view.KeyEvent.ACTION_DOWN && (event.repeatCount > 0 || event.isLongPress)) {
                col.performLongClick(); true
            } else false
        }
        col.layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { rightMargin = u(22) }
        scope.launch {
            val bmp = item.poster?.let { Images.load(this@MainActivity, it, w) }
                ?: item.fallback?.let { Images.load(this@MainActivity, it, w) }
            bmp?.let { iv.setImageBitmap(it) }
        }
        return col
    }

    // ---------------------------------------------------------------- inputs

    private fun showInputs(anchor: View) {
        val inputs = Inputs.list(this)
        if (inputs.isEmpty()) { Toast.makeText(this, "No inputs found", Toast.LENGTH_SHORT).show(); return }
        val accent = prefs.accent
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(C.menu, uf(18), Color.parseColor("#1FFFFFFF"), u(1))
            setPadding(u(8), u(8), u(8), u(8))
            elevation = uf(16)
        }
        box.addView(TextView(this).apply {
            text = "INPUTS"; style(12, C.dim, bold = true); letterSpacing = 0.12f
            setPadding(u(12), u(8), u(12), u(8))
        })
        val popup = PopupWindow(box, u(240), WRAP_CONTENT, true)
        var focusMe: View? = null
        for (inp in inputs) {
            val active = inp.id == prefs.lastInputId
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(u(12), 0, u(12), 0)
                background = rounded(if (active) Color.parseColor("#1AFFFFFF") else Color.TRANSPARENT, uf(12))
                focusFx(uf(12), grow = 1.02f)
                setOnClickListener {
                    prefs.lastInputId = inp.id
                    popup.dismiss()
                    launch(inp.intent)
                }
            }
            r.addView(View(this).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (active) accent else Color.parseColor("#33FFFFFF")) } },
                LinearLayout.LayoutParams(u(8), u(8)))
            r.addView(TextView(this).apply { text = inp.label; style(15, C.text, bold = active) },
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { leftMargin = u(12) })
            if (inp.hint.isNotEmpty()) r.addView(TextView(this).apply { text = inp.hint; style(12, C.dim) })
            box.addView(r, LinearLayout.LayoutParams(MATCH_PARENT, u(48)))
            if (active || focusMe == null) focusMe = r
        }
        popup.setBackgroundDrawable(null)
        popup.isOutsideTouchable = true
        popup.setOnDismissListener { inputPopup = null; inputButton.requestFocus() }
        inputPopup = popup
        box.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        popup.showAsDropDown(anchor, anchor.width - u(240), u(10))
        focusMe?.post { focusMe?.requestFocus() }
        updateInputLabel(inputs)
    }

    private fun updateInputLabel(inputs: List<TvIn> = Inputs.list(this)) {
        inputLabel.text = inputs.firstOrNull { it.id == prefs.lastInputId }?.label ?: "Inputs"
    }

    // ---------------------------------------------------------------- weather

    private fun refreshWeather() {
        if (prefs.city.isBlank()) { weatherText.visibility = View.GONE; return }
        weatherText.visibility = View.VISIBLE
        if (prefs.weatherText.isNotEmpty()) weatherText.text = prefs.weatherText
        val stale = System.currentTimeMillis() - prefs.weatherAt > 30 * 60_000 || prefs.geoKey != prefs.city.trim()
        if (!stale) return
        scope.launch { Weather.fetch(prefs)?.let { weatherText.text = it } }
    }

    // ---------------------------------------------------------------- wallpaper

    private fun applyScrim() {
        val lift = (1f - prefs.maxBrightness / 100f).coerceIn(0.3f, 0.95f)
        fun a(f: Float) = Color.argb((f * 255).toInt().coerceIn(0, 255), 5, 6, 9)
        scrim.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(a(lift * 0.6f), a(0.12f), a(0.2f), a(lift * 0.9f))
        )
    }

    private fun scheduleRotation() {
        handler.removeCallbacks(rotate)
        val m = prefs.rotateMinutes
        if (m > 0) handler.postDelayed(rotate, m * 60_000L)
    }

    private fun nextWallpaper() {
        if (wallLoading) return
        wallLoading = true
        val key = prefs.wallpaperKey
        scope.launch {
            val wall = wallpapers.next()
            val target = if (showingA) wallB else wallA
            val other = if (showingA) wallA else wallB
            wallFailed = wall == null && wallpapers.lastError != null
            if (wall != null) {
                target.background = null
                target.setImageBitmap(wall.bitmap)
                creditTitle.text = wall.title.ifBlank { "Untitled" }
                creditSub.text = "${wall.source} · dark only"
                creditTitle.maxWidth = u(170)
            } else {
                fallbackIndex++
                target.setImageDrawable(null)
                target.background = Wallpapers.fallback(fallbackIndex, resources.displayMetrics.widthPixels)
                creditTitle.text = Wallpapers.FALLBACK_NAMES[Math.floorMod(fallbackIndex, Wallpapers.FALLBACK_NAMES.size)]
                creditSub.text = "Built-in · ${wallpapers.lastError ?: "Wallhaven unavailable"}"
            }
            target.animate().alpha(1f).setDuration(800).start()
            other.animate().alpha(0f).setDuration(800).withEndAction {
                if (other.alpha == 0f) other.setImageDrawable(null)
            }.start()
            showingA = !showingA
            shownWallKey = key
            wallLoading = false
        }
    }

    // ---------------------------------------------------------------- helpers

    private fun launch(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "Can't open that", Toast.LENGTH_SHORT).show()
        } catch (e: SecurityException) {
            Toast.makeText(this, "Not allowed to open that", Toast.LENGTH_SHORT).show()
        }
    }
}
