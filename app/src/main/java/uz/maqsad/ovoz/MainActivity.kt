package uz.maqsad.ovoz

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * 1-bosqich: eshitadigan ilova.
 * Tugma bosiladi -> gapirasiz -> eshitilgan matn ekranda chiqadi (o'zbekcha yoki ruscha).
 * Maqsad: Vosk tanish sifatini o'z ovozingizda tekshirish.
 */
class MainActivity : Activity(), RecognitionListener {

    companion object {
        private const val SAMPLE_RATE = 16000.0f
        private const val REQ_AUDIO = 1
        private val MODEL_URLS = mapOf(
            "uz" to "https://alphacephei.com/vosk/models/vosk-model-small-uz-0.22.zip",
            "ru" to "https://alphacephei.com/vosk/models/vosk-model-small-ru-0.22.zip"
        )
        private val LANG_NAMES = mapOf("uz" to "O'zbekcha", "ru" to "Русский")
    }

    private var lang = "uz"
    private var model: Model? = null
    private var loadedLang: String? = null
    private var speech: SpeechService? = null
    private var listening = false
    private var busy = false

    private lateinit var langButton: Button
    private lateinit var mainButton: Button
    private lateinit var statusText: TextView
    private lateinit var resultText: TextView
    private lateinit var scroll: ScrollView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LibVosk.setLogLevel(LogLevel.WARNINGS)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(32), dp(20), dp(20))
        }

        val title = TextView(this).apply {
            text = "Ovozli boshqaruv — 1-bosqich"
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
        }
        root.addView(title)

        langButton = Button(this).apply {
            setOnClickListener { switchLang() }
        }
        root.addView(langButton)

        mainButton = Button(this).apply {
            textSize = 18f
            setOnClickListener { onMainButton() }
        }
        root.addView(
            mainButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(72)
            ).apply { topMargin = dp(12) }
        )

        statusText = TextView(this).apply {
            textSize = 15f
            gravity = Gravity.START
            setPadding(0, dp(12), 0, dp(8))
        }
        root.addView(statusText)

        resultText = TextView(this).apply { textSize = 18f }
        scroll = ScrollView(this).apply { addView(resultText) }
        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        )

        setContentView(root)
        refreshUi()
        setStatus("Tayyor. Tilni tanlang va tugmani bosing. Birinchi marta model (~50 MB) internetdan yuklanadi.")
    }

    // ---------- UI ----------

    private fun refreshUi() {
        langButton.text = "Til: ${LANG_NAMES[lang]}  (o'zgartirish)"
        mainButton.text = if (listening) "To'xtatish" else "Eshitishni boshlash"
        langButton.isEnabled = !busy
        mainButton.isEnabled = !busy
    }

    private fun setStatus(s: String) = runOnUiThread { statusText.text = s }

    private fun appendResult(s: String) = runOnUiThread {
        resultText.append(s + "\n")
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun switchLang() {
        if (listening) stopListening()
        lang = if (lang == "uz") "ru" else "uz"
        refreshUi()
        setStatus("Til almashtirildi: ${LANG_NAMES[lang]}")
    }

    private fun onMainButton() {
        if (listening) {
            stopListening()
            setStatus("To'xtatildi.")
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_AUDIO)
            return
        }
        startFlow()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_AUDIO) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startFlow()
            } else {
                setStatus("Mikrofon ruxsati berilmadi. Ilova ishlashi uchun ruxsat kerak.")
            }
        }
    }

    // ---------- Model + eshitish ----------

    private fun startFlow() {
        if (model != null && loadedLang == lang) {
            beginListening()
            return
        }
        busy = true
        refreshUi()
        val requested = lang
        Thread {
            try {
                setStatus("Model tayyorlanmoqda...")
                val dir = ensureModel(requested)
                setStatus("Model yuklanmoqda xotiraga...")
                val m = Model(dir.absolutePath)
                runOnUiThread {
                    model?.close()
                    model = m
                    loadedLang = requested
                    busy = false
                    if (lang == requested) beginListening() else refreshUi()
                }
            } catch (e: Exception) {
                runOnUiThread { busy = false; refreshUi() }
                setStatus("Xato: ${e.javaClass.simpleName}: ${e.message}")
            }
        }.start()
    }

    private fun beginListening() {
        try {
            val rec = Recognizer(model, SAMPLE_RATE)
            speech = SpeechService(rec, SAMPLE_RATE).also { it.startListening(this) }
            listening = true
            refreshUi()
            setStatus("Eshityapman... gapiring (${LANG_NAMES[lang]})")
        } catch (e: Exception) {
            setStatus("Eshitishni boshlab bo'lmadi: ${e.message}")
            refreshUi()
        }
    }

    private fun stopListening() {
        speech?.stop()
        speech?.shutdown()
        speech = null
        listening = false
        refreshUi()
    }

    override fun onDestroy() {
        super.onDestroy()
        speech?.shutdown()
        speech = null
        model?.close()
        model = null
    }

    /** Modelni (zip) yuklab, ochib, filesDir ichiga qo'yadi. Bir marta qilinadi. */
    private fun ensureModel(l: String): File {
        val target = File(filesDir, "model-$l")
        if (File(target, "ready.ok").exists()) return target
        target.deleteRecursively()

        val zip = File(cacheDir, "model-$l.zip")
        val conn = URL(MODEL_URLS.getValue(l)).openConnection() as HttpURLConnection
        conn.connectTimeout = 20000
        conn.readTimeout = 60000
        val total = conn.contentLengthLong
        conn.inputStream.use { input ->
            zip.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                var lastPct = -1
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    if (total > 0) {
                        val pct = (done * 100 / total).toInt()
                        if (pct != lastPct) {
                            lastPct = pct
                            setStatus("Model yuklanmoqda: $pct%")
                        }
                    }
                }
            }
        }

        setStatus("Model ochilmoqda...")
        val tmp = File(filesDir, "unpack-$l")
        tmp.deleteRecursively()
        tmp.mkdirs()
        val tmpPath = tmp.canonicalPath + File.separator
        ZipInputStream(zip.inputStream().buffered()).use { zin ->
            var e = zin.nextEntry
            while (e != null) {
                val f = File(tmp, e.name)
                if (!f.canonicalPath.startsWith(tmpPath)) throw SecurityException("zip yo'li noto'g'ri")
                if (e.isDirectory) {
                    f.mkdirs()
                } else {
                    f.parentFile?.mkdirs()
                    f.outputStream().use { zin.copyTo(it) }
                }
                e = zin.nextEntry
            }
        }
        val inner = tmp.listFiles()?.firstOrNull { it.isDirectory }
            ?: throw IllegalStateException("zip ichida model papkasi topilmadi")
        if (!inner.renameTo(target)) throw IllegalStateException("modelni ko'chirib bo'lmadi")
        File(target, "ready.ok").writeText("ok")
        tmp.deleteRecursively()
        zip.delete()
        return target
    }

    // ---------- Vosk natijalari ----------

    override fun onPartialResult(hypothesis: String?) {
        val t = hypothesis?.let { runCatching { JSONObject(it).optString("partial") }.getOrNull() }
        if (!t.isNullOrBlank()) setStatus("... $t")
    }

    override fun onResult(hypothesis: String?) {
        val t = hypothesis?.let { runCatching { JSONObject(it).optString("text") }.getOrNull() }
        if (!t.isNullOrBlank()) appendResult("• $t")
    }

    override fun onFinalResult(hypothesis: String?) {
        val t = hypothesis?.let { runCatching { JSONObject(it).optString("text") }.getOrNull() }
        if (!t.isNullOrBlank()) appendResult("• $t")
    }

    override fun onError(exception: Exception?) {
        setStatus("Xato: ${exception?.message}")
    }

    override fun onTimeout() {
        setStatus("Vaqt tugadi.")
    }
}
