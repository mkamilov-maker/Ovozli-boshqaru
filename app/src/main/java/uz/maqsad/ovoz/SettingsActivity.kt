package uz.maqsad.ovoz

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView

/** Sozlamalar: bo'limlarga bo'lingan kartalar. */
class SettingsActivity : Activity() {

    private lateinit var scroll: ScrollView
    private lateinit var box: LinearLayout

    private val langNames = mapOf("uz" to "O'zbekcha", "ru" to "Русский", "tr" to "Türkçe")
    private val langOrder = listOf("uz", "ru", "tr")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun build() {
        val keepY = if (::scroll.isInitialized) scroll.scrollY else 0
        val root = Ui.screen(this, Store.blindMode)
        scroll = ScrollView(this)
        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(box)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        box.addView(Ui.label(this, "Sozlamalar", 22f, Ui.TEXT, true))
        box.addView(Ui.hint(this, "Hammasini ovoz bilan ham o'zgartirsa bo'ladi: «sekinroq gapir», «chaqiruv rejimini yoq»."))

        // Eshitish
        val hear = Ui.card(this, "Eshitish")
        hear.addView(Ui.row(this, "Til", langNames[Bus.lang]) {
            Bus.lang = langOrder[(langOrder.indexOf(Bus.lang) + 1) % langOrder.size]
            Svc.restartIfRunning(this)
            build()
        })
        hear.addView(Ui.row(this, "Eshitish dvigateli", if (Store.engine == "google") "Google (internet)" else "Vosk (internetsiz)") {
            Store.engine = if (Store.engine == "google") "vosk" else "google"
            Svc.restartIfRunning(this)
            build()
        })
        hear.addView(Ui.switchRow(this, "Chaqiruv rejimi (avval «${Store.wakeWord}» deng)", Store.wakeEnabled) {
            Store.wakeEnabled = it
            Svc.restartIfRunning(this)
        })
        hear.addView(Ui.row(this, "Chaqiruv so'zi, ovoz tanlash, «faqat mening ovozim»", Store.wakeWord) {
            startActivity(Intent(this, VoiceSettingsActivity::class.java))
        })
        hear.addView(Ui.row(this, "Mikrofon kuchaytirish (past ovoz uchun)", "${Store.gain.toInt()}x") {
            Store.gain = if (Store.gain >= 4f) 1f else Store.gain + 1f
            Svc.restartIfRunning(this)
            build()
        })
        box.addView(hear)

        // Ovoz
        val voice = Ui.card(this, "Ovoz")
        voice.addView(Ui.switchRow(this, "Javoblarni ovozda aytish", Store.speakReplies || Store.blindMode) {
            Store.speakReplies = it
        })
        voice.addView(Ui.row(this, "Gapirish tezligi", "%.1fx".format(Store.ttsRate)) {
            val r = listOf(0.8f, 0.9f, 1.0f, 1.1f, 1.2f)
            val i = r.indexOfFirst { Math.abs(it - Store.ttsRate) < 0.03f }
            Store.ttsRate = r[(i + 1) % r.size]
            build()
        })
        voice.addView(Ui.row(this, "Ovoz toni", "%.1f".format(Store.ttsPitch)) {
            val p = listOf(0.9f, 1.0f, 1.1f)
            val i = p.indexOfFirst { Math.abs(it - Store.ttsPitch) < 0.03f }
            Store.ttsPitch = p[(i + 1) % p.size]
            build()
        })
        voice.addView(Ui.row(this, "Ovoz tanlash va «faqat mening ovozim»") {
            startActivity(Intent(this, VoiceSettingsActivity::class.java))
        })
        box.addView(voice)

        // Xabarlar
        val msg = Ui.card(this, "Xabarlar")
        msg.addView(Ui.switchRow(this, "Kelgan xabarlarni o'zi o'qib berish", Store.autoRead) { Store.autoRead = it })
        msg.addView(Ui.hint(this, "Buyruqlar: «xabarni o'qi», «javob yoz». Bildirishnomalarga kirish yoqilgan bo'lishi kerak."))
        box.addView(msg)

        // Favqulodda yordam
        val sos = Ui.card(this, "Favqulodda yordam")
        sos.addView(
            Ui.row(this, "Kontaktlar, Telegram bot, sinov", "${Store.contacts().size} kontakt, ${Store.botChats().size} Telegram") {
                startActivity(Intent(this, SosActivity::class.java))
            }
        )
        box.addView(sos)

        // O'rgatish
        val teach = Ui.card(this, "O'rgatish")
        teach.addView(Ui.row(this, "«${Store.wakeWord}» va buyruqlarni o'z talaffuzimga o'rgatish") { startTeaching() })
        teach.addView(Ui.row(this, "O'rgatilganlarni tozalash", "${Store.learnedCount()} ta") {
            Store.clearLearned()
            build()
        })
        teach.addView(Ui.hint(this, "Noto'g'ri tushunilgan gapni Jurnal sahifasida bosib ham o'rgatish mumkin."))
        box.addView(teach)

        // Ko'rinish
        val look = Ui.card(this, "Ko'rinish")
        look.addView(Ui.switchRow(this, "Ko'zi ko'rmaydiganlar rejimi", Store.blindMode) {
            Store.blindMode = it
            build()
        })
        look.addView(Ui.hint(this, "Qora fon, ulkan tugmalar, ilova o'zi gapiradi va ochilishi bilan eshita boshlaydi."))
        look.addView(Ui.switchRow(this, "Katta yozuv", Store.bigText) {
            Store.bigText = it
            build()
        })
        box.addView(look)

        // Tayyorlash
        val setup = Ui.card(this, "Bir martalik sozlash")
        setup.addView(Ui.row(this, "Ruxsatlar va maxsus imkoniyatlar", if (Perms.allOk(this)) "✓ tayyor" else "⚠ tugallanmagan") {
            startActivity(Intent(this, SetupActivity::class.java))
        })
        box.addView(setup)

        box.addView(
            Ui.button(this, "← Orqaga", Ui.BLUE) { finish() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = Ui.dp(this@SettingsActivity, 4); bottomMargin = Ui.dp(this@SettingsActivity, 16) }
        )
        scroll.post { scroll.scrollTo(0, keepY) }
    }

    private fun startTeaching() {
        if (!Perms.micOk(this)) {
            requestPermissions(Perms.runtime(), 1)
            return
        }
        Svc.start(this, VoiceService.ACTION_TEACH)
        finish()
    }
}
