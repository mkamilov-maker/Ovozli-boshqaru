package uz.maqsad.ovoz

import android.os.Handler
import android.os.Looper

/** Fon xizmati (VoiceService) bilan ekran (MainActivity) o'rtasidagi oddiy aloqa. Hammasi asosiy oqimda. */
object Bus {
    val lines = ArrayList<String>()

    @set:JvmName("assignStatus")
    var status: String = "Tayyor."

    @set:JvmName("assignRunning")
    var running = false

    var lang: String
        get() = Store.lang
        set(v) { Store.lang = v }
    var onChange: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())

    fun addLine(s: String) {
        main.post {
            lines.add(s)
            if (lines.size > 500) lines.removeAt(0)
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

    fun updateStatus(s: String) = setStatus(s)

    fun updateRunning(r: Boolean) = setRunning(r)
}
