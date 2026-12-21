package uz.maqsad.ovoz

import android.app.Activity
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Jurnal sahifasi: ilova nimani eshitgani va nima qilgani. Asosiy ekranni uzaytirmaydi. */
class LogActivity : Activity() {

    private lateinit var tv: TextView
    private lateinit var scroll: ScrollView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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

        tv = TextView(this).apply {
            textSize = 16f
            setTextIsSelectable(true)
            setPadding(0, dp(8), 0, 0)
        }
        scroll = ScrollView(this).apply { addView(tv) }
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
        tv.text = if (Bus.lines.isEmpty()) "Hozircha bo'sh." else Bus.lines.joinToString("\n")
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }
}
