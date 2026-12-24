package uz.maqsad.ovoz

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/** Ko'rinish yordamchilari: ranglar, kartalar, tugmalar. Hamma narsa kod bilan (XML yo'q). */
object Ui {
    const val BG = 0xFF0B1B3F.toInt()
    const val CARD = 0xFF152B5C.toInt()
    const val CARD2 = 0xFF1E3A78.toInt()
    const val TEXT = 0xFFFFFFFF.toInt()
    const val MUTED = 0xFFB8C4E0.toInt()
    const val GREEN = 0xFF22C55E.toInt()
    const val BLUE = 0xFF2F6BFF.toInt()
    const val RED = 0xFFE5484D.toInt()
    const val GRAY = 0xFF5B6B8C.toInt()
    const val ORANGE = 0xFFF59E0B.toInt()
    const val YELLOW = 0xFFFFD60A.toInt()
    const val BLACK = 0xFF000000.toInt()

    fun dp(ctx: Context, v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    fun sp(v: Float) = v * (if (Store.bigText) 1.3f else 1f)

    fun shape(color: Int, radiusDp: Int, ctx: Context, oval: Boolean = false): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            if (oval) shape = GradientDrawable.OVAL else cornerRadius = dp(ctx, radiusDp).toFloat()
        }

    fun label(ctx: Context, s: String, size: Float = 16f, color: Int = TEXT, bold: Boolean = false) =
        TextView(ctx).apply {
            text = Tr.t(s)
            textSize = sp(size)
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    fun screen(a: Activity, blind: Boolean = false): LinearLayout {
        a.window.statusBarColor = if (blind) BLACK else BG
        a.window.navigationBarColor = if (blind) BLACK else BG
        return LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (blind) BLACK else BG)
            setPadding(dp(a, 16), dp(a, 28), dp(a, 16), dp(a, 12))
        }
    }

    fun card(ctx: Context, title: String? = null): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(CARD, 20, ctx)
            setPadding(dp(ctx, 16), dp(ctx, 12), dp(ctx, 16), dp(ctx, 12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(ctx, 12) }
            if (title != null) {
                addView(label(ctx, title, 18f, TEXT, true).apply {
                    setPadding(0, 0, 0, dp(ctx, 6))
                    contentDescription = Tr.t(title)
                })
            }
        }

    fun button(
        ctx: Context, text: String, color: Int, textColor: Int = TEXT, heightDp: Int = 56,
        onClick: () -> Unit
    ): Button = Button(ctx).apply {
        this.text = Tr.t(text)
        setPadding(dp(ctx, 4), paddingTop, dp(ctx, 4), paddingBottom)
        isAllCaps = false
        textSize = sp(16f)
        setTextColor(textColor)
        typeface = Typeface.DEFAULT_BOLD
        background = shape(color, 16, ctx)
        minHeight = dp(ctx, heightDp)
        minimumHeight = dp(ctx, heightDp)
        setOnClickListener { onClick() }
    }

    /** Karta ichidagi qator: nom + (qiymat) + ▸. */
    fun row(ctx: Context, title: String, value: String? = null, onClick: () -> Unit): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(ctx, 10), 0, dp(ctx, 10))
            minimumHeight = dp(ctx, 52)
            isClickable = true
            contentDescription = if (value != null) "${Tr.t(title)}: ${Tr.t(value)}" else Tr.t(title)
            setOnClickListener { onClick() }
            addView(
                label(ctx, title, 16f).apply { importantForAccessibility = TextView.IMPORTANT_FOR_ACCESSIBILITY_NO },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            if (value != null) {
                addView(label(ctx, value, 14f, MUTED).apply {
                    importantForAccessibility = TextView.IMPORTANT_FOR_ACCESSIBILITY_NO
                    setPadding(dp(ctx, 8), 0, dp(ctx, 8), 0)
                })
            }
            addView(label(ctx, "▸", 18f, MUTED).apply { importantForAccessibility = TextView.IMPORTANT_FOR_ACCESSIBILITY_NO })
        }

    fun switchRow(ctx: Context, title: String, checked: Boolean, onChange: (Boolean) -> Unit): Switch =
        Switch(ctx).apply {
            text = Tr.t(title)
            textSize = sp(16f)
            setTextColor(TEXT)
            isChecked = checked
            minHeight = dp(ctx, 52)
            minimumHeight = dp(ctx, 52)
            setOnCheckedChangeListener { _, v -> onChange(v) }
        }

    fun hint(ctx: Context, s: String) = label(ctx, s, 13f, MUTED).apply { setPadding(0, 0, 0, dp(ctx, 6)) }
}
