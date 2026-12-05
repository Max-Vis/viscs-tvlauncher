package dev.docklauncher

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Every installed app. OK opens it; holding OK pins it to (or removes it from) the dock. */
class AllAppsActivity : Activity() {
    private lateinit var prefs: Prefs

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        U.init(this)
        prefs = Prefs(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B0D12"))
            setPadding(u(64), u(40), u(64), 0)
        }
        root.addView(TextView(this).apply { text = "All apps"; style(32, C.text, bold = true) })
        root.addView(TextView(this).apply { text = "Hold OK on an app to pin it to the dock or remove it"; style(14, C.dim) },
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = u(8); bottomMargin = u(20) })

        val grid = GridLayout(this).apply {
            columnCount = 5
            clipChildren = false
            clipToPadding = false
            setPadding(u(8), u(8), u(8), u(40))
        }
        val scroll = ScrollView(this).apply {
            clipChildren = false
            clipToPadding = false
            isVerticalScrollBarEnabled = false
            addView(grid)
        }
        root.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(root)

        val apps = loadApps()
        apps.forEachIndexed { i, ri -> grid.addView(tile(ri)); if (i == 0) grid.getChildAt(0).requestFocus() }
    }

    private fun loadApps(): List<ResolveInfo> {
        val pm = packageManager
        val seen = HashSet<String>()
        val out = mutableListOf<ResolveInfo>()
        for (cat in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            for (ri in pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(cat), 0)) {
                val pkg = ri.activityInfo.packageName
                if (pkg == packageName || !seen.add(pkg)) continue
                out += ri
            }
        }
        return out.sortedBy { it.loadLabel(pm).toString().lowercase() }
    }

    private fun tile(ri: ResolveInfo): View {
        val pm = packageManager
        val pkg = ri.activityInfo.packageName
        val label = ri.loadLabel(pm).toString()
        val w = u(208)
        val h = u(117)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            contentDescription = label
        }
        val box = FrameLayout(this).apply { background = rounded(C.tile, uf(10)) }
        val banner = ri.activityInfo.loadBanner(pm) ?: ri.activityInfo.applicationInfo.loadBanner(pm)
        if (banner != null) {
            box.addView(ImageView(this).apply { setImageDrawable(banner); scaleType = ImageView.ScaleType.CENTER_CROP },
                FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        } else {
            box.addView(ImageView(this).apply { setImageDrawable(ri.loadIcon(pm)) },
                FrameLayout.LayoutParams(u(56), u(56), Gravity.CENTER))
        }
        box.clipRounded(uf(10))
        col.addView(box, LinearLayout.LayoutParams(w, h))
        val title = TextView(this).apply { style(13, C.label).oneLine() }
        fun setTitle() { title.text = if (pkg in prefs.pinned) "$label  •  in dock" else label }
        setTitle()
        col.addView(title, LinearLayout.LayoutParams(w, WRAP_CONTENT).apply { topMargin = u(8) })

        col.focusFx(uf(10), grow = 1.06f, ringTarget = box)
        col.setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_MAIN).setComponent(ComponentName(pkg, ri.activityInfo.name))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {
                Toast.makeText(this, "Can't open $label", Toast.LENGTH_SHORT).show()
            }
        }
        col.setOnLongClickListener {
            val pins = prefs.pinned.toMutableList()
            if (pkg in pins) {
                pins.remove(pkg)
                Toast.makeText(this, "Removed $label from the dock", Toast.LENGTH_SHORT).show()
            } else {
                pins.add(pkg)
                Toast.makeText(this, "Pinned $label to the dock", Toast.LENGTH_SHORT).show()
            }
            prefs.pinned = pins
            setTitle()
            true
        }
        col.layoutParams = GridLayout.LayoutParams().apply {
            width = WRAP_CONTENT; height = WRAP_CONTENT
            setMargins(u(10), u(10), u(10), u(14))
        }
        return col
    }
}
