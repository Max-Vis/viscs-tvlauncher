package dev.docklauncher

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class SettingsActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var city: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        U.init(this)
        prefs = Prefs(this)
    }

    override fun onResume() {
        super.onResume()
        setContentView(buildForm()) // rebuilt so the Nuvio sign-in state is current
    }

    private fun buildForm(): View {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(u(24), u(40), u(24), u(60))
            clipChildren = false
            clipToPadding = false
        }
        form.addView(TextView(this).apply { text = "Launcher settings"; style(32, C.text, bold = true) },
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { bottomMargin = u(24) })

        section(form, "WEATHER")
        city = field(form, "City", prefs.city, "e.g. Berlin")

        section(form, "WALLPAPER")
        cycler(form, "Wallhaven topic", Prefs.TOPICS, prefs.topic, { it }) { prefs.topic = it }
        cycler(form, "Change every", Prefs.ROTATIONS, prefs.rotateMinutes, { if (it == 0) "Never" else "$it min" }) { prefs.rotateMinutes = it }
        cycler(form, "Maximum brightness", Prefs.BRIGHTNESS, prefs.maxBrightness, { "$it %" }) { prefs.maxBrightness = it }
        form.addView(TextView(this).apply {
            text = "Wallpapers come from wallhaven.cc (safe-for-work only). Images brighter than the maximum are skipped."
            style(13, C.dim)
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = u(8); bottomMargin = u(8) })

        section(form, "NUVIO · CONTINUE WATCHING")
        if (NuvioSync.signedIn(prefs)) {
            form.addView(TextView(this).apply {
                text = "Signed in" + (prefs.nuvioUser.takeIf { it.isNotBlank() }?.let { " as $it" } ?: "")
                style(15, C.muted)
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = u(10) })
            val profiles = prefs.nuvioProfiles.split("|").mapNotNull {
                val i = it.substringBefore(":").toIntOrNull() ?: return@mapNotNull null
                i to it.substringAfter(":")
            }.ifEmpty { (1..4).map { it to "Profile $it" } }
            val names = profiles.toMap()
            cycler(form, "Profile", profiles.map { it.first }, prefs.nuvioProfile, { names[it] ?: "Profile $it" }) { prefs.nuvioProfile = it }
            val hidden = prefs.hiddenCards.size
            if (hidden > 0) button(form, "Show hidden cards again ($hidden)") { prefs.hiddenCards = emptySet(); setContentView(buildForm()) }
            form.addView(TextView(this).apply {
                text = "Tip: hold OK on a card to hide it from Continue watching."
                style(13, C.dim)
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = u(10) })
            button(form, "Sign out of Nuvio") { NuvioSync.signOut(prefs); setContentView(buildForm()) }
        } else {
            button(form, "Sign in with Nuvio") { startActivity(Intent(this, NuvioLoginActivity::class.java)) }
        }

        section(form, "LOOK")
        cycler(form, "Accent colour", Prefs.ACCENTS, prefs.accent, { accentName(it) }) { prefs.accent = it }

        section(form, "SYSTEM")
        button(form, "Open Android settings") { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        button(form, "Done") { save(); finish() }

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0B0D12"))
            isVerticalScrollBarEnabled = false
        }
        val center = FrameLayout(this)
        center.addView(form, FrameLayout.LayoutParams(u(720), WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
        scroll.addView(center, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        return scroll
    }

    override fun onPause() {
        super.onPause()
        save()
    }

    private fun save() {
        prefs.city = city.text.toString().trim()
    }

    private fun accentName(c: Int) = when (Prefs.ACCENTS.indexOf(c)) {
        0 -> "Red"; 1 -> "Blue"; 2 -> "Amber"; 3 -> "Green"; else -> "Custom"
    }

    private fun section(parent: LinearLayout, title: String) {
        parent.addView(TextView(this).apply { text = title; style(13, C.dim, bold = true); letterSpacing = 0.12f },
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = u(24); bottomMargin = u(10) })
    }

    private fun rowBox(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = rounded(Color.parseColor("#141821"), uf(14), C.strokeSoft, u(1))
        setPadding(u(20), 0, u(20), 0)
    }

    private fun field(parent: LinearLayout, label: String, value: String, hint: String): EditText {
        val box = rowBox()
        box.addView(TextView(this).apply { text = label; style(16, C.text) }, LinearLayout.LayoutParams(u(240), WRAP_CONTENT))
        val et = EditText(this).apply {
            setText(value)
            this.hint = hint
            setHintTextColor(C.dim)
            style(16, C.text)
            background = null
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        box.addView(et, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        et.setOnFocusChangeListener { _, has ->
            box.background = rounded(Color.parseColor("#141821"), uf(14), if (has) C.text else C.strokeSoft, if (has) u(3) else u(1))
        }
        parent.addView(box, LinearLayout.LayoutParams(MATCH_PARENT, u(60)).apply { bottomMargin = u(10) })
        return et
    }

    private fun <T> cycler(parent: LinearLayout, label: String, options: List<T>, current: T, show: (T) -> String, onChange: (T) -> Unit) {
        var idx = options.indexOf(current).coerceAtLeast(0)
        val box = rowBox()
        box.addView(TextView(this).apply { text = label; style(16, C.text) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val value = TextView(this).apply { text = "‹  ${show(options[idx])}  ›"; style(16, C.text, bold = true) }
        box.addView(value)
        box.focusFx(uf(14), grow = 1.02f)
        fun step(d: Int) {
            idx = Math.floorMod(idx + d, options.size)
            value.text = "‹  ${show(options[idx])}  ›"
            onChange(options[idx])
        }
        box.setOnClickListener { step(1) }
        box.setOnKeyListener { _, keyCode, event ->
            if (event.action != android.view.KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (keyCode) {
                android.view.KeyEvent.KEYCODE_DPAD_LEFT -> { step(-1); true }
                android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> { step(1); true }
                else -> false
            }
        }
        parent.addView(box, LinearLayout.LayoutParams(MATCH_PARENT, u(60)).apply { bottomMargin = u(10) })
    }

    private fun button(parent: LinearLayout, label: String, onClick: () -> Unit) {
        val b = TextView(this).apply {
            text = label
            style(16, C.text, bold = true)
            gravity = Gravity.CENTER
            background = rounded(Color.parseColor("#1F2533"), uf(14))
            focusFx(uf(14), grow = 1.02f)
            setOnClickListener { onClick() }
        }
        parent.addView(b, LinearLayout.LayoutParams(MATCH_PARENT, u(56)).apply { bottomMargin = u(10) })
    }
}
