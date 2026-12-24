package uz.maqsad.ovoz

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Bosh ekran. Ikki ko'rinish:
 *  - oddiy: rangli, o'rtada katta mikrofon, pastda Yordam / Jurnal / Sozlamalar;
 *  - ko'r rejimi: qora fon, ulkan tugmalar, hamma narsa ovozda.
 * Eshitish va buyruqlar VoiceService (fon xizmati) ichida bo'ladi.
 */
class MainActivity : Activity() {

    private val langNames = mapOf("uz" to "O'zbekcha", "ru" to "Русский", "tr" to "Türkçe")
    private val langOrder = listOf("uz", "ru", "tr")

    private var builtBlind = false
    private var builtBig = false
    private var builtLang = ""
    private var pendingStart = false
    private var autoStarted = false

    private var micOuter: View? = null
    private var micInner: TextView? = null
    private var statusPill: TextView? = null
    private var statusDetail: TextView? = null
    private var lastText: TextView? = null
    private var banner: TextView? = null
    private var mainBtnBlind: TextView? = null
    private var langChip: TextView? = null

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        build()
        if (!Store.firstRunDone) askFirstRun()
    }

    override fun onResume() {
        super.onResume()
        if (builtBlind != Store.blindMode || builtBig != Store.bigText || builtLang != Store.lang) build()
        Bus.onChange = { render() }
        render()
        // Ko'r rejimida ilova ochilishi bilan o'zi eshitishni boshlaydi.
        if (Store.blindMode && !Bus.running && !autoStarted && Perms.micOk(this)) {
            autoStarted = true
            Svc.start(this)
        }
    }

    override fun onPause() {
        Bus.onChange = null
        super.onPause()
    }

    private fun askFirstRun() {
        Store.firstRunDone = true
        AlertDialog.Builder(this)
            .setTitle(Tr.t("Ko'rishingiz qiyinmi?"))
            .setMessage(
                Tr.t("Ko'zi ko'rmaydiganlar rejimida ekran oddiy va qora bo'ladi.") + " " +
                    Tr.t("Keyin Sozlamalar → Ko'rinish bo'limida o'zgartirish mumkin.")
            )
            .setPositiveButton(Tr.t("Ha, ko'r rejimi")) { _, _ ->
                Store.blindMode = true
                build()
                render()
            }
            .setNegativeButton(Tr.t("Yo'q, oddiy")) { _, _ -> }
            .setCancelable(false)
            .show()
    }

    // ---------- Ko'rinish ----------

    private fun build() {
        builtBlind = Store.blindMode
        builtBig = Store.bigText
        builtLang = Store.lang
        micOuter = null
        micInner = null
        statusPill = null
        banner = null
        mainBtnBlind = null
        langChip = null
        if (Store.blindMode) buildBlind() else buildNormal()
    }

    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

    private fun buildNormal() {
        val root = Ui.screen(this)
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(Ui.BG)
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(col)
        root.addView(scroll, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Sarlavha
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(Ui.label(this, "Ovozli yordamchi", 22f, Ui.TEXT, true))
        titles.addView(Ui.label(this, "Ovoz bilan telefonni boshqaring", 13f, Ui.MUTED))
        head.addView(titles, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        langChip = Ui.label(this, "", 14f, Ui.TEXT, true).apply {
            background = Ui.shape(Ui.CARD2, 20, this@MainActivity)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setOnClickListener { cycleLang() }
        }
        head.addView(langChip)
        col.addView(head)

        // Sozlash tugallanmagan bo'lsa ogohlantirish
        banner = Ui.label(this, "⚠ Sozlash tugallanmagan. Bosing va davom eting", 15f, Ui.BLACK, true).apply {
            background = Ui.shape(Ui.ORANGE, 16, this@MainActivity)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setOnClickListener { startActivity(Intent(this@MainActivity, SetupActivity::class.java)) }
            visibility = View.GONE
        }
        col.addView(banner, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })

        // Mikrofon
        val micBox = FrameLayout(this)
        val outer = View(this)
        micOuter = outer
        micBox.addView(outer, FrameLayout.LayoutParams(dp(250), dp(250), Gravity.CENTER))
        val inner = TextView(this).apply {
            text = "🎤"
            textSize = Ui.sp(70f)
            gravity = Gravity.CENTER
            setOnClickListener { onMainButton() }
        }
        micInner = inner
        micBox.addView(inner, FrameLayout.LayoutParams(dp(190), dp(190), Gravity.CENTER))
        col.addView(micBox, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(270)).apply { topMargin = dp(8) })

        statusPill = Ui.label(this, "", 17f, Ui.TEXT, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(8), dp(18), dp(8))
        }
        col.addView(statusPill, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })
        statusDetail = Ui.label(this, "", 13f, Ui.MUTED).apply { gravity = Gravity.CENTER }
        col.addView(statusDetail, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        })

        // Oxirgi gaplar
        val card = Ui.card(this).apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(12)
        }
        lastText = Ui.label(this, "", 17f, Ui.TEXT)
        card.addView(lastText)
        col.addView(card)

        // Pastki tugmalar
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(
            Ui.button(this, "⚠\nYordam", Ui.RED, heightDp = 84) { sosTapped() },
            lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(6) }
        )
        row.addView(
            Ui.button(this, "🕘\nJurnal", Ui.BLUE, heightDp = 84) {
                startActivity(Intent(this, LogActivity::class.java))
            },
            lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(3); rightMargin = dp(3) }
        )
        row.addView(
            Ui.button(this, "⚙\nSozlamalar", 0xFF16A34A.toInt(), heightDp = 84) {
                startActivity(Intent(this, SettingsActivity::class.java))
            },
            lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(6) }
        )
        col.addView(row, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        setContentView(root)
    }

    private fun buildBlind() {
        val root = Ui.screen(this, true)
        root.addView(Ui.label(this, "Ovozli yordamchi", 22f, Ui.YELLOW, true))

        val big = Ui.label(this, "", 34f, Ui.BLACK, true).apply {
            gravity = Gravity.CENTER
            background = Ui.shape(Ui.YELLOW, 28, this@MainActivity)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setOnClickListener { onMainButton() }
        }
        mainBtnBlind = big
        root.addView(big, lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(12); bottomMargin = dp(12) })

        statusDetail = Ui.label(this, "", 20f, Ui.TEXT).apply { gravity = Gravity.CENTER }
        root.addView(statusDetail, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(12)
        })

        root.addView(
            Ui.button(this, "YORDAM (SOS)", Ui.RED, Ui.TEXT, 110) { sosTapped() },
            lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
        )
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(
            Ui.button(this, "Jurnal", Ui.CARD2, Ui.TEXT, 72) { startActivity(Intent(this, LogActivity::class.java)) },
            lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(5) }
        )
        row.addView(
            Ui.button(this, "Sozlamalar", Ui.CARD2, Ui.TEXT, 72) {
                startActivity(Intent(this, SettingsActivity::class.java))
            },
            lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(5) }
        )
        root.addView(row)
        setContentView(root)
    }

    private fun render() {
        val running = Bus.running
        val st = Bus.status
        val loading = st.startsWith("Model") || st.startsWith("Ovoz izi")
        val color = when {
            !running -> Ui.GRAY
            loading -> Ui.ORANGE
            else -> Ui.GREEN
        }
        val stateWord = when {
            !running -> "○ O'chiq"
            loading -> "◌ Tayyorlanmoqda"
            else -> "● Eshityapti"
        }
        langChip?.text = (Bus.lang).uppercase() + " ▾"
        langChip?.contentDescription = Tr.t("Til: ${langNames[Bus.lang]}. O'zgartirish uchun bosing")

        micOuter?.background = Ui.shape((color and 0x00FFFFFF) or 0x33000000, 0, this, true)
        micInner?.background = Ui.shape(color, 0, this, true)
        micInner?.contentDescription = Tr.t(if (running) "Eshitishni to'xtatish. Hozir eshityapti" else "Eshitishni boshlash. Hozir o'chiq")
        statusPill?.text = Tr.t(stateWord)
        statusPill?.background = Ui.shape((color and 0x00FFFFFF) or 0x55000000, 20, this)
        statusDetail?.text = Tr.t(st)

        val last = Bus.lines.takeLast(3).map { Tr.t(it) }
        lastText?.text = if (last.isEmpty()) Tr.t("Salom! Mikrofonni bosing va buyruq bering.") else last.joinToString("\n")

        mainBtnBlind?.text = Tr.t(if (running) "ESHITISHNI\nTO'XTATISH" else "ESHITISHNI\nBOSHLASH")
        mainBtnBlind?.contentDescription = Tr.t(if (running) "Eshitishni to'xtatish tugmasi. Hozir eshityapti" else "Eshitishni boshlash tugmasi. Hozir o'chiq")

        banner?.visibility = if (Perms.allOk(this)) View.GONE else View.VISIBLE
    }

    // ---------- Boshqaruv ----------

    private fun cycleLang() {
        val next = langOrder[(langOrder.indexOf(Bus.lang) + 1) % langOrder.size]
        Bus.lang = next
        Svc.restartIfRunning(this)
        recreate()
    }

    private fun onMainButton() {
        if (Bus.running) {
            Svc.stop(this)
            return
        }
        if (!Perms.micOk(this)) {
            pendingStart = true
            requestPermissions(Perms.runtime(), 1)
            return
        }
        Svc.start(this)
    }

    private fun sosTapped() {
        if (!Perms.micOk(this)) {
            requestPermissions(Perms.runtime(), 1)
            return
        }
        Svc.start(this, VoiceService.ACTION_SOS)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (pendingStart && Perms.micOk(this)) Svc.start(this)
        pendingStart = false
        render()
    }
}
