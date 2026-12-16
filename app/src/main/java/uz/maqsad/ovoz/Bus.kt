package uz.maqsad.ovoz

import android.os.Handler
import android.os.Looper

/** Fon xizmati (VoiceService) bilan ekran (MainActivity) o'rtasidagi oddiy aloqa. Hammasi asosiy oqimda. */
object Bus {
    val lines = ArrayList<String>()
    var status: String = "Tayyor."
    var running = false
    var lang = "uz"
    var onChange: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())

    fun addLine(s: String) {
        main.post {
            lines.add(s)
            if (lines.size > 200) lines.removeAt(0)
            onChange?.invoke()
        }
    }

    fun setStatus(s: String) {
        main.post {
            status = s
            onChange?.invoke()
        }
    }

    fun setRunning(r: Boolean) {
        main.post {
            running = r
            onChange?.invoke()
        }
    }
}
