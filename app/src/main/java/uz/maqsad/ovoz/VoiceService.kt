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
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.os.SystemClock
import android.media.AudioManager
import android.media.ToneGenerator
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener

/**
 * Fon xizmati: ilova yopiq yoki boshqa ilova ochiq bo'lsa ham mikrofonni eshitib turadi
 * va buyruqlarni bajaradi. Telefonda doimiy bildirishnoma ko'rinib turadi.
 */
class VoiceService : Service(), RecognitionListener {

    companion object {
        const val ACTION_START = "uz.maqsad.ovoz.START"
        const val ACTION_STOP = "uz.maqsad.ovoz.STOP"
        const val ACTION_TEACH = "uz.maqsad.ovoz.TEACH"
        const val ACTION_ENROLL = "uz.maqsad.ovoz.ENROLL"
        const val ACTION_SOS = "uz.maqsad.ovoz.SOS"
        const val EXTRA_LANG = "lang"
        private const val CHANNEL_ID = "voice"
        private const val NOTIF_ID = 1
        private const val SAMPLE_RATE = 16000.0f
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var actions: Actions

    private var model: Model? = null
    private var spkModel: org.vosk.SpeakerModel? = null
    private var loadedLang: String? = null
    private var speech: MicLoop? = null
    // Alohida nusxa saqlanmaydi: javoblar doim tanlangan tilda bo'ladi.
    private var lang: String
        get() = Store.lang
        set(v) { Store.lang = v }

    @Volatile
    private var loading = false

    @Volatile
    private var stopped = false

    // Google ovoz tanish dvigateli
    private var gRec: SpeechRecognizer? = null
    private var gPaused = false
    private var gErrors = 0
    private var forceVosk = false
    private val gListen = Runnable { googleListenOnce() }

    // "Jarvis" oynasi
    private var armedUntil = 0L
    private var armPending = false

    // Maxsus holatlar: javob diktovkasi, tasdiq, SOS
    private var dictateCb: ((String) -> Unit)? = null
    private var confirmCb: ((Boolean) -> Unit)? = null
    private var sosRunnable: Runnable? = null
    private var sosUpdateRunnable: Runnable? = null
    private var sosGen = 0
    private var ringingUntil = 0L
    private val specialTimer = Runnable {
        if (dictateCb != null || confirmCb != null) {
            clearSpecial()
            actions.speak(Say.cancelled(lang))
        }
    }

    // Ovoz izini o'rgatish
    private var enrolling = false
    private var pendingEnroll = false
    private var pendingSos = false
    private val enrollVecs = ArrayList<FloatArray>()
    private val enrollTimeout = Runnable { if (enrolling) finishEnroll(false) }

    // O'rgatish rejimi
    private var teaching = false
    private var pendingTeach = false
    private var teachItems: List<Say.TeachItem> = emptyList()
    private var teachPos = 0
    private var teachSamples = 0
    private var teachMisses = 0
    private val teachTimeout = Runnable { onTeachTimeout() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        LibVosk.setLogLevel(LogLevel.WARNINGS)
        Store.init(this)
        if (!NotifService.connected) {
            runCatching {
                android.service.notification.NotificationListenerService.requestRebind(
                    android.content.ComponentName(this, NotifService::class.java)
                )
            }
        }
        actions = Actions(this) { lang }
        Thread { Resolver.extraWords = actions.appWords() }.start()
        NotifService.onIncomingCall = { who ->
            main.post {
                ringingUntil = SystemClock.elapsedRealtime() + 30000
                Bus.addLine("☎ Qo'ng'iroq: $who")
                actions.speak(Say.incoming(lang, who))
            }
        }
        NotifService.onNewMessage = { m ->
            main.post {
                Bus.addLine("✉ ${m.sender}: ${m.text.take(80)}")
                if (Store.autoRead && !teaching && sosRunnable == null) {
                    m.read = true
                    actions.speakMessages(listOf(m))
                }
            }
        }
        actions.confirmAsk = { question, action -> askYesNo(question, action) }
        actions.onSpeaking = { speaking ->
            speakingNow = speaking
            main.removeCallbacks(speakingGuard)
            if (speaking) main.postDelayed(speakingGuard, 60000)
            speech?.setPause(speaking)
            if (gRec != null) {
                gPaused = speaking
                if (speaking) gRec?.cancel() else main.postDelayed(gListen, 500)
            }
            if (!speaking) onSpeechDone()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopAll()
            return START_NOT_STICKY
        }
        stopped = false
        forceVosk = false
        gOnce = false
        clearWake()
        if (intent?.action == ACTION_TEACH) pendingTeach = true
        if (intent?.action == ACTION_SOS) main.postDelayed({ if (!stopped) startSos() }, 800)
        if (intent?.action == ACTION_ENROLL) {
            pendingEnroll = true
            forceVosk = true // ovoz izi faqat Vosk bilan olinadi
        }
        lang = intent?.getStringExtra(EXTRA_LANG) ?: Store.lang
        Bus.lang = lang
        try {
            startForegroundCompat()
        } catch (e: Exception) {
            Bus.updateStatus("Fon rejimini boshlab bo'lmadi: ${e.message}")
            stopAll()
            return START_NOT_STICKY
        }
        Bus.updateRunning(true)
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
        b.setContentTitle(Tr.t("Ovozli boshqaruv eshityapti"))
            .setContentText(Tr.t("Buyruq ayting. To'xtatish uchun «To'xtatish» ni bosing."))
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(open)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_media_pause), Tr.t("To'xtatish"), stopPi
                ).build()
            )
        val n = b.build()
        if (Build.VERSION.SDK_INT >= 29) {
            var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            if (Locator.hasPermission(this)) {
                // Fonda ham joylashuv olish uchun (SOS).
                try {
                    startForeground(NOTIF_ID, n, type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
                    return
                } catch (e: Exception) {
                    // faqat mikrofon turi bilan davom etamiz
                }
            }
            startForeground(NOTIF_ID, n, type)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    /** Google hozir «Klod»dan keyingi buyruq uchun yoqilganmi. */
    private var gOnce = false
    private var saidReady = false
    private var speakingNow = false
    // Ovoz tugagani haqida xabar kelmasa, bir daqiqadan keyin mikrofonni qayta ochamiz.
    private val speakingGuard = Runnable {
        speakingNow = false
        speech?.setPause(false)
        if (gRec != null) {
            gPaused = false
            main.postDelayed(gListen, 300)
        }
    }

    // Baland musiqada Vosk gap tugaganini sezmasligi mumkin: «Klod» 2,5 soniya osilib qolsa, Google'ni yoqamiz.
    private var wakeWaiting = false
    private val wakeTimeout = Runnable {
        wakeWaiting = false
        if (!stopped && guardMode() && !gOnce && !inSpecial()) wakeToGoogle()
    }

    private fun watchWake(partial: String) {
        if (speech == null || wakeWaiting || speakingNow || !guardMode() || gOnce || inSpecial()) return
        if (Resolver.wakeEnd(CommandParser.tokens(partial)) >= 0) {
            wakeWaiting = true
            main.postDelayed(wakeTimeout, 2500)
        }
    }

    private fun clearWake() {
        wakeWaiting = false
        main.removeCallbacks(wakeTimeout)
    }

    /** Navbatchi Vosk: «Klod, keyingi» kabi qisqa buyruqni o'zi bajaradi (musiqa to'xtamaydi). */
    private fun onGuard(freeJson: String, gram: String, free: String) {
        var woke = false
        for (text in listOf(gram, free)) {
            val tk = CommandParser.tokens(text)
            val wi = Resolver.wakeEnd(tk)
            if (wi < 0) continue
            woke = true
            val rest = tk.drop(wi + 1).joinToString(" ")
            if (rest.isBlank() || !Resolver.isClosed(CommandParser.parse(Resolver.resolve(rest)))) continue
            if (!speakerOk(freeJson, rest)) { clearWake(); return }
            clearWake()
            Bus.addLine("• $text")
            runCommand(rest, 1.0)
            // Buyruq davomida yana so'rov kerak bo'lsa (javob, tasdiq, SOS), Google tinglaydi.
            // Faqat diktovka va tasdiqda Google kerak; SOS va o'rgatish Vosk'da qoladi.
            if ((dictateCb != null || confirmCb != null) && !gOnce) {
                gOnce = true
                stopSpeech()
                startGoogle()
            }
            return
        }
        if (woke && speakerOk(freeJson, free.ifBlank { gram })) {
            clearWake()
            wakeToGoogle()
        } else {
            clearWake()
            // Tekshirish uchun: navbatchi nima eshitganini Jurnalga yozamiz.
            val heard = free.ifBlank { gram }
            if (!woke && heard.isNotBlank()) Bus.addLine("· (navbatchi) $heard")
        }
    }

    /** Musiqa buyrug'i: avval Google mikrofonni bo'shatadi, pleer o'ziga kelgach buyruq yuboriladi. */
    private fun isMedia(c: Cmd) =
        c == Cmd.Next || c == Cmd.Prev || c == Cmd.Pause || c == Cmd.Play || c is Cmd.Seek ||
            c == Cmd.SwipeNext || c == Cmd.SwipePrev

    private fun runMedia(cmd: Cmd) {
        val viaGoogle = gRec != null
        if (viaGoogle) {
            gOnce = false
            armedUntil = 0
            stopGoogle()
            if (guardMode()) startListeningFlow()
        }
        main.postDelayed({
            if (stopped) return@postDelayed
            actions.spokeThisTurn = false
            val r = actions.run(cmd)
            Bus.addLine("    → $r")
            // Muvaffaqiyatda jim turamiz (musiqa bo'linmasin), muammo bo'lsa aytamiz.
            if (speakOn() && !actions.spokeThisTurn && (Say.looksFailed(r) || r.length > 40)) {
                actions.speak(Say.reply(lang, r))
            }
            if (viaGoogle && !guardMode()) main.postDelayed({ if (!stopped) startListeningFlow() }, 2000)
        }, if (viaGoogle) 900L else 0L)
    }

    private fun guardMode() = useGoogle() && Store.wakeEnabled

    private fun wakeToGoogle() {
        clearWake()
        gOnce = true
        stopSpeech()
        beep()
        armedUntil = SystemClock.elapsedRealtime() + 8000L
        startGoogle()
    }

    private fun startListeningFlow() {
        stopSpeech()
        stopGoogle()
        // Google + chaqiruv rejimi: Vosk navbatchi (musiqani to'xtatmaydi), Google faqat chaqirilganda.
        if (useGoogle() && (gOnce || !Store.wakeEnabled)) {
            startGoogle()
            return
        }
        if (model != null && loadedLang == lang && (!needSpk() || spkModel != null)) {
            begin()
            return
        }
        if (loading) return
        loading = true
        val requested = lang
        Bus.updateStatus("Model tayyorlanmoqda...")
        Thread {
            try {
                val dir = ModelManager.ensure(this, requested) { Bus.updateStatus(it) }
                Bus.updateStatus("Model xotiraga yuklanmoqda...")
                val m = try {
                    Model(dir.absolutePath)
                } catch (e: Exception) {
                    dir.deleteRecursively() // buzuq model keyingi safar qayta yuklanadi
                    throw e
                }
                var sm: org.vosk.SpeakerModel? = null
                if (needSpk()) {
                    try {
                        Bus.updateStatus("Ovoz izi modeli tayyorlanmoqda...")
                        val sdir = ModelManager.ensure(this, "spk") { Bus.updateStatus(it) }
                        sm = org.vosk.SpeakerModel(sdir.absolutePath)
                    } catch (e: Throwable) {
                        Bus.addLine("— Ovoz izi modeli yuklanmadi: ${e.message}. «Faqat mening ovozim» ishlamaydi —")
                    }
                }
                main.post {
                    loading = false
                    if (stopped) {
                        m.close()
                        sm?.close()
                        return@post
                    }
                    model?.close()
                    model = m
                    if (sm != null) {
                        spkModel?.close()
                        spkModel = sm
                    }
                    loadedLang = requested
                    if (lang == requested) begin() else startListeningFlow()
                }
            } catch (e: Exception) {
                main.post { loading = false }
                Bus.updateStatus("Xato: ${e.javaClass.simpleName}: ${e.message}")
                main.post { stopAll() }
            }
        }.start()
    }

    private fun begin() {
        try {
            val m = model ?: return
            speech = MicLoop(
                m, Resolver.grammarJson(lang), Store.gain,
                onFinal = { fr, g -> main.post { onMicFinal(fr, g) } },
                onPartial = { p ->
                    val t = runCatching { JSONObject(p).optString("partial") }.getOrNull()
                    if (!t.isNullOrBlank()) {
                        Bus.updateStatus("... $t")
                        main.post { watchWake(t) }
                    }
                },
                onFail = { msg ->
                    main.post {
                        Bus.updateStatus(msg)
                        stopAll()
                    }
                },
                spk = if (needSpk()) spkModel else null
            ).also { it.setPause(speakingNow); it.start() }
            Bus.updateStatus(
                if (Store.wakeEnabled) "Eshityapman... avval «${Store.wakeWord}» deng" else "Eshityapman... gapiring"
            )
            afterStart()
        } catch (e: Exception) {
            Bus.updateStatus("Eshitishni boshlab bo'lmadi: ${e.message}")
            stopAll()
        }
    }

    /** Eshitish boshlangach: kutilayotgan ishlar va (ko'r rejimida) tayyorligini aytish. */
    private fun afterStart() {
        if (pendingEnroll) {
            pendingEnroll = false
            startEnroll()
        } else if (pendingTeach) {
            pendingTeach = false
            startTeach()
        } else if (pendingSos) {
            pendingSos = false
            startSos()
        } else if (Store.blindMode && !saidReady) {
            saidReady = true
            actions.speak(Say.ready(lang))
        }
    }

    // ---------- Google ovoz tanish (internet) ----------

    private fun useGoogle() =
        Store.engine == "google" && !forceVosk && SpeechRecognizer.isRecognitionAvailable(this)

    private fun langTag() = when (lang) { "ru" -> "ru-RU"; "tr" -> "tr-TR"; else -> "uz-UZ" }

    private fun startGoogle() {
        try {
            gErrors = 0
            gPaused = speakingNow
            val gSvc = android.content.ComponentName(
                "com.google.android.googlequicksearchbox",
                "com.google.android.voicesearch.serviceapi.GoogleRecognitionService"
            )
            val hasGoogle = runCatching { packageManager.getServiceInfo(gSvc, 0); true }.getOrDefault(false)
            val r = if (hasGoogle) SpeechRecognizer.createSpeechRecognizer(this, gSvc)
            else SpeechRecognizer.createSpeechRecognizer(this)
            Bus.addLine(if (hasGoogle) "— Google ovoz xizmati tanlandi —" else "— Telefonning standart ovoz xizmati ishlatilmoqda —")
            r.setRecognitionListener(googleListener)
            gRec = r
            Bus.updateStatus("Eshityapman (Google)... " + if (Store.wakeEnabled) "avval «${Store.wakeWord}» deng" else "gapiring")
            if (!guardMode() && (pendingTeach || pendingSos || Store.blindMode)) {
                afterStart()
                main.postDelayed(gListen, 300)
            } else {
                main.postDelayed(gListen, 300)
            }
        } catch (e: Exception) {
            Bus.updateStatus("Google dvigateli ishlamadi (${e.message}). Vosk'ga o'tildi.")
            forceVosk = true
            startListeningFlow()
        }
    }

    private fun stopGoogle() {
        main.removeCallbacks(gListen)
        gRec?.let {
            runCatching { it.cancel() }
            runCatching { it.destroy() }
        }
        gRec = null
    }

    private fun googleListenOnce() {
        val r = gRec ?: return
        if (stopped || gPaused) return
        // Buyruq bajarildi yoki vaqt tugadi: yana navbatchi rejimga qaytamiz.
        if (guardMode() && gOnce && !inSpecial() && !armPending && SystemClock.elapsedRealtime() >= armedUntil) {
            gOnce = false
            startListeningFlow()
            return
        }
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag())
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, langTag())
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 700L)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        if (!inSpecial()) {
            // Buyruq so'zlari ustuvor bo'lsin (Android 13+ da ishlaydi, eskisida e'tiborsiz qoladi).
            i.putStringArrayListExtra("android.speech.extra.BIASING_STRINGS", biasWords())
        }
        try {
            r.startListening(i)
        } catch (e: Exception) {
            main.postDelayed(gListen, 1500)
        }
    }

    private fun biasWords(): ArrayList<String> {
        val l = ArrayList<String>()
        l.addAll(
            listOf(
                "keyingi", "oldingi", "to'xta", "davom et", "ovozni oshir", "ovozni pasaytir", "chiroqni yoq",
                "chiroqni o'chir", "bosh ekran", "orqaga", "oxirgi ilovalar", "xabarni o'qi", "javob yoz",
                "qo'ng'iroqni ko'tar", "uz", "qo'ng'iroqni tugat", "ekranda nima bor", "youtubeda qidir",
                "dam olish", "sanab ber", "eslatma yoz", "ob-havo", "namoz vaqtlari", "dollar kursi", "yordam"
            )
        )
        l.addAll(Resolver.extraWords.take(60))
        return l
    }

    private val googleListener = object : android.speech.RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onResults(results: Bundle?) {
            gErrors = 0
            val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val scores = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
            if (!list.isNullOrEmpty()) {
                // Variantlar ichidan buyruq sifatida tushunarlisini tanlaymiz (aniqlikni oshiradi).
                var pick = 0
                if (!inSpecial()) {
                    for (k in list.indices) {
                        val tk = CommandParser.tokens(list[k])
                        val hasWake = Store.wakeEnabled && Resolver.wakeEnd(tk) >= 0
                        val rest = if (hasWake) tk.drop(Resolver.wakeEnd(tk) + 1).joinToString(" ") else list[k]
                        if (hasWake && rest.isBlank()) { pick = k; break }
                        if (CommandParser.parse(Resolver.resolve(rest)) != Cmd.Unknown) { pick = k; break }
                    }
                }
                // Google bahosi ko'pincha bo'sh (0) keladi. Faqat chaqiruvsiz rejimda juda past bahoni to'samiz.
                val raw = scores?.getOrNull(pick)?.toDouble() ?: 1.0
                val noisy = !Store.wakeEnabled && !inSpecial() && raw > 0.0 && raw < 0.15
                val conf = if (noisy) raw else 1.0
                if (list.size > 1 && !inSpecial() && CommandParser.parse(Resolver.resolve(list[pick])) == Cmd.Unknown) {
                    Bus.addLine("  (variantlar: " + list.take(4).joinToString(" | ") + ")")
                }
                handleUtterance(list[pick], conf)
            }
            if (!gPaused) main.postDelayed(gListen, 120)
        }

        override fun onError(error: Int) {
            if (stopped) return
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    gErrors = 0
                    if (!gPaused) main.postDelayed(gListen, 120)
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                    runCatching { gRec?.cancel() }
                    if (!gPaused) main.postDelayed(gListen, 1500)
                }
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    Bus.updateStatus("Mikrofon ruxsati yo'q.")
                }
                else -> {
                    gErrors++
                    if (gErrors >= 3) {
                        Bus.addLine("— Google ishlamadi (internet?). Vosk (internetsiz) rejimiga o'tildi —")
                        forceVosk = true
                        stopGoogle()
                        startListeningFlow()
                    } else if (!gPaused) {
                        main.postDelayed(gListen, 1500)
                    }
                }
            }
        }
    }

    private fun stopSpeech() {
        speech?.stop()
        speech?.shutdown()
        speech = null
    }

    private fun stopAll() {
        stopped = true
        gOnce = false
        saidReady = false
        speakingNow = false
        main.removeCallbacks(speakingGuard)
        clearWake()
        stopSpeech()
        stopGoogle()
        Bus.updateRunning(false)
        Bus.updateStatus("To'xtatildi.")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        clearWake()
        NotifService.onIncomingCall = null
        NotifService.onNewMessage = null
        clearSpecial()
        sosRunnable?.let { main.removeCallbacks(it) }
        sosRunnable = null
        sosGen++
        sosUpdateRunnable?.let { main.removeCallbacks(it) }
        sosUpdateRunnable = null
        main.removeCallbacks(teachTimeout)
        stopSpeech()
        stopGoogle()
        main.removeCallbacks(enrollTimeout)
        model?.close()
        model = null
        spkModel?.close()
        spkModel = null
        actions.shutdown()
        Bus.updateRunning(false)
        super.onDestroy()
    }

    // ---------- Vosk natijalari ----------

    override fun onPartialResult(hypothesis: String?) {
        val t = hypothesis?.let { runCatching { JSONObject(it).optString("partial") }.getOrNull() }
        if (!t.isNullOrBlank()) Bus.updateStatus("... $t")
    }

    override fun onResult(hypothesis: String?) {
        if (hypothesis == null) return
        val o = runCatching { JSONObject(hypothesis) }.getOrNull() ?: return
        val text = o.optString("text")
        if (text.isBlank()) return
        // So'zlarning o'rtacha ishonchliligi (0..1); ma'lumot bo'lmasa 1.
        var conf = 1.0
        val arr = o.optJSONArray("result")
        if (arr != null && arr.length() > 0) {
            var sum = 0.0
            for (i in 0 until arr.length()) sum += arr.getJSONObject(i).optDouble("conf", 1.0)
            conf = sum / arr.length()
        }
        handleUtterance(text, conf)
    }

    override fun onFinalResult(hypothesis: String?) {
        // To'xtatilganda keladigan oxirgi natija: buyruq sifatida bajarilmaydi.
    }

    override fun onError(exception: Exception?) {
        Bus.updateStatus("Xato: ${exception?.message}")
    }

    override fun onTimeout() {
        Bus.updateStatus("Vaqt tugadi.")
    }

    // ---------- Ikki tanuvchi natijasini tanlash ----------

    /** (matn, o'rtacha ishonch) */
    private fun parseResult(json: String?): Pair<String, Double> {
        if (json == null) return "" to 1.0
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return "" to 1.0
        val text = o.optString("text")
        var conf = 1.0
        val arr = o.optJSONArray("result")
        if (arr != null && arr.length() > 0) {
            var sum = 0.0
            for (i in 0 until arr.length()) sum += arr.getJSONObject(i).optDouble("conf", 1.0)
            conf = sum / arr.length()
        }
        return text to conf
    }

    /** Cheklangan tanuvchi natijasiga ishonsa bo'ladimi (faqat aniq yopiq buyruqlar uchun). */
    private fun trustGrammar(gram: String): Boolean {
        if (gram.isBlank() || inSpecial()) return false
        val tk = CommandParser.tokens(gram)
        if (tk.isEmpty()) return false
        val wi = if (Store.wakeEnabled) Resolver.wakeEnd(tk) else -1
        val rest = tk.drop(wi + 1).joinToString(" ")
        if (rest.isBlank()) return wi >= 0
        return Resolver.isClosed(CommandParser.parse(Resolver.resolve(rest)))
    }

    private fun needSpk() =
        (Store.engine == "vosk" || forceVosk) && (Store.speakerOnly || pendingEnroll || enrolling)

    private fun onMicFinal(freeJson: String, gramJson: String?) {
        val (ft, fc) = parseResult(freeJson)
        val (gt, gc) = parseResult(gramJson)
        if (enrolling) {
            if (ft.isNotBlank()) onEnrollSample(freeJson, ft)
            return
        }
        val gtClean = gt.replace("[unk]", " ").trim().replace(Regex("\\s+"), " ")
        if (guardMode() && !gOnce && !inSpecial() && SystemClock.elapsedRealtime() >= ringingUntil) {
            onGuard(freeJson, gtClean, ft)
            return
        }
        if (trustGrammar(gtClean)) {
            if (!speakerOk(freeJson, gtClean)) return
            if (ft.isNotBlank() && ft != gtClean) Bus.addLine("  (erkin: $ft)")
            handleUtterance(gtClean, gc)
        } else if (ft.isNotBlank()) {
            if (!speakerOk(freeJson, ft)) return
            handleUtterance(ft, fc)
        }
    }

    /** "Faqat mening ovozim" yoqilgan bo'lsa, boshqa odam gapini o'tkazmaydi. Favqulodda buyruqlar doim o'tadi. */
    private fun speakerOk(freeJson: String, text: String): Boolean {
        if (!Store.speakerOnly || teaching || sosRunnable != null) return true
        if (spkModel == null) return true
        val print = Store.voicePrint() ?: return true
        val c = CommandParser.parse(Resolver.resolve(text))
        if (c == Cmd.Sos || c == Cmd.Safe || c == Cmd.Answer || c == Cmd.Reject) return true
        val v = Spk.vector(freeJson) ?: return true
        val d = Spk.cosDist(v, print)
        val ds = String.format(java.util.Locale.US, "%.2f", d)
        if (d > Store.spkThreshold) {
            Bus.addLine("· (boshqa ovoz, masofa $ds) $text")
            return false
        }
        Bus.addLine("  (ovoz masofasi $ds)")
        return true
    }

    // ---------- Ovoz izini o'rgatish ----------

    private fun startEnroll() {
        enrolling = true
        enrollVecs.clear()
        armedUntil = 0
        Bus.addLine("— Ovoz izini o'rgatish boshlandi (6 ta uzun gap) —")
        actions.speak(Say.enrollStart(lang))
        main.removeCallbacks(enrollTimeout)
        main.postDelayed(enrollTimeout, 60000)
    }

    private fun onEnrollSample(freeJson: String, text: String) {
        val tk = CommandParser.tokens(text)
        if (Say.isCancel(tk)) {
            finishEnroll(false)
            return
        }
        val v = Spk.vector(freeJson)
        if (v == null || Spk.frames(freeJson) < 100) {
            Bus.addLine("  ✎ qisqa: $text")
            actions.speak(Say.enrollLonger(lang))
            return
        }
        enrollVecs.add(v)
        Bus.addLine("  ✎ ${enrollVecs.size}/6: $text")
        main.removeCallbacks(enrollTimeout)
        main.postDelayed(enrollTimeout, 40000)
        if (enrollVecs.size >= 6) finishEnroll(true) else actions.speak(Say.more(lang))
    }

    private fun finishEnroll(done: Boolean) {
        main.removeCallbacks(enrollTimeout)
        enrolling = false
        if (done && enrollVecs.isNotEmpty()) {
            Store.setVoicePrint(Spk.mean(enrollVecs))
            Store.speakerOnly = true
            Bus.addLine("— Ovoz izi saqlandi. «Faqat mening ovozim» yoqildi —")
            actions.speak(Say.enrollDone(lang))
        } else {
            Bus.addLine("— Ovoz izi saqlanmadi —")
            actions.speak(Say.enrollStopped(lang))
        }
        enrollVecs.clear()
        if (forceVosk && Store.engine == "google") {
            forceVosk = false
            main.postDelayed({ if (!stopped) startListeningFlow() }, 3000)
        }
    }

    // ---------- Jarvis va buyruqlar ----------

    private fun handleUtterance(text: String, conf: Double) {
        val tk = CommandParser.tokens(text)
        if (tk.isEmpty()) return

        // Navbatchi rejim: faqat chaqiruv so'zi (yoki jiringlayotgan qo'ng'iroq buyrug'i) qabul qilinadi.
        if (guardMode() && !gOnce && !inSpecial() && SystemClock.elapsedRealtime() >= ringingUntil) {
            if (Resolver.wakeEnd(tk) >= 0) wakeToGoogle()
            return
        }

        if (teaching) {
            onTeachSample(text, tk)
            return
        }

        // SOS sanog'i: faqat "yo'q" deyilsa bekor qilinadi.
        if (sosRunnable != null) {
            Bus.addLine("• $text")
            if (Say.isNo(tk)) cancelSos()
            return
        }
        dictateCb?.let { cb ->
            clearSpecial()
            Bus.addLine("• $text")
            cb(text)
            return
        }
        confirmCb?.let { cb ->
            clearSpecial()
            Bus.addLine("• $text")
            cb(Say.isYes(tk) && !Say.isNo(tk))
            return
        }
        // Qo'ng'iroq jiringlayotganda "ko'tar/rad et" Jarvis/Oy'siz ham ishlaydi.
        if (SystemClock.elapsedRealtime() < ringingUntil) {
            val c = CommandParser.parse(Resolver.resolve(text))
            if (c == Cmd.Answer || c == Cmd.Reject) {
                ringingUntil = 0
                Bus.addLine("• $text")
                runCommand(text, conf)
                return
            }
        }

        if (!Store.wakeEnabled) {
            Bus.addLine("• $text")
            runCommand(text, conf)
            return
        }

        val now = SystemClock.elapsedRealtime()
        val wi = Resolver.wakeEnd(tk)

        if (now < armedUntil) {
            armedUntil = 0
            Bus.addLine("• $text")
            val rest = if (wi >= 0) tk.drop(wi + 1).joinToString(" ") else text
            if (rest.isBlank()) armWindow() else runCommand(rest, conf)
            return
        }

        if (wi < 0) {
            Bus.addLine("· $text")
            return
        }
        if (conf < Store.minConf) {
            Bus.addLine("· $text (ishonch past)")
            return
        }
        Bus.addLine("• $text")
        val rest = tk.drop(wi + 1).joinToString(" ")
        if (rest.isBlank()) armWindow() else runCommand(rest, conf)
    }

    /** "Eshitaman" deb, keyingi gapni buyruq sifatida kutadi. */
    private fun armWindow() {
        if (speakOn()) {
            armPending = true
            val started = actions.speak(Say.ack(lang))
            if (!started) {
                armPending = false
                armedUntil = SystemClock.elapsedRealtime() + Store.windowSec * 1000L
            } else {
                // Xavfsizlik: ovoz tugash xabari kelmasa ham oyna ochiladi.
                main.postDelayed({
                    if (armPending) {
                        armPending = false
                        armedUntil = SystemClock.elapsedRealtime() + Store.windowSec * 1000L
                    }
                }, 4000)
            }
        } else {
            beep()
            armedUntil = SystemClock.elapsedRealtime() + Store.windowSec * 1000L
        }
    }

    private fun beep() {
        try {
            val tg = ToneGenerator(AudioManager.STREAM_MUSIC, 70)
            tg.startTone(ToneGenerator.TONE_PROP_BEEP, 150)
            main.postDelayed({ tg.release() }, 400)
        } catch (e: Exception) {
            // ovoz signali bo'lmasa ham ishlayveradi
        }
    }

    private fun onSpeechDone() {
        if (armPending) {
            armPending = false
            armedUntil = SystemClock.elapsedRealtime() + Store.windowSec * 1000L
        }
        if (teaching) armTeachTimer()
    }

    private fun runCommand(text: String, conf: Double) {
        val canon = Resolver.resolve(text)
        var cmd = CommandParser.parse(canon)
        if (cmd == Cmd.Unknown && conf >= Store.minConf) {
            // Faqat ilova nomi aytilgan bo'lishi mumkin: «Telegram», «YouTube».
            val tk = CommandParser.tokens(text)
            if (tk.size in 1..3) {
                val app = actions.guessApp(tk.joinToString(" "))
                if (app != null) cmd = Cmd.OpenApp(app)
            }
        }
        if (cmd == Cmd.Unknown || conf < Store.minConf) {
            Bus.addLine("    → tanilmadi")
            if (!Store.wakeEnabled) {
                // Ko'r rejimida: aniq gap tushunilmasa, aytamiz (shovqinda esa jim turamiz).
                if (Store.blindMode && conf >= 0.5 && CommandParser.tokens(text).size >= 2) {
                    actions.speak(Say.again(lang))
                }
                return
            }
            run {
                if (speakOn()) {
                    armPending = true
                    if (!actions.speak(Say.again(lang))) {
                        armPending = false
                        armedUntil = SystemClock.elapsedRealtime() + Store.windowSec * 1000L
                    }
                } else {
                    beep()
                    armedUntil = SystemClock.elapsedRealtime() + Store.windowSec * 1000L
                }
            }
            return
        }
        when (cmd) {
            Cmd.Teach -> {
                Bus.addLine("    → o'rgatish")
                startTeach()
                return
            }
            Cmd.Help -> {
                Bus.addLine("    → buyruqlar ro'yxati")
                actions.speak(Say.help(lang))
                return
            }
            is Cmd.NoteAdd -> {
                Bus.addLine("    → yozuv")
                startNote(cmd.text)
                return
            }
            is Cmd.Compose -> {
                Bus.addLine("    → yangi xabar: ${cmd.name} (${cmd.chan})")
                startCompose(cmd)
                return
            }
            Cmd.Reply -> {
                Bus.addLine("    → javob yozish")
                startReply()
                return
            }
            Cmd.Sos -> {
                Bus.addLine("    → SOS")
                startSos()
                return
            }
            Cmd.Where -> {
                Bus.addLine("    → qayerdaman")
                whereAmI()
                return
            }
            Cmd.Safe -> {
                Bus.addLine("    → men xavfsizman")
                if (sosRunnable != null || sosUpdateRunnable != null) sendSafe()
                else askYesNo("Kontaktlarga «xavfsizman» deb SMS yuboraymi?") { sendSafe() }
                return
            }
            is Cmd.SetSos -> {
                Bus.addLine("    → favqulodda kontakt")
                startSetSos(cmd.name)
                return
            }
            else -> {}
        }
        if (isMedia(cmd)) {
            runMedia(cmd)
            return
        }
        actions.spokeThisTurn = false
        val r = actions.run(cmd)
        Bus.addLine("    → $r")
        if (speakOn() && !actions.spokeThisTurn) actions.speak(Say.reply(lang, r))
        val repeatable = cmd == Cmd.VolUp || cmd == Cmd.VolDown
        if (repeatable && Store.wakeEnabled) {
            // Ketma-ket takrorlash uchun oyna yana ochiq qoladi.
            if (actions.spokeThisTurn) armPending = true
            else armedUntil = SystemClock.elapsedRealtime() + Store.windowSec * 1000L
        }
    }

    // ---------- Javob yozish, tasdiq, SOS ----------

    private fun speakOn() = Store.speakReplies || Store.blindMode

    private fun inSpecial() =
        teaching || enrolling || dictateCb != null || confirmCb != null || sosRunnable != null

    private fun clearSpecial() {
        main.removeCallbacks(specialTimer)
        dictateCb = null
        confirmCb = null
    }

    private fun armSpecialTimer(ms: Long) {
        main.removeCallbacks(specialTimer)
        main.postDelayed(specialTimer, ms)
    }

    /** Oxirgi xabarga ovoz bilan javob: avval matnni aytasiz, keyin "ha" deb tasdiqlaysiz. */
    private fun askYesNo(question: String, action: () -> Unit) {
        Bus.addLine("    → $question")
        confirmCb = { yes ->
            if (yes) action() else actions.speak(Say.cancelled(lang))
        }
        armSpecialTimer(15000)
        actions.speak(Tr.t(question))
    }

    private fun startReply() {
        val m = NotifService.recent.lastOrNull { it.reply != null }
        if (m == null) {
            actions.speak(Say.noReply(lang))
            return
        }
        actions.speak(Say.replyPrompt(lang, m.sender))
        dictateCb = { txt ->
            confirmCb = { yes ->
                if (yes) {
                    val ok = NotifService.sendReply(this, m, txt)
                    Bus.addLine("    → javob: $txt " + if (ok) "(yuborildi)" else "(yuborilmadi)")
                    actions.speak(if (ok) Say.sent(lang) else Say.fail(lang))
                } else {
                    actions.speak(Say.cancelled(lang))
                }
            }
            armSpecialTimer(15000)
            actions.speak(Say.confirmSend(lang, txt))
        }
        armSpecialTimer(25000)
    }

    /** Yozuv: matn aytilgan bo'lsa darhol saqlaydi, bo'lmasa diktovka qiladi. */
    private fun startNote(text: String) {
        if (text.isNotBlank()) {
            Store.addNote(text)
            Bus.addLine("    → yozuv saqlandi: $text")
            actions.speak(Say.saved(lang))
            return
        }
        actions.speak("Ayting, yozib qo'yaman")
        dictateCb = { txt ->
            Store.addNote(txt)
            Bus.addLine("    → yozuv saqlandi: $txt")
            actions.speak(Say.saved(lang))
        }
        armSpecialTimer(20000)
    }

    /** Yangi xabar: kontaktni topadi, matnni diktovka qiladi, tasdiqlatadi va yuboradi. */
    private fun startCompose(c: Cmd.Compose) {
        val hit = actions.findContact(c.name)
        if (hit == null) {
            actions.speak(Say.contactNotFound(lang, c.name))
            return
        }
        val (cname, cnum) = hit
        actions.speak(Say.composePrompt(lang, cname))
        dictateCb = { txt ->
            confirmCb = { yes ->
                if (yes) {
                    actions.composeSend(c.chan, cnum, txt) { ok, msg ->
                        main.post {
                            Bus.addLine("    → $msg")
                            actions.speak(if (ok) Say.sent(lang) else msg)
                        }
                    }
                } else {
                    actions.speak(Say.cancelled(lang))
                }
            }
            armSpecialTimer(15000)
            actions.speak(Say.confirmSend(lang, txt))
        }
        armSpecialTimer(25000)
    }

    /** Ovoz bilan favqulodda kontaktni belgilash: «favqulodda kontakt Ona». */
    private fun startSetSos(name: String) {
        if (name.isBlank()) {
            actions.speak(Say.sosNameAsk(lang))
            return
        }
        val c = actions.findContact(name)
        if (c == null) {
            actions.speak(Say.contactNotFound(lang, name))
            return
        }
        confirmCb = { yes ->
            if (yes) {
                val ok = Store.addContact(c.first, c.second)
                Bus.addLine("    → favqulodda kontakt: ${c.first} " + if (ok) "(saqlandi)" else "(saqlanmadi: 10 ta to'lgan?)")
                actions.speak(if (ok) Say.saved(lang) else Say.fail(lang))
            } else {
                actions.speak(Say.cancelled(lang))
            }
        }
        armSpecialTimer(20000)
        actions.speak(Say.sosConfirm(lang, c.first))
    }

    /** "Yordam!": ~8 soniyada bekor qilinmasa: Telegram qo'ng'iroq, SMS, bot, so'ng 3 marta yangilanish. */
    private fun startSos() {
        if (sosRunnable != null) return
        val contacts = Store.contacts()
        val botOk = Store.botToken.isNotBlank() && Store.botChats().isNotEmpty()
        if (contacts.isEmpty() && !botOk) {
            actions.speak(Say.sosNone(lang))
            return
        }
        val firstName = contacts.firstOrNull()?.name ?: Store.botChats().first().name
        actions.speak(Say.sosStart(lang, firstName))
        val r = Runnable {
            sosRunnable = null
            fireSos()
        }
        sosRunnable = r
        // Ogohlantirish ovozi mikrofonni to'xtatadi, shuning uchun bekor qilish oynasi unga qo'shimcha.
        main.postDelayed(r, 11000)
    }

    private fun sosText(head: String, loc: android.location.Location?): String {
        val sb = StringBuilder(head)
        if (Store.myName.isNotBlank()) sb.append(" (").append(Store.myName).append(")")
        sb.append(". ")
        if (loc != null) {
            val at = java.text.SimpleDateFormat("dd.MM HH:mm", java.util.Locale.US).format(java.util.Date(loc.time))
            sb.append("Aniqlangan vaqt: ").append(at).append(". ")
            sb.append("Joylashuv: ").append(Locator.link(loc))
            if (loc.hasAccuracy()) sb.append(" (taxminan ").append(loc.accuracy.toInt()).append(" m aniqlikda)")
        } else {
            sb.append("Joylashuvni aniqlab bo'lmadi.")
        }
        return sb.toString()
    }

    /** Telegram bot orqali hammaga: joylashuv xaritasi + matn. */
    private fun botSend(loc: android.location.Location?, text: String) {
        val t = Store.botToken
        val chats = Store.botChats()
        if (t.isBlank() || chats.isEmpty()) return
        Thread {
            var ok = 0
            for (c in chats) {
                if (loc != null) Bot.sendLocation(t, c.id, loc.latitude, loc.longitude)
                if (Bot.sendMessage(t, c.id, text)) ok++
            }
            main.post { Bus.addLine("    → Telegram bot: $ok/${chats.size} ga yuborildi") }
        }.start()
    }

    private fun fireSos() {
        sosUpdateRunnable?.let { main.removeCallbacks(it) }
        sosUpdateRunnable = null
        sosGen++
        val gen = sosGen
        val contacts = Store.contacts()
        val first = contacts.firstOrNull()
        if (first != null) {
            val r = actions.telegramCall(first.name, first.number)
            Bus.addLine("    → SOS qo'ng'iroq: $r")
        }
        escalate(1, gen)
        Bus.addLine("    → SOS: joylashuv aniqlanmoqda...")
        Locator.current(this, 12000) { loc ->
            if (gen != sosGen) return@current
            val text = sosText("Yordam kerak!", loc)
            var ok = 0
            for (c in contacts) if (actions.sendSms(c.number, text)) ok++
            if (contacts.isNotEmpty()) Bus.addLine("    → SMS: $ok/${contacts.size} ketdi")
            botSend(loc, text)
            nextSosUpdate(1, gen)
        }
    }

    /**
     * Birinchi kontakt javob bermasa, keyingisiga qo'ng'iroq: 60 soniyadan keyin ham odam gaplashayotgani sezilmasa
     * (qo'ng'iroq tugagan yoki javob berilmagan), keyingi kontaktga oddiy telefon qo'ng'irog'i. Ko'pi bilan 3 ta.
     */
    private fun escalate(idx: Int, gen: Int) {
        val contacts = Store.contacts()
        if (idx >= contacts.size || idx > 2) return
        main.postDelayed({
            if (gen != sosGen) return@postDelayed
            val am = getSystemService(AUDIO_SERVICE) as AudioManager
            if (am.mode == AudioManager.MODE_IN_CALL || am.mode == AudioManager.MODE_IN_COMMUNICATION) {
                Bus.addLine("    → SOS: qo'ng'iroq davom etyapti, keyingi kontaktga o'tilmadi")
                return@postDelayed
            }
            val c = contacts[idx]
            val ok = actions.dialNumber(c.number)
            Bus.addLine("    → SOS: ${c.name} ga qo'ng'iroq " + if (ok) "boshlandi" else "boshlanmadi")
            escalate(idx + 1, gen)
        }, 60000)
    }

    /** 5 daqiqada bir marta, jami 3 marta yangi joylashuv (faqat botga). */
    private fun nextSosUpdate(n: Int, gen: Int) {
        if (Store.botToken.isBlank() || Store.botChats().isEmpty()) return
        val r = Runnable {
            sosUpdateRunnable = null
            if (gen != sosGen) return@Runnable
            Locator.current(this, 12000) { loc ->
                if (gen != sosGen) return@current
                botSend(loc, sosText("Yangilanish $n/3", loc))
                if (n < 3) nextSosUpdate(n + 1, gen)
            }
        }
        sosUpdateRunnable = r
        main.postDelayed(r, 300000)
    }

    /** "Men xavfsizman": yangilanishlar to'xtaydi, hammaga "hammasi yaxshi". */
    private fun sendSafe() {
        val hadSos = sosRunnable != null || sosUpdateRunnable != null
        sosRunnable?.let { main.removeCallbacks(it) }
        sosRunnable = null
        sosUpdateRunnable?.let { main.removeCallbacks(it) }
        sosUpdateRunnable = null
        sosGen++
        val who = if (Store.myName.isNotBlank()) " (${Store.myName})" else ""
        val text = "Hammasi yaxshi$who. Men xavfsizman."
        val contacts = Store.contacts()
        var ok = 0
        if (hadSos || Store.botChats().isNotEmpty() || contacts.isNotEmpty()) {
            for (c in contacts) if (actions.sendSms(c.number, text)) ok++
            botSend(null, text)
        }
        Bus.addLine("    → xavfsiz: SMS $ok/${contacts.size}")
        actions.speak(Say.safeDone(lang))
    }

    /** "Qayerdaman?": joylashuvni aniqlab, manzilni aytadi (manzil uchun internet kerak). */
    private fun whereAmI() {
        actions.speak("Aniqlayman")
        Locator.current(this, 12000) { loc ->
            if (loc == null) {
                actions.speak("Joylashuvni aniqlab bo'lmadi. Joylashuv yoqilganini tekshiring")
                return@current
            }
            Thread {
                val addr: String? = try {
                    val g = android.location.Geocoder(this, java.util.Locale.ENGLISH)
                    @Suppress("DEPRECATION")
                    val a = g.getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull()
                    if (a == null) null else listOfNotNull(a.thoroughfare, a.subThoroughfare, a.subLocality, a.locality)
                        .joinToString(", ")
                } catch (e: Exception) {
                    null
                }
                main.post {
                    val text = if (!addr.isNullOrBlank()) "Siz taxminan shu yerdasiz: $addr"
                    else "Manzilni aytib bo'lmadi (internet kerak). Havola jurnalda"
                    Bus.addLine("    → $text ${Locator.link(loc)}")
                    actions.speak(text)
                }
            }.start()
        }
    }

    private fun cancelSos() {
        sosRunnable?.let { main.removeCallbacks(it) }
        sosRunnable = null
        Bus.addLine("    → SOS bekor qilindi")
        actions.speak(Say.cancelled(lang))
    }

    // ---------- O'rgatish ----------

    private fun startTeach() {
        teachItems = Say.teachItems(lang)
        teachPos = 0
        teachSamples = 0
        teachMisses = 0
        teaching = true
        armedUntil = 0
        Bus.addLine("— O'rgatish boshlandi —")
        speakOrWait(Say.teachStart(lang) + " " + Say.teachPrompt(lang, teachItems[0]))
    }

    private fun speakOrWait(text: String) {
        // Ovoz bo'lmasa, vaqt hisoblagichini darhol boshlaymiz.
        if (!actions.speak(text)) armTeachTimer()
    }

    private fun armTeachTimer() {
        main.removeCallbacks(teachTimeout)
        main.postDelayed(teachTimeout, 9000)
    }

    private fun onTeachTimeout() {
        if (!teaching) return
        teachMisses++
        if (teachMisses >= 2) {
            finishTeach(false)
        } else {
            speakOrWait(Say.teachPrompt(lang, teachItems[teachPos]))
        }
    }

    private fun onTeachSample(text: String, tk: List<String>) {
        main.removeCallbacks(teachTimeout)
        if (Say.isCancel(tk)) {
            finishTeach(false)
            return
        }
        teachMisses = 0
        val item = teachItems[teachPos]
        Bus.addLine("  ✎ $text")
        for (w in text.lowercase().split(Regex("\\s+"))) if (w.isNotBlank()) Store.addRaw(w)
        if (item.wake) {
            val joined = Text.norm(tk.joinToString(""))
            Store.addWake(joined)
        } else {
            Store.addAlias(tk.joinToString(" "), item.canon)
        }
        teachSamples++
        if (teachSamples < 3) {
            speakOrWait(Say.more(lang))
            return
        }
        teachSamples = 0
        teachPos++
        if (teachPos >= teachItems.size) {
            finishTeach(true)
        } else {
            speakOrWait(Say.teachPrompt(lang, teachItems[teachPos]))
        }
    }

    private fun finishTeach(done: Boolean) {
        main.removeCallbacks(teachTimeout)
        teaching = false
        Bus.addLine(if (done) "— O'rgatish tugadi —" else "— O'rgatish to'xtatildi —")
        actions.speak(if (done) Say.teachDone(lang) else Say.teachStopped(lang))
    }
}
