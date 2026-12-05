package dev.docklauncher

import android.content.Context
import android.content.Intent
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager

data class TvIn(val id: String, val label: String, val hint: String, val intent: Intent)

/** The TV's sources (Live TV, HDMI, AV), read from Android's TV input framework. */
object Inputs {
    private const val TV_APP = "com.mediatek.wwtv.tvcenter"

    fun list(ctx: Context): List<TvIn> {
        val tim = ctx.getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager ?: return emptyList()
        val passthrough = mutableListOf<TvIn>()
        var liveTv: TvIn? = null
        for (info in tim.tvInputList) {
            try {
                if (info.isHidden(ctx)) continue
            } catch (_: Exception) { }
            if (info.isPassthroughInput) {
                val custom = info.loadCustomLabel(ctx)?.toString()?.takeIf { it.isNotBlank() }
                val label = custom ?: info.loadLabel(ctx).toString()
                val hint = when (info.type) {
                    TvInputInfo.TYPE_COMPOSITE -> "Composite"
                    TvInputInfo.TYPE_COMPONENT -> "Component"
                    else -> ""
                }
                passthrough += TvIn(
                    info.id, label, hint,
                    Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(info.id))
                )
            } else if (info.type == TvInputInfo.TYPE_TUNER && liveTv == null) {
                liveTvIntent(ctx)?.let { liveTv = TvIn(info.id, "Live TV", "Antenna", it) }
            }
        }
        val sorted = passthrough.sortedWith(compareBy({ it.hint.isNotEmpty() }, { it.label }))
        return listOfNotNull(liveTv) + sorted
    }

    private fun liveTvIntent(ctx: Context): Intent? {
        val pm = ctx.packageManager
        return pm.getLeanbackLaunchIntentForPackage(TV_APP) ?: pm.getLaunchIntentForPackage(TV_APP)
    }
}
