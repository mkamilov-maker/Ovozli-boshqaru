package uz.maqsad.ovoz

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Ovoz sozlamalari: chaqiruv so'zi, javob ovozi tanlash, faqat o'z ovozim. */
class VoiceSettingsActivity : Activity() {

    private lateinit var content: LinearLayout
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var voices: List<Voice> = emptyList()
    private var note = ""

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        val root = Ui.screen(this, Store.blindMode)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(
            ScrollView(this).apply { addView(content) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )
        setContentView(root)
        tts = TextToSpeech(this) { st ->
            if (st == TextToSpeech.SUCCESS) {
                ttsReady = true
                voices = try {
                    (tts?.voices ?: emptySet()).filter { v ->
                        val l = v.locale.language
                        l == "tr" || l == "az" || l == "uz" || l == "ru" || l == "kk" || l == "tt"
                    }.sortedWith(compareBy<Voice>({ rank(it.locale.language) }, { it.name }))
                } catch (e: Exception) {
                    emptyList()
                }
            }
            runOnUiThread { build() }
        }
        build()
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }

    private fun rank(l: String) = when (l) { "uz" -> 0; "tr" -> 1; "az" -> 2; "kk" -> 3; "ru" -> 4; else -> 5 }

    private fun tv(text: String, bold: Boolean = false, size: Float = 14f) =
        Ui.label(this, text, size, if (bold) Ui.TEXT else Ui.MUTED, bold).apply {
            setPadding(0, dp(10), 0, dp(4))
        }

    private fun btn(text: String, onClick: () -> Unit) = Ui.button(this, text, Ui.CARD2, Ui.TEXT, 52, onClick)

    private fun restartIfRunning() {
        if (!Bus.running) return
        val i = Intent(this, VoiceService::class.java)
            .setAction(VoiceService.ACTION_START)
            .putExtra(VoiceService.EXTRA_LANG, Bus.lang)
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
        } catch (e: Exception) {
            note = "Qayta ishga tushirib bo'lmadi: ${e.message}"
        }
    }

    private fun build() {
        content.removeAllViews()
        content.addView(tv("Ovoz sozlamalari", true, 20f))

        // 1) Chaqiruv so'zi
        content.addView(tv("1. Chaqiruv so'zi", true))
        content.addView(
            tv(
                "Hozir: «${Store.wakeWord}». Chaqiruv rejimi yoqilganda shu so'zni aytasiz. " +
                    "Tanlagandan keyin asosiy ekrandagi «O'rgatish» ni bosib, o'z talaffuzingizni o'rgating " +
                    "(model «Klod» ni birdan tushunmasligi mumkin)."
            )
        )
        content.addView(btn("Chaqiruv so'zini almashtirish: Oy ↔ Klod (Claude)") {
            Store.wakeWord = if (Store.wakeWord == "Oy") "Klod" else "Oy"
            build()
        })

        // 2) Javob ovozi
        content.addView(tv("2. Javob ovozi", true))
        val cur = Store.ttsVoice
        content.addView(tv("Tanlangan: " + if (cur.isBlank()) "avtomatik" else cur))
        content.addView(btn("Avtomatik (standart)") {
            Store.ttsVoice = ""
            note = "Ovoz avtomatik bo'ldi."
            build()
        })
        if (!ttsReady) {
            content.addView(tv("Ovoz dvigateli tayyorlanmoqda..."))
        } else if (voices.isEmpty()) {
            content.addView(tv("Mos ovoz topilmadi. Telefonda «Распознавание и синтез речи» (Google) o'rnatilganini tekshiring."))
        } else {
            content.addView(tv("Bosing: ovoz eshitiladi va tanlanadi. Turkcha ovozlar o'zbek matnini yaxshi o'qiydi."))
            for (v in voices) {
                val q = if (v.quality >= Voice.QUALITY_HIGH) " ★" else ""
                val net = if (v.isNetworkConnectionRequired) " (internet)" else ""
                content.addView(btn("${v.locale.language.uppercase()}  ${v.name}$q$net") { pick(v) })
            }
        }

        // 3) Faqat o'z ovozim
        content.addView(tv("3. Faqat mening ovozim", true))
        val has = Store.voicePrint() != null
        content.addView(
            tv(
                "Shovqinli joyda boshqalar gapi buyruq bo'lib qolmasligi uchun. Faqat VOSK rejimida ishlaydi. " +
                    "«Yordam», «men xavfsizman», qo'ng'iroqni ko'tarish/rad etish har kimning ovozida ham ishlaydi. " +
                    "Birinchi marta ~15 MB qo'shimcha model yuklanadi (internet kerak)."
            )
        )
        content.addView(btn(if (has) "Ovoz izimni qayta o'rgatish" else "Ovoz izimni o'rgatish (6 ta gap)") { enroll() })
        if (has) {
            content.addView(btn("«Faqat mening ovozim»: " + if (Store.speakerOnly) "YOQILGAN" else "o'chirilgan") {
                Store.speakerOnly = !Store.speakerOnly
                restartIfRunning()
                build()
            })
            val thr = Store.spkThreshold
            val name = when {
                thr <= 0.36f -> "qattiq"
                thr <= 0.5f -> "o'rta"
                else -> "yumshoq"
            }
            content.addView(btn("Sezgirlik: $name (bosib o'zgartiring)") {
                Store.spkThreshold = when {
                    Store.spkThreshold <= 0.36f -> 0.45f
                    Store.spkThreshold <= 0.5f -> 0.58f
                    else -> 0.32f
                }
                build()
            })
            content.addView(tv("Sizni tanimasa — «yumshoq»; boshqalarni ham o'tkazsa — «qattiq». Jurnalda «ovoz masofasi» ko'rinadi."))
            content.addView(btn("Ovoz izini o'chirish") {
                Store.setVoicePrint(null)
                Store.speakerOnly = false
                restartIfRunning()
                note = "Ovoz izi o'chirildi."
                build()
            })
        }

        if (note.isNotBlank()) content.addView(tv(note, true))
        content.addView(btn("← Orqaga") { finish() })
    }

    private fun pick(v: Voice) {
        Store.ttsVoice = v.name
        val t = tts ?: return
        try {
            t.voice = v
            t.setSpeechRate(Store.ttsRate)
            t.setPitch(Store.ttsPitch)
            val l = v.locale.language
            val sample = "Salom, men sizning ovozli yordamchingizman. Buyruq bering."
            val text = if (l == "tr" || l == "az") Say.toTurkishReading(sample) else sample
            t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "demo")
        } catch (e: Exception) {
            note = "Bu ovozni ishlatib bo'lmadi: ${e.message}"
        }
        note = "Tanlandi: ${v.name}"
        build()
    }

    private fun enroll() {
        if (Store.engine == "google") {
            note = "Ovoz izi uchun vaqtincha VOSK ishlatiladi (internet orqali model yuklanadi)."
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            note = "Avval asosiy ekranda «1. Ruxsatlar» ni bosing (mikrofon)."
            build()
            return
        }
        val i = Intent(this, VoiceService::class.java)
            .setAction(VoiceService.ACTION_ENROLL)
            .putExtra(VoiceService.EXTRA_LANG, Bus.lang)
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
            note = "Boshlandi. Ilova aytadi: 6 ta uzunroq gap ayting. Jurnalda ✎ qatorlari chiqadi."
        } catch (e: Exception) {
            note = "Boshlab bo'lmadi: ${e.message}"
        }
        build()
    }
}
