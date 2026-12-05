package dev.docklauncher

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Sign in to the Nuvio account by scanning a QR code with the phone, like in the Nuvio app. */
class NuvioLoginActivity : Activity() {
    private val scope = MainScope()
    private var job: Job? = null
    private lateinit var prefs: Prefs
    private lateinit var qr: ImageView
    private lateinit var code: TextView
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        U.init(this)
        prefs = Prefs(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0B0D12"))
        }
        root.addView(TextView(this).apply { text = "Sign in to Nuvio"; style(32, C.text, bold = true) },
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        root.addView(TextView(this).apply {
            text = "Scan the code with your phone and confirm. Only your watch progress is read."
            style(15, C.dim); gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = u(10); bottomMargin = u(24) })
        qr = ImageView(this).apply { background = rounded(Color.WHITE, uf(16)); setPadding(u(12), u(12), u(12), u(12)) }
        root.addView(qr, LinearLayout.LayoutParams(u(280), u(280)))
        code = TextView(this).apply { style(16, C.muted); gravity = Gravity.CENTER }
        root.addView(code, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = u(20) })
        status = TextView(this).apply { style(15, C.text, bold = true); text = "Connecting to Nuvio…" }
        root.addView(status, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = u(14) })
        setContentView(root)

        if (!NuvioSync.configured) {
            status.text = "This build has no Nuvio server set (local.properties)."
            return
        }
        run()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun run() {
        job?.cancel()
        job = scope.launch {
            val ls = try {
                withContext(Dispatchers.IO) { NuvioSync.startLogin() }
            } catch (e: Exception) {
                status.text = "Couldn't start sign-in: ${e.message?.take(120)}"
                return@launch
            }
            qr.setImageBitmap(qrBitmap(ls.verifyUriComplete, u(256)))
            val shown = if (ls.userCode.length == 6) ls.userCode.take(3) + "-" + ls.userCode.drop(3) else ls.userCode
            code.text = "or open ${ls.verifyUri.removePrefix("https://")} and enter  $shown"
            status.text = "Waiting for confirmation on your phone…"
            while (true) {
                delay(ls.pollSeconds * 1000L)
                val st = try { withContext(Dispatchers.IO) { NuvioSync.poll(ls) } } catch (_: Exception) { "pending" }
                when (st) {
                    "approved" -> {
                        status.text = "Signing in…"
                        try {
                            withContext(Dispatchers.IO) { NuvioSync.exchange(ls, prefs) }
                            Toast.makeText(this@NuvioLoginActivity, "Signed in to Nuvio", Toast.LENGTH_SHORT).show()
                            finish()
                        } catch (e: Exception) {
                            status.text = "Sign-in failed: ${e.message?.take(120)}"
                        }
                        return@launch
                    }
                    "expired", "used", "cancelled" -> {
                        status.text = "The code $st. Getting a new one…"
                        delay(1500)
                        run()
                        return@launch
                    }
                }
            }
        }
    }

    private fun qrBitmap(text: String, size: Int): Bitmap {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
        val px = IntArray(size * size) { i -> if (m.get(i % size, i / size)) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
    }
}
