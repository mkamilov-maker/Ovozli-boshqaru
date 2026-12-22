package uz.maqsad.ovoz

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Jurnal sahifasi: ilova nimani eshitgani va nima qilgani.
 * "•" yoki "·" bilan boshlangan (eshitilgan) qatorni bosib, nima demoqchi bo'lganingizni ko'rsatsangiz,
 * ilova shuni o'rganadi.
 */
class LogActivity : Activity() {

    private lateinit var box: LinearLayout
    private lateinit var scroll: ScrollView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(28), dp(16), dp(12))
        }

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val back = Button(this).apply {
            text = "← Orqaga"
            setOnClickListener { finish() }
        }
        val clear = Button(this).apply {
            text = "Tozalash"
            setOnClickListener {
                Bus.lines.clear()
                render()
            }
        }
        row.addView(back, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(clear, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(row)

        root.addView(TextView(this).apply {
            text = "Noto'g'ri tushunilgan qatorni (• yoki ·) bosing va nima demoqchi bo'lganingizni tanlang: ilova o'rganadi."
            textSize = 12f
            setPadding(0, dp(6), 0, 0)
        })

        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll = ScrollView(this).apply { addView(box) }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        Bus.onChange = { render() }
        render()
    }

    override fun onPause() {
        Bus.onChange = null
        super.onPause()
    }

    private fun render() {
        box.removeAllViews()
        if (Bus.lines.isEmpty()) {
            box.addView(TextView(this).apply { text = "Hozircha bo'sh."; textSize = 16f })
        }
        for (line in Bus.lines.takeLast(200)) {
            val tappable = line.startsWith("• ") || line.startsWith("· ")
            box.addView(TextView(this).apply {
                text = line
                textSize = 16f
                setPadding(0, dp(if (tappable) 8 else 2), 0, dp(if (tappable) 8 else 2))
                if (tappable) {
                    setBackgroundColor(0x14000000)
                    setOnClickListener { teachDialog(line) }
                }
            })
        }
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun teachDialog(line: String) {
        var heard = line.substring(2).trim()
        // "(ishonch past)" va "(boshqa ovoz ...)" kabi izohlarni olib tashlaymiz.
        heard = heard.replace(Regex("\\s*\\(ishonch past\\)$"), "")
        heard = heard.replace(Regex("^\\(boshqa ovoz[^)]*\\)\\s*"), "")
        val tk = CommandParser.tokens(heard)
        if (tk.isEmpty()) return

        val lang = Bus.lang
        val items = ArrayList<Say.TeachItem>(Say.teachItems(lang))
        if (lang == "uz") {
            items.add(Say.TeachItem("yordam (favqulodda)", "yordam"))
            items.add(Say.TeachItem("men xavfsizman", "xavfsizman"))
            items.add(Say.TeachItem("qo'ng'iroqni ko'tar", "kotar"))
            items.add(Say.TeachItem("rad et", "rad et"))
            items.add(Say.TeachItem("xabarni o'qi", "xabarni oqi"))
            items.add(Say.TeachItem("javob yoz", "javob yoz"))
            items.add(Say.TeachItem("skrinshot", "skrinshot"))
            items.add(Say.TeachItem("ortga", "ortga"))
            items.add(Say.TeachItem("oxirgi ilovalar", "oxirgi ilovalar"))
        }
        val labels = items.map { if (it.wake) "«${it.prompt}» (chaqiruv so'zi)" else it.prompt }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Eshitilgan: «$heard». Aslida nima dedingiz?")
            .setItems(labels) { _, which ->
                val item = items[which]
                for (w in heard.lowercase().split(Regex("\\s+"))) if (w.isNotBlank()) Store.addRaw(w)
                if (item.wake) {
                    if (tk.size <= 2) Store.addWake(Text.norm(tk.joinToString("")))
                } else {
                    // Gapning boshida chaqiruv so'zi bo'lsa, uni olib tashlaymiz.
                    val wi = Resolver.wakeEnd(tk)
                    val body = if (wi >= 0 && wi < tk.size - 1) tk.drop(wi + 1) else tk
                    Store.addAlias(body.joinToString(" "), item.canon)
                }
                Toast.makeText(this, "O'rgandim. Keyingi ishga tushirishda to'liq kuchga kiradi.", Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Bekor", null)
            .show()
    }
}
