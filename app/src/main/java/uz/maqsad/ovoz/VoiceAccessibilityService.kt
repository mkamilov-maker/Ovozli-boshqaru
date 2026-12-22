package uz.maqsad.ovoz

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * "Maxsus imkoniyatlar" xizmati. U orqali:
 *  - qaysi ilova ochiq ekanini bilamiz,
 *  - Bosh ekran / ekranni qulflash tugmalarini bosamiz,
 *  - ekranda barmoq bilan surish (Instagram reels, TikTok) qilamiz.
 * Ekrandagi matnni faqat "ekranda nima bor" buyrug'i bilan o'qiydi va hech qayerga yubormaydi.
 */
class VoiceAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: VoiceAccessibilityService? = null

        @Volatile
        var currentPkg: String? = null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event != null && event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val p = event.packageName?.toString() ?: return
            if (p.contains("systemui") || p.contains("inputmethod") || p.contains("keyboard")) return
            currentPkg = p
        }
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    /** Ekrandagi ko'rinadigan matnlarni (parollarsiz) tartib bilan qaytaradi. */
    fun readScreen(): String {
        val root = rootInActiveWindow ?: return ""
        val out = ArrayList<String>()
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || out.size >= 60 || depth > 25) return
            if (!n.isVisibleToUser) return
            if (!n.isPassword) {
                val t = (n.text ?: n.contentDescription)?.toString()?.trim()
                if (!t.isNullOrBlank() && out.lastOrNull() != t) out.add(t)
            }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(root, 0)
        return out.joinToString(". ")
    }

    /** Nomi bo'yicha tugmani (yoki matnni) bosadi. */
    fun clickText(q: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val want = Text.norm(q)
        if (want.isEmpty()) return false
        var best: AccessibilityNodeInfo? = null
        var bestLen = Int.MAX_VALUE
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 25) return
            val t = (n.text ?: n.contentDescription)?.toString()
            if (t != null && n.isVisibleToUser && !n.isPassword) {
                val nt = Text.norm(t)
                if (nt.contains(want) && nt.length < bestLen) {
                    best = n
                    bestLen = nt.length
                }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(root, 0)
        var c: AccessibilityNodeInfo? = best
        var d = 0
        while (c != null && d < 7) {
            if (c.isClickable && c.isEnabled) return c.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            c = c.parent
            d++
        }
        return false
    }

    fun home(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    fun back(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun recents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)

    fun notifications(): Boolean = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)

    fun quickSettings(): Boolean = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)

    fun screenshot(): Boolean =
        if (Build.VERSION.SDK_INT >= 28) performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT) else false

    fun lock(): Boolean =
        if (Build.VERSION.SDK_INT >= 28) performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) else false

    /** fingerUp = true: barmoq pastdan tepaga suriladi (keyingi reels). */
    fun swipe(fingerUp: Boolean): Boolean {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        val x = w / 2f
        val y1 = if (fingerUp) h * 0.78f else h * 0.28f
        val y2 = if (fingerUp) h * 0.28f else h * 0.78f
        val path = Path().apply {
            moveTo(x, y1)
            lineTo(x, y2)
        }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 260))
            .build()
        return dispatchGesture(g, null, null)
    }
}
