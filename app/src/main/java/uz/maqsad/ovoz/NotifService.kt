package uz.maqsad.ovoz

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Kelgan xabar: kim yozgani, matni va (bo'lsa) javob berish tugmasi. */
class Msg(
    val pkg: String,
    val sender: String,
    val text: String,
    val reply: Notification.Action?,
    var read: Boolean = false
)

/**
 * Bildirishnomalarni kuzatadi: kelgan xabarlarni eslab qoladi va kiruvchi qo'ng'iroqni sezadi.
 * Callback'lar asosiy oqimda chaqiriladi.
 */
class NotifService : NotificationListenerService() {

    companion object {
        val recent = ArrayList<Msg>()
        var connected = false

        @Volatile
        var instance: NotifService? = null
        var onIncomingCall: ((String) -> Unit)? = null
        var onNewMessage: ((Msg) -> Unit)? = null

        private var lastHiddenWarn = 0L
        private var lastCallKey = ""
        private var lastCallTime = 0L

        private val MESSENGERS = setOf(
            "com.whatsapp", "com.whatsapp.w4b",
            "org.telegram.messenger", "org.telegram.messenger.web",
            "com.google.android.apps.messaging", "com.samsung.android.messaging",
            "com.android.mms", "com.facebook.orca"
        )

        /**
         * Davom etayotgan/kiruvchi qo'ng'iroq bildirishnomasidagi tugmani bosadi
         * (Telegram, WhatsApp va telefon uchun; ekran qulflangan bo'lsa ham ishlaydi).
         */
        fun fireCallAction(labels: List<String>): Boolean {
            val inst = instance ?: return false
            val list = try {
                inst.activeNotifications
            } catch (e: Exception) {
                null
            } ?: return false
            val want = labels.map { Text.norm(it) }
            for (sbn in list) {
                val n = sbn.notification ?: continue
                val callish = n.category == Notification.CATEGORY_CALL ||
                    (sbn.packageName in MESSENGERS && (n.flags and Notification.FLAG_ONGOING_EVENT) != 0)
                if (!callish) continue
                val acts = n.actions ?: continue
                for (label in want) {
                    for (a in acts) {
                        val t = Text.norm(a.title?.toString() ?: "")
                        if (t.isNotEmpty() && t.contains(label)) {
                            try {
                                if (android.os.Build.VERSION.SDK_INT >= 34) {
                                    // Android 14: fondan ekran ochishga ruxsatni ochiq berish shart
                                    val opts = android.app.ActivityOptions.makeBasic()
                                        .setPendingIntentBackgroundActivityStartMode(
                                            android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                                        ).toBundle()
                                    a.actionIntent.send(inst, 0, null, null, null, null, opts)
                                } else {
                                    a.actionIntent.send()
                                }
                                return true
                            } catch (e: PendingIntent.CanceledException) {
                                // keyingisini sinaymiz
                            }
                        }
                    }
                }
            }
            return false
        }

        /** Xabarga uning o'z bildirishnomasidagi «Javob» tugmasi orqali matn yuboradi. */
        fun sendReply(ctx: Context, m: Msg, text: String): Boolean {
            val a = m.reply ?: return false
            val ris = a.remoteInputs ?: return false
            val intent = Intent()
            val bundle = Bundle()
            for (ri in ris) bundle.putCharSequence(ri.resultKey, text)
            android.app.RemoteInput.addResultsToIntent(ris, intent, bundle)
            return try {
                a.actionIntent.send(ctx, 0, intent)
                true
            } catch (e: PendingIntent.CanceledException) {
                false
            }
        }
    }

    override fun onListenerConnected() {
        connected = true
        instance = this
        Bus.addLine("— Bildirishnoma kuzatuvchisi ulandi —")
    }

    override fun onListenerDisconnected() {
        connected = false
        if (instance === this) instance = null
    }

    /** Xabar matnini turli joylardan qidiradi (Telegram/WhatsApp turlicha joylashtiradi). */
    private fun extractText(ex: Bundle): String? {
        ex.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.takeIf { it.isNotBlank() }?.let { return it }
        ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.takeIf { it.isNotBlank() }?.let { return it }
        ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.lastOrNull()?.toString()
            ?.takeIf { it.isNotBlank() }?.let { return it }
        @Suppress("DEPRECATION")
        val last = ex.getParcelableArray("android.messages")?.lastOrNull() as? Bundle
        return last?.getCharSequence("text")?.toString()?.takeIf { it.isNotBlank() }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (sbn.packageName == packageName) return
        val n = sbn.notification ?: return
        val ex = n.extras ?: return

        if (n.category == Notification.CATEGORY_CALL) {
            handleCall(sbn, n, ex)
            return
        }
        if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        val isMsg = n.category == Notification.CATEGORY_MESSAGE || sbn.packageName in MESSENGERS
        if (!isMsg) return

        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = extractText(ex)
        Bus.addLine(
            "🔔 ${sbn.packageName.substringAfterLast('.')}: sarlavha " + (if (title != null) "bor" else "yo'q") +
                ", matn " + (if (text != null) "bor" else "yo'q")
        )
        if (title == null || text == null) return
        if (text.contains("конфиденциальн", ignoreCase = true) ||
            text.contains("sensitive", ignoreCase = true) ||
            text.contains("content hidden", ignoreCase = true)
        ) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastHiddenWarn > 60000) {
                lastHiddenWarn = now
                Bus.addLine("✉ Xabar matni yashirilgan. Telefon: Sozlamalar → Bildirishnomalar → ekran qulfida «hamma mazmunni ko'rsatish»")
            }
            return
        }
        // Bir xil bildirishnoma yangilanishi qayta kelsa, takrorlamaymiz.
        if (recent.takeLast(5).any { it.sender == title && it.text == text }) return

        val reply = n.actions?.firstOrNull { a -> a.remoteInputs?.isNotEmpty() == true }
        val m = Msg(sbn.packageName, title, text, reply)
        recent.add(m)
        while (recent.size > 15) recent.removeAt(0)
        onNewMessage?.invoke(m)
    }

    private fun handleCall(sbn: StatusBarNotification, n: Notification, ex: Bundle) {
        // Android 12+ da: android.callType = 1 (kiruvchi), 2 (davom etayotgan). Eski telefonlarda full-screen intent bo'ladi.
        val type = if (ex.containsKey("android.callType")) ex.getInt("android.callType") else -1
        val incoming = type == 1 || (type == -1 && n.fullScreenIntent != null)
        if (!incoming) return
        val who = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "noma'lum"
        val now = SystemClock.elapsedRealtime()
        if (sbn.key == lastCallKey && now - lastCallTime < 20000) return
        lastCallKey = sbn.key
        lastCallTime = now
        onIncomingCall?.invoke(who)
    }
}
