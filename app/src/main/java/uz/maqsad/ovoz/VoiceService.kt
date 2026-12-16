package uz.maqsad.ovoz

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService

/**
 * Fon xizmati: ilova yopiq yoki boshqa ilova ochiq bo'lsa ham mikrofonni eshitib turadi
 * va buyruqlarni bajaradi. Telefonda doimiy bildirishnoma ko'rinib turadi.
 */
class VoiceService : Service(), RecognitionListener {

    companion object {
        const val ACTION_START = "uz.maqsad.ovoz.START"
        const val ACTION_STOP = "uz.maqsad.ovoz.STOP"
        const val EXTRA_LANG = "lang"
        private const val CHANNEL_ID = "voice"
        private const val NOTIF_ID = 1
        private const val SAMPLE_RATE = 16000.0f
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var actions: Actions

    private var model: Model? = null
    private var loadedLang: String? = null
    private var speech: SpeechService? = null
    private var lang = "uz"

    @Volatile
    private var loading = false

    @Volatile
    private var stopped = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        LibVosk.setLogLevel(LogLevel.WARNINGS)
        actions = Actions(this) { lang }
        actions.onSpeaking = { speaking -> speech?.setPause(speaking) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopAll()
            return START_NOT_STICKY
        }
        stopped = false
        lang = intent?.getStringExtra(EXTRA_LANG) ?: lang
        Bus.lang = lang
        try {
            startForegroundCompat()
        } catch (e: Exception) {
            Bus.setStatus("Fon rejimini boshlab bo'lmadi: ${e.message}")
            stopAll()
            return START_NOT_STICKY
        }
        Bus.setRunning(true)
        startListeningFlow()
        return START_STICKY
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Ovozli boshqaruv", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stopPi = PendingIntent.getService(
            this, 1, Intent(this, VoiceService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        b.setContentTitle("Ovozli boshqaruv eshityapti")
            .setContentText("Buyruq ayting. To'xtatish uchun «To'xtatish» ni bosing.")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(open)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_media_pause), "To'xtatish", stopPi
                ).build()
            )
        val n = b.build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun startListeningFlow() {
        stopSpeech()
        if (model != null && loadedLang == lang) {
            begin()
            return
        }
        if (loading) return
        loading = true
        val requested = lang
        Bus.setStatus("Model tayyorlanmoqda...")
        Thread {
            try {
                val dir = ModelManager.ensure(this, requested) { Bus.setStatus(it) }
                Bus.setStatus("Model xotiraga yuklanmoqda...")
                val m = Model(dir.absolutePath)
                main.post {
                    loading = false
                    if (stopped) {
                        m.close()
                        return@post
                    }
                    model?.close()
                    model = m
                    loadedLang = requested
                    if (lang == requested) begin() else startListeningFlow()
                }
            } catch (e: Exception) {
                main.post { loading = false }
                Bus.setStatus("Xato: ${e.javaClass.simpleName}: ${e.message}")
                main.post { stopAll() }
            }
        }.start()
    }

    private fun begin() {
        try {
            val rec = Recognizer(model, SAMPLE_RATE)
            speech = SpeechService(rec, SAMPLE_RATE).also { it.startListening(this) }
            Bus.setStatus("Eshityapman... gapiring")
        } catch (e: Exception) {
            Bus.setStatus("Eshitishni boshlab bo'lmadi: ${e.message}")
            stopAll()
        }
    }

    private fun stopSpeech() {
        speech?.stop()
        speech?.shutdown()
        speech = null
    }

    private fun stopAll() {
        stopped = true
        stopSpeech()
        Bus.setRunning(false)
        Bus.setStatus("To'xtatildi.")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopSpeech()
        model?.close()
        model = null
        actions.shutdown()
        Bus.setRunning(false)
        super.onDestroy()
    }

    // ---------- Vosk natijalari ----------

    override fun onPartialResult(hypothesis: String?) {
        val t = hypothesis?.let { runCatching { JSONObject(it).optString("partial") }.getOrNull() }
        if (!t.isNullOrBlank()) Bus.setStatus("... $t")
    }

    override fun onResult(hypothesis: String?) {
        val t = hypothesis?.let { runCatching { JSONObject(it).optString("text") }.getOrNull() }
        if (!t.isNullOrBlank()) {
            Bus.addLine("• $t")
            Bus.addLine("    → " + actions.handle(t))
        }
    }

    override fun onFinalResult(hypothesis: String?) {
        val t = hypothesis?.let { runCatching { JSONObject(it).optString("text") }.getOrNull() }
        if (!t.isNullOrBlank()) Bus.addLine("• $t")
    }

    override fun onError(exception: Exception?) {
        Bus.setStatus("Xato: ${exception?.message}")
    }

    override fun onTimeout() {
        Bus.setStatus("Vaqt tugadi.")
    }
}
