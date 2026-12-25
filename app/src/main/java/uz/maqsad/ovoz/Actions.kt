package uz.maqsad.ovoz

import android.Manifest
import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.location.Location
import android.location.LocationManager
import android.telephony.SmsManager
import android.telecom.TelecomManager
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.KeyEvent
import java.util.Locale

/** Buyruqlarni bajaradi va ekranda ko'rsatish uchun natija matnini qaytaradi. */
class Actions(private val ctx: Context, private val langProvider: () -> String) {

    companion object {
        private val SCROLL_APPS = setOf(
            "com.instagram.android",
            "com.zhiliaoapp.musically",
            "com.ss.android.ugc.trill",
            "com.facebook.katana",
            "com.snapchat.android"
        )
        private const val A11Y_MSG =
            "«Maxsus imkoniyatlar» yoqilmagan: ilovada «2. Maxsus imkoniyatlar» tugmasini bosib yoqing."
    }

    /** Ovoz o'qilayotganda mikrofonni vaqtincha to'xtatish uchun. */
    var onSpeaking: ((Boolean) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    @Volatile
    private var lastId = ""
    private var idCounter = 0

    init {
        tts = TextToSpeech(ctx) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        main.post { onSpeaking?.invoke(true) }
                    }

                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == lastId) main.post { onSpeaking?.invoke(false) }
                    }

                    // Ovoz yarmida to'xtatilsa ham mikrofon «jim» bo'lib qolmasin.
                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        if (utteranceId == lastId) main.post { onSpeaking?.invoke(false) }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        if (utteranceId == lastId) main.post { onSpeaking?.invoke(false) }
                    }
                })
            }
        }
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
    }

    fun handle(text: String): String = run(CommandParser.parse(text))

    /** true bo'lsa, shu buyruq davomida ovozli javob allaqachon aytilgan. */
    var spokeThisTurn = false

    fun run(cmd: Cmd): String {
        return try {
            when (val c = cmd) {
                Cmd.Next -> next()
                Cmd.Prev -> prev()
                Cmd.SwipeNext -> swipe(true)
                Cmd.SwipePrev -> swipe(false)
                Cmd.Pause -> if (gymCancel()) "To'xtatildi" else { pausePlayer(); "Pauza" }
                Cmd.Play -> { player()?.transportControls?.play() ?: mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY); "Davom" }
                Cmd.VolUp -> { volume(AudioManager.ADJUST_RAISE); "Ovoz oshirildi" }
                Cmd.VolDown -> { volume(AudioManager.ADJUST_LOWER); "Ovoz pasaytirildi" }
                Cmd.NowPlaying -> nowPlaying()
                Cmd.TorchOn -> torch(true)
                Cmd.TorchOff -> torch(false)
                Cmd.Home -> if (goHome()) "Bosh ekran" else "Bosh ekranga qaytib bo'lmadi"
                Cmd.Lock -> lockScreen()
                Cmd.CloseAll -> closeAll()
                is Cmd.Timer -> timer(c.seconds)
                is Cmd.OpenApp -> openApp(c.name)
                is Cmd.CloseApp -> closeApp(c.name)
                is Cmd.Call -> call(c)
                Cmd.Time -> timeNow()
                Cmd.Battery -> batteryNow()
                is Cmd.Search -> search(c.kind, c.query)
                Cmd.Back -> global("Orqaga") { it.back() }
                Cmd.Recents -> global("Oxirgi ilovalar") { it.recents() }
                Cmd.Notifs -> global("Bildirishnomalar") { it.notifications() }
                Cmd.QuickSettings -> global("Tezkor sozlamalar") { it.quickSettings() }
                Cmd.Screenshot -> global("Skrinshot olindi") { it.screenshot() }
                is Cmd.Alarm -> alarm(c.hour, c.minute)
                Cmd.Answer -> answerCall()
                Cmd.Reject -> rejectCall()
                Cmd.ReadMsg -> readMessages()
                Cmd.Reply, Cmd.Sos, Cmd.Safe, Cmd.Where, is Cmd.SetSos, is Cmd.Compose -> "—"
                Cmd.Repeat -> repeatLast()
                Cmd.Slower -> setRate(-0.1f)
                Cmd.Faster -> setRate(0.1f)
                Cmd.WakeOn -> setWake(true)
                Cmd.WakeOff -> setWake(false)
                Cmd.ReadScreen -> readScreen()
                is Cmd.ClickText -> clickLabel(c.label)
                is Cmd.Scroll -> {
                    val svc = VoiceAccessibilityService.instance
                    if (svc == null) A11Y_MSG
                    else if (svc.scroll(c.down)) (if (c.down) "Pastga surildi" else "Tepaga surildi")
                    else "Aylantiradigan joy topilmadi"
                }
                is Cmd.Seek -> seek(c.seconds)
                Cmd.DateNow -> dateNow()
                Cmd.Weather -> weather()
                Cmd.Prayer -> prayer()
                is Cmd.Currency -> currency(c.code)
                is Cmd.VolSet -> volSet(c.percent)
                is Cmd.Ringer -> ringer(c.mode)
                is Cmd.Panel -> panel(c.kind)
                is Cmd.NoteAdd -> "—"
                Cmd.NoteRead -> noteRead()
                Cmd.NoteClear -> { Store.clearNotes(); speak("Yozuvlar o'chirildi"); "Yozuvlar o'chirildi" }
                is Cmd.Remind -> remind(c)
                is Cmd.GymRest -> gymRest(c.seconds)
                Cmd.GymStop -> if (gymCancel()) "To'xtatildi" else "Hozir taymer yoki sanoq yo'q"
                is Cmd.GymCount -> gymCount(c.n)
                Cmd.SetAdd -> setBump(1)
                Cmd.SetAsk -> setBump(0)
                Cmd.SetReset -> setBump(-1)
                Cmd.Teach, Cmd.Help -> "—"
                Cmd.Unknown -> "Buyruq tanilmadi"
            }
        } catch (e: Exception) {
            "Xato: ${e.javaClass.simpleName}: ${e.message}"
        }
    }

    // ---------- Yangi xabar yuborish ----------

    /** Telegram/WhatsApp uchun xalqaro raqam (faqat raqamlar). */
    private fun intl(number: String): String {
        val s = number.trim()
        val d = s.filter { it.isDigit() }
        if (s.startsWith("+")) return d
        if (d.length == 9) return "998$d"
        return d
    }

    private fun openIn(uri: Uri, pkgs: List<String>): Boolean {
        for (p in pkgs) {
            if (launch(Intent(Intent.ACTION_VIEW, uri).setPackage(p))) return true
        }
        return false
    }

    /** Matnni tanlangan kanal orqali yuboradi. Natija onDone(muvaffaqiyat, xabar) orqali keladi. */
    fun composeSend(chan: String, number: String, text: String, onDone: (Boolean, String) -> Unit) {
        when (chan) {
            "sms" -> {
                val ok = sendSms(number, text)
                onDone(ok, if (ok) "SMS yuborildi" else "SMS yuborib bo'lmadi (ruxsat yoki SIM kartani tekshiring)")
            }
            "whatsapp" -> {
                val uri = Uri.parse("https://wa.me/${intl(number)}?text=" + Uri.encode(text))
                if (!openIn(uri, listOf("com.whatsapp", "com.whatsapp.w4b"))) {
                    onDone(false, "WhatsApp topilmadi")
                    return
                }
                typeAndSend(text, true, "com.whatsapp", onDone)
            }
            else -> {
                val uri = Uri.parse("tg://resolve?phone=${intl(number)}")
                if (!openIn(uri, listOf("org.telegram.messenger", "org.telegram.messenger.web"))) {
                    onDone(false, "Telegram topilmadi")
                    return
                }
                typeAndSend(text, false, "org.telegram", onDone)
            }
        }
    }

    /** Ochilgan chatda matnni yozib, "yuborish" tugmasini bosadi (bir necha marta urinib). */
    private fun typeAndSend(text: String, preFilled: Boolean, pkg: String, onDone: (Boolean, String) -> Unit) {
        if (VoiceAccessibilityService.instance == null) {
            onDone(false, A11Y_MSG)
            return
        }
        var tries = 0
        var typed = preFilled
        val h = Handler(Looper.getMainLooper())
        val r = object : Runnable {
            override fun run() {
                tries++
                val svc = VoiceAccessibilityService.instance
                // faqat kerakli messenjer ekranda bo'lsa yozamiz
                if (svc != null && VoiceAccessibilityService.currentPkg?.startsWith(pkg) == true) {
                    if (!typed) typed = svc.setInputText(text)
                    if (typed && svc.clickSend()) {
                        onDone(true, "Yuborildi. Telefonda tekshirib ko'ring")
                        return
                    }
                }
                if (tries >= 14) onDone(false, "Chatda matnni yuborib bo'lmadi. Telefon qulfi ochiqmi, kontakt shu ilovada bormi?")
                else h.postDelayed(this, 800)
            }
        }
        h.postDelayed(r, 2500)
    }

    // ---------- Ovozli sozlamalar, ekranni o'qish (ko'zi ko'rmaydiganlar uchun) ----------

    var lastSpoken: String = ""

    private fun repeatLast(): String {
        if (lastSpoken.isBlank()) return "Takrorlaydigan gap yo'q"
        speak(lastSpoken)
        return "Takrorladim"
    }

    private fun setRate(delta: Float): String {
        Store.ttsRate = Math.round((Store.ttsRate + delta) * 10f) / 10f
        val r = String.format(Locale.US, "%.1f", Store.ttsRate)
        speak(if (delta < 0) "Sekinroq gapiraman" else "Tezroq gapiraman")
        return "Gapirish tezligi: $r"
    }

    private fun setWake(on: Boolean): String {
        Store.wakeEnabled = on
        return if (on) "Chaqiruv rejimi yoqildi: avval ${Store.wakeWord} deng" else "Chaqiruv rejimi o'chirildi"
    }

    private fun readScreen(): String {
        val svc = VoiceAccessibilityService.instance ?: return A11Y_MSG
        val t = svc.readScreen()
        if (t.isBlank()) return "Ekranda o'qiydigan matn topilmadi"
        speak(t.take(700))
        return "Ekran: " + t.take(150)
    }

    private fun clickLabel(label: String): String {
        val svc = VoiceAccessibilityService.instance ?: return A11Y_MSG
        return if (svc.clickText(label)) "Bosildi: $label" else "Ekranda «$label» topilmadi"
    }

    // ---------- Telefon boshqaruvi, budilnik ----------

    private fun global(label: String, f: (VoiceAccessibilityService) -> Boolean): String {
        val svc = VoiceAccessibilityService.instance ?: return A11Y_MSG
        return if (f(svc)) label else "Bajarib bo'lmadi"
    }

    private fun remind(c: Cmd.Remind): String {
        val r = alarm(c.hour, c.minute, c.text.ifBlank { "Eslatma" })
        return if (r.startsWith("Budilnik qo'yildi")) "Eslatma qo'yildi: " + r.substringAfter(": ") + " " + c.text else r
    }

    private fun alarm(h: Int, m: Int, msg: String = "Ovozli boshqaruv"): String {
        if (h < 0) return "Soat nechiga? Masalan: «ertalab oltiga budilnik qo'y»."
        val i = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, h)
            .putExtra(AlarmClock.EXTRA_MINUTES, m)
            .putExtra(AlarmClock.EXTRA_MESSAGE, msg)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        return if (launch(i)) String.format(Locale.US, "Budilnik qo'yildi: %02d:%02d", h, m)
        else "Soat ilovasi budilnikni qabul qilmadi."
    }

    // ---------- Qidirish ----------

    private fun launch(i: Intent): Boolean = try {
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: Exception) {
        false
    }

    private fun search(kind: String, q: String): String {
        if (q.isBlank()) return "Nima qidiray? Masalan: «youtubeda Yo'lchi Qori qidir»."
        val enc = Uri.encode(q)
        return when (kind) {
            "youtube" -> {
                val url = Uri.parse("https://www.youtube.com/results?search_query=$enc")
                val ok = launch(Intent(Intent.ACTION_SEARCH).setPackage(YT).putExtra("query", q)) ||
                    launch(Intent(Intent.ACTION_VIEW, url).setPackage(YT)) ||
                    launch(Intent(Intent.ACTION_VIEW, url))
                if (ok) {
                    // Ilova faqat ochilib, qidirmagan bo'lsa: ekrandan o'zimiz qidiramiz.
                    main.postDelayed({ youtubeUiSearch(q) }, 3500)
                    "YouTube'da qidirilmoqda: $q"
                } else "YouTube ochilmadi"
            }
            "maps" -> {
                if (launch(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$enc")))) "Xaritada qidirilmoqda: $q"
                else "Xarita ochilmadi"
            }
            else -> {
                val web = Intent(Intent.ACTION_WEB_SEARCH).putExtra(android.app.SearchManager.QUERY, q)
                if (launch(web) || launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$enc")))) {
                    "Internetdan qidirilmoqda: $q"
                } else "Brauzer ochilmadi"
            }
        }
    }

    // ---------- Qo'ng'iroqni ko'tarish / rad etish ----------

    private val ANSWER_LABELS = listOf(
        "answer", "accept", "javob ber", "kotar", "ответить", "принять", "cevapla", "kabul"
    )
    private val HANGUP_LABELS = listOf(
        "hang up", "hangup", "end call", "decline", "reject", "завершить", "сбросить",
        "отклонить", "tugat", "uzish", "kapat", "reddet", "bitir"
    )
    private val HANGUP_UI = listOf(
        "end call", "hang up", "завершить звонок", "завершить вызов", "завершить", "сбросить",
        "qongiroqni tugatish", "tugatish", "uzish", "aramayi bitir", "kapat"
    )

    private val ANSWER_UI = listOf(
        "answer", "accept", "javob berish", "kotarish", "ответить", "принять", "cevapla"
    )

    /** Suhbat boshlanganmi: faqat shunda «ko'tarildi» deymiz. */
    private fun inCall(): Boolean {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return am.mode == AudioManager.MODE_IN_CALL || am.mode == AudioManager.MODE_IN_COMMUNICATION
    }

    /** Usullarni navbat bilan sinaydi va har safar natijani tekshiradi. */
    private fun answerCall(): String {
        if (inCall()) return "Suhbat allaqachon boshlangan"
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        fun ringing() = am.mode == AudioManager.MODE_RINGTONE
        val steps = listOf<Pair<String, () -> Boolean>>(
            "bildirishnoma" to { NotifService.fireCallAction(ANSWER_LABELS) },
            "tizim" to {
                if (android.os.Build.VERSION.SDK_INT >= 26 &&
                    ctx.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED
                ) {
                    (ctx.getSystemService(Context.TELECOM_SERVICE) as TelecomManager).acceptRingingCall()
                    true
                } else false
            },
            "ekran" to { ringing() && VoiceAccessibilityService.instance?.clickAny(ANSWER_UI, true) == true },
            "garnitura" to { if (ringing()) { mediaKey(KeyEvent.KEYCODE_HEADSETHOOK); true } else false }
        )
        fun attempt(i: Int) {
            if (inCall()) {
                Bus.addLine("    → Qo'ng'iroq ko'tarildi")
                speak(Tr.t("Qo'ng'iroq ko'tarildi"))
                return
            }
            if (i >= steps.size) {
                Bus.addLine("    → Ko'tarib bo'lmadi")
                speak(Tr.t("Ko'tarib bo'lmadi. Qo'lda ko'taring"))
                return
            }
            val sent = try { steps[i].second() } catch (e: Exception) { false }
            Bus.addLine("    usul «${steps[i].first}»: " + if (sent) "yuborildi" else "mavjud emas")
            main.postDelayed({ attempt(i + 1) }, if (sent) 3000L else 0L)
        }
        spokeThisTurn = true
        attempt(0)
        return "Ko'tarishga urinyapman"
    }

    /** Qo'ng'iroqni rad etadi yoki suhbatni uzadi: telefon, Telegram, WhatsApp. */
    private fun rejectCall(): String {
        if (android.os.Build.VERSION.SDK_INT >= 28 &&
            ctx.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED
        ) {
            val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            val ended = try {
                tm.endCall()
            } catch (e: Exception) {
                false
            }
            if (ended) return "Qo'ng'iroq tugatildi"
        }
        if (NotifService.fireCallAction(HANGUP_LABELS)) return "Qo'ng'iroq tugatildi"
        val svc = VoiceAccessibilityService.instance
        if (svc != null && svc.clickAny(HANGUP_UI, true)) return "Qo'ng'iroq tugatildi"
        return "Tugatadigan qo'ng'iroq topilmadi"
    }

    // ---------- Xabarlarni o'qish ----------

    private fun readMessages(): String {
        if (!listenerEnabled()) {
            return "Ruxsat kerak: ilovada «3. Bildirishnomalarga kirish» ni yoqing."
        }
        val unread = NotifService.recent.filter { !it.read }.takeLast(3)
        if (unread.isEmpty()) {
            speak(Say.noMsg(langProvider()))
            return "Yangi xabar yo'q."
        }
        unread.forEach { it.read = true }
        speakMessages(unread)
        return "✉ " + unread.joinToString(" | ") { "${it.sender}: ${it.text}" }.take(200)
    }

    // ---------- Kontakt, SMS, joylashuv (SOS uchun) ----------

    /** (ism, raqam) yoki null. */
    fun findContact(name: String): Pair<String, String>? {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        val h = bestPhone(NameAliases.variants(name)) ?: return null
        return h.name to h.number
    }

    /** Kontaktga Telegram qo'ng'irog'i; bo'lmasa oddiy telefon qo'ng'irog'i. Natija matni qaytadi. */
    fun telegramCall(name: String, number: String): String {
        val r = try {
            callMessenger(
                NameAliases.variants(name), name, "Telegram",
                "vnd.android.cursor.item/vnd.org.telegram.messenger.android.call",
                listOf("org.telegram.messenger", "org.telegram.messenger.web")
            )
        } catch (e: Exception) {
            ""
        }
        if (r.startsWith("Telegram qo'ng'irog'i")) return r
        return if (dialNumber(number)) "Telefon qo'ng'irog'i: $name" else "Qo'ng'iroq boshlanmadi: $name"
    }

    fun dialNumber(number: String): Boolean {
        val canCall = ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        return launch(
            Intent(
                if (canCall) Intent.ACTION_CALL else Intent.ACTION_DIAL,
                Uri.parse("tel:" + Uri.encode(number))
            )
        )
    }

    fun sendSms(number: String, text: String): Boolean {
        if (ctx.checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) return false
        return try {
            @Suppress("DEPRECATION")
            val sm: SmsManager = (if (android.os.Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java)
            else SmsManager.getDefault()) ?: return false
            val parts = sm.divideMessage(text)
            val sent = ArrayList<android.app.PendingIntent>()
            val action = "uz.maqsad.ovoz.SMS_" + System.nanoTime()
            val app = ctx.applicationContext
            val tail = number.takeLast(4)
            val receiver = object : android.content.BroadcastReceiver() {
                var left = parts.size
                var failed = false
                override fun onReceive(c: Context, i: Intent) {
                    if (resultCode != android.app.Activity.RESULT_OK) failed = true
                    if (--left > 0) return
                    Bus.addLine(if (failed) "    → SMS …$tail KETMADI (balans yoki tarmoqni tekshiring)" else "    → SMS …$tail tarmoqqa yuborildi")
                    runCatching { app.unregisterReceiver(this) }
                }
            }
            val filter = android.content.IntentFilter(action)
            if (android.os.Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else app.registerReceiver(receiver, filter)
            for (n in parts.indices) {
                sent.add(
                    android.app.PendingIntent.getBroadcast(
                        app, n, Intent(action).setPackage(app.packageName), android.app.PendingIntent.FLAG_IMMUTABLE
                    )
                )
            }
            sm.sendMultipartTextMessage(number, null, parts, sent, null)
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Oxirgi ma'lum joylashuv havolasi yoki null. */
    fun locationUrl(): String? {
        val fine = ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return null
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        var best: Location? = null
        for (p in lm.getProviders(true)) {
            val l = try {
                lm.getLastKnownLocation(p)
            } catch (e: SecurityException) {
                null
            } ?: continue
            val b = best
            if (b == null || l.time > b.time) best = l
        }
        val b = best ?: return null
        return "https://maps.google.com/?q=${b.latitude},${b.longitude}"
    }

    // ---------- Vaqt, batareya ----------

    private fun timeNow(): String {
        val c = java.util.Calendar.getInstance()
        val hhmm = String.format(Locale.US, "%d:%02d", c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE))
        val r = Say.time(langProvider(), hhmm)
        speak(r)
        return r
    }

    private fun batteryNow(): String {
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as android.os.BatteryManager
        val pct = bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val r = Say.battery(langProvider(), pct)
        speak(r)
        return r
    }

    // ---------- Musiqa, ovoz ----------

    /** Faol pleer (bildirishnomalarga kirish ruxsati bo'lsa), aks holda null. */
    private fun player(): android.media.session.MediaController? = try {
        val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        val all = msm.getActiveSessions(ComponentName(ctx, NotifService::class.java))
        all.firstOrNull { it.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING }
            ?: all.firstOrNull()
    } catch (e: SecurityException) {
        null
    }

    private fun pausePlayer() {
        val p = player()
        if (p != null) p.transportControls.pause() else mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
        // Pleer o'zi qayta davom etib ketsa, yana bir marta to'xtatamiz.
        main.postDelayed({
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (am.isMusicActive) mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
        }, 1500)
    }

    private fun mediaKey(code: Int) {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    private fun volume(dir: Int) {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
    }

    private fun isScrollApp(): Boolean = VoiceAccessibilityService.currentPkg in SCROLL_APPS

    private fun next(): String {
        if (isScrollApp()) return swipe(true)
        youtubeStep(true)?.let { return it }
        player()?.transportControls?.skipToNext() ?: mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
        return "Keyingi"
    }

    private fun prev(): String {
        if (isScrollApp()) return swipe(false)
        youtubeStep(false)?.let { return it }
        player()?.transportControls?.skipToPrevious() ?: mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        return "Orqaga"
    }

    private val YT = "com.google.android.youtube"

    /** YouTube ochiq bo'lsa, "keyingi/oldingi video" tugmasini ekrandan bosadi. Aks holda null. */
    private fun youtubeStep(next: Boolean): String? {
        if (VoiceAccessibilityService.currentPkg != YT) return null
        val svc = VoiceAccessibilityService.instance ?: return null
        val labels = if (next) listOf(
            "next video", "next", "keyingi video", "keyingi", "следующее видео", "следующий", "sonraki video", "sonraki"
        ) else listOf(
            "previous video", "previous", "oldingi video", "oldingi", "предыдущее видео", "предыдущий", "onceki video", "onceki"
        )
        if (svc.clickAny(labels, true)) return if (next) "Keyingi video" else "Oldingi video"
        if (svc.screenContains("shorts")) return swipe(next)
        // Boshqaruv tugmalari yashirin bo'lishi mumkin: videoni bosib ko'rsatamiz, so'ng qayta urinamiz.
        svc.tap(0.5f, 0.17f)
        main.postDelayed({
            val s2 = VoiceAccessibilityService.instance
            if (s2 == null || !s2.clickAny(labels, true)) {
                mediaKey(if (next) KeyEvent.KEYCODE_MEDIA_NEXT else KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            }
        }, 700)
        return if (next) "Keyingi video" else "Oldingi video"
    }

    /** YouTube qidiruvi ochilmagan bo'lsa: qidiruv belgisini bosib, matnni yozib, yuboradi. */
    private fun youtubeUiSearch(q: String) {
        val svc = VoiceAccessibilityService.instance ?: return
        if (VoiceAccessibilityService.currentPkg != YT) return
        val key = q.split(" ").firstOrNull { it.length >= 3 } ?: q
        if (svc.screenContains(key)) return // allaqachon natijalar ochilgan
        if (!svc.clickAny(listOf("search", "qidirish", "qidiruv", "поиск", "arama", "ara"), false)) return
        main.postDelayed({
            val s2 = VoiceAccessibilityService.instance ?: return@postDelayed
            if (!s2.setInputText(q)) return@postDelayed
            main.postDelayed({
                val s3 = VoiceAccessibilityService.instance ?: return@postDelayed
                if (!s3.imeEnter()) s3.clickAny(listOf(q), true)
            }, 800)
        }, 1000)
    }

    /** Oldinga (+) yoki orqaga (-) soniyada o'tkazadi; Int.MIN_VALUE/2 = boshidan. */
    private fun seek(sec: Int): String {
        if (!listenerEnabled()) return "Ruxsat kerak: ilovada «3. Bildirishnomalarga kirish» ni yoqing."
        val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        val sessions = try {
            msm.getActiveSessions(ComponentName(ctx, NotifService::class.java))
        } catch (e: SecurityException) {
            return "Ruxsat yo'q"
        }
        val ctrl = sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: sessions.firstOrNull() ?: return "Hozir hech narsa chalinmayapti."
        val st = ctrl.playbackState
        val tc = ctrl.transportControls
        if (sec == Int.MIN_VALUE / 2) {
            tc.seekTo(0)
            return "Boshidan"
        }
        val canSeek = st != null && (st.actions and PlaybackState.ACTION_SEEK_TO) != 0L
        if (canSeek && st != null) {
            var cur = st.position
            if (st.state == PlaybackState.STATE_PLAYING) {
                cur += ((android.os.SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
            }
            tc.seekTo((cur + sec * 1000L).coerceAtLeast(0L))
        } else {
            if (sec > 0) tc.fastForward() else tc.rewind()
        }
        return if (sec > 0) "$sec soniya oldinga" else "${-sec} soniya orqaga"
    }

    /** next = true: keyingi (barmoq pastdan tepaga), false: oldingi. */
    private fun swipe(next: Boolean): String {
        val svc = VoiceAccessibilityService.instance ?: return A11Y_MSG
        val ok = svc.swipe(next)
        return if (ok) (if (next) "Keyingisi (surildi)" else "Oldingisi (surildi)") else "Surib bo'lmadi"
    }

    private fun listenerEnabled(): Boolean {
        val s = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: ""
        return s.contains(ctx.packageName)
    }

    private fun nowPlaying(): String {
        if (!listenerEnabled()) {
            ctx.startActivity(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return "Ruxsat kerak: ochilgan sozlamada «Ovozli boshqaruv» ni yoqing, keyin qayta so'rang."
        }
        val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        val sessions = try {
            msm.getActiveSessions(ComponentName(ctx, NotifService::class.java))
        } catch (e: SecurityException) {
            return "Ruxsat yo'q: ${e.message}"
        }
        val ctrl = sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: sessions.firstOrNull()
            ?: return "Hozir hech narsa chalinmayapti."
        val md = ctrl.metadata
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE)
        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
        if (title.isNullOrBlank() && artist.isNullOrBlank()) return "Nomi aniqlanmadi (${ctrl.packageName})."
        val line = listOfNotNull(artist?.takeIf { it.isNotBlank() }, title?.takeIf { it.isNotBlank() })
            .joinToString(" — ")
        val say = when (langProvider()) {
            "ru" -> "Сейчас играет: $line"
            "tr" -> "Şu an çalıyor: $line"
            else -> "Hozir chalinayapti: $line"
        }
        speak(say)
        return "♪ $line"
    }

    // ---------- Taymer, chiroq ----------

    private fun timer(seconds: Int): String {
        if (seconds <= 0) return "Taymer: necha daqiqa ekanini ayting (masalan: «ikki daqiqaga taymer qo'y»)."
        val s = seconds.coerceAtMost(86400)
        val i = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, s)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "Ovozli boshqaruv")
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(i)
        } catch (e: Exception) {
            return "Soat ilovasi taymerni qabul qilmadi."
        }
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        val parts = buildList {
            if (h > 0) add(Tr.t("$h soat"))
            if (m > 0) add(Tr.t("$m daqiqa"))
            if (sec > 0) add(Tr.t("$sec soniya"))
        }
        return "Taymer qo'yildi: ${parts.joinToString(" ")}"
    }

    private fun torch(on: Boolean): String {
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return "Chiroq (flesh) topilmadi."
        cm.setTorchMode(id, on)
        return if (on) "Chiroq yoqildi" else "Chiroq o'chirildi"
    }

    // ---------- Bosh ekran, qulf ----------

    private fun goHome(): Boolean {
        val svc = VoiceAccessibilityService.instance
        if (svc != null && svc.home()) return true
        return try {
            ctx.startActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun lockScreen(): String {
        val svc = VoiceAccessibilityService.instance ?: return A11Y_MSG
        return if (svc.lock()) "Ekran qulflandi" else "Qulflab bo'lmadi (Android 9 yoki yangi kerak)"
    }

    // ---------- Ilovalarni topish, ochish, yopish ----------

    /** (paket, nomi) yoki null. */
    private fun findApp(name: String): Pair<String, String>? {
        val pm = ctx.packageManager
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(q, 0)
        val forms = AppAliases.forms(name)

        var bestPkg: String? = null
        var bestLabel = ""
        var bestScore = 0.0
        for (ri in apps) {
            val labelRaw = ri.loadLabel(pm).toString()
            val label = Text.norm(labelRaw)
            if (label.isEmpty()) continue
            for (f in forms) {
                val s = Text.similarity(f, label)
                if (s > bestScore) {
                    bestScore = s
                    bestPkg = ri.activityInfo.packageName
                    bestLabel = labelRaw
                }
            }
        }
        val p = bestPkg
        if (p == null || bestScore < 0.6) return null
        return p to bestLabel
    }

    private fun openApp(name: String): String {
        val m = findApp(name) ?: return "Ilova topilmadi: «$name»"
        val launch = ctx.packageManager.getLaunchIntentForPackage(m.first)
            ?: return "Ochib bo'lmadi: ${m.second}"
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(launch)
        return "Ochildi: ${m.second}"
    }

    private fun closeApp(name: String?): String {
        val pkg: String
        val label: String
        if (name.isNullOrBlank()) {
            pkg = VoiceAccessibilityService.currentPkg
                ?: return "Qaysi ilovani yopish kerak? Masalan: «telegram yop»."
            label = labelOf(pkg)
        } else {
            val m = findApp(name) ?: return "Ilova topilmadi: «$name»"
            pkg = m.first
            label = m.second
        }
        if (pkg == ctx.packageName) return "O'zimni yopmayman."
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            return "Android 14 dan boshlab ilovani yopib bo'lmaydi. Oxirgi ilovalardan o'zingiz yoping"
        }
        val foreground = VoiceAccessibilityService.currentPkg == pkg
        killLater(listOf(pkg), foreground)
        return "Yopildi: $label"
    }

    private fun closeAll(): String {
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            return "Android 14 dan boshlab ilovalarni yopib bo'lmaydi. Oxirgi ilovalardan o'zingiz yoping"
        }
        val pm = ctx.packageManager
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val pkgs = pm.queryIntentActivities(q, 0)
            .filter { (it.activityInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
            .map { it.activityInfo.packageName }
            .filter { it != ctx.packageName }
            .distinct()
        killLater(pkgs, true)
        return "Yopildi: ${pkgs.size} ta ilova (o'zimdan tashqari)"
    }

    private fun labelOf(pkg: String): String = try {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }

    /** Ilova ochiq bo'lsa avval Bosh ekranga chiqadi, so'ng fon jarayonini o'chiradi. */
    private fun killLater(pkgs: List<String>, goHomeFirst: Boolean) {
        if (goHomeFirst) goHome()
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        for (delay in longArrayOf(800L, 2500L)) {
            main.postDelayed({
                pkgs.forEach { runCatching { am.killBackgroundProcesses(it) } }
            }, delay)
        }
    }

    // ---------- Qo'ng'iroq ----------

    private fun scoreName(variants: List<Pair<String, Double>>, contactName: String): Double {
        val cn = Text.norm(contactName)
        if (cn.isEmpty()) return 0.0
        var best = 0.0
        for ((v, w) in variants) best = maxOf(best, w * Text.similarity(v, cn))
        return best
    }

    private class PhoneHit(val score: Double, val name: String, val number: String)

    private fun bestPhone(variants: List<Pair<String, Double>>): PhoneHit? {
        var best: PhoneHit? = null
        ctx.contentResolver.query(
            Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null
        )?.use { cur ->
            val ni = cur.getColumnIndex(Phone.DISPLAY_NAME)
            val pi = cur.getColumnIndex(Phone.NUMBER)
            while (cur.moveToNext()) {
                val n = cur.getString(ni) ?: continue
                val s = scoreName(variants, n)
                if (s > (best?.score ?: 0.0)) best = PhoneHit(s, n, cur.getString(pi) ?: "")
            }
        }
        val b = best
        return if (b != null && b.score >= 0.6 && b.number.isNotBlank()) b else null
    }

    private fun call(c: Cmd.Call): String {
        if (c.name.isBlank()) {
            return "Kimga? Masalan: «Alisherga qo'ng'iroq qil» yoki «onamga telegramdan qo'ng'iroq qil»."
        }
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return "Kontaktlarga ruxsat kerak: ilovada «1. Ruxsatlar» tugmasini bosing."
        }
        val variants = NameAliases.variants(c.name)
        return when (c.chan) {
            Chan.PHONE -> callPhone(variants, c.name)
            Chan.WHATSAPP -> callMessenger(
                variants, c.name, "WhatsApp",
                if (c.video) "vnd.android.cursor.item/vnd.com.whatsapp.video.call"
                else "vnd.android.cursor.item/vnd.com.whatsapp.voip.call",
                listOf("com.whatsapp", "com.whatsapp.w4b")
            )
            Chan.TELEGRAM -> callMessenger(
                variants, c.name, "Telegram",
                "vnd.android.cursor.item/vnd.org.telegram.messenger.android.call",
                listOf("org.telegram.messenger", "org.telegram.messenger.web")
            )
        }
    }

    /** Xizmat beradi: savolni aytadi va «ha» desa amalni bajaradi. */
    var confirmAsk: ((String, () -> Unit) -> Unit)? = null

    private fun callPhone(variants: List<Pair<String, Double>>, spoken: String): String {
        val hit = bestPhone(variants) ?: return "Kontakt topilmadi: «$spoken»"
        val canCall = ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val i = Intent(
            if (canCall) Intent.ACTION_CALL else Intent.ACTION_DIAL,
            Uri.parse("tel:" + Uri.encode(hit.number))
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val done = if (canCall) "Qo'ng'iroq: ${hit.name}" else "Raqam terildi (yashil tugmani bosing): ${hit.name}"
        val hint = if (android.provider.Settings.canDrawOverlays(ctx)) "" else
            ". Ochilmasa, «Boshqa ilovalar ustida» ruxsatini yoqing"
        val ask = confirmAsk
        if (hit.score < 0.95 && canCall && ask != null) {
            spokeThisTurn = true
            ask("${hit.name} ga qo'ng'iroq qilaymi?") { ctx.startActivity(i) }
            return "Tasdiq kutilmoqda: ${hit.name}"
        }
        ctx.startActivity(i)
        return done + hint
    }

    /** WhatsApp / Telegram: kontaktga biriktirilgan "qo'ng'iroq" qatori orqali to'g'ridan-to'g'ri chaqiradi. */
    private fun callMessenger(
        variants: List<Pair<String, Double>>,
        spoken: String,
        appName: String,
        mime: String,
        pkgs: List<String>
    ): String {
        var bestId = -1L
        var bestName = ""
        var bestScore = 0.0
        ctx.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data._ID, ContactsContract.Data.DISPLAY_NAME),
            "${ContactsContract.Data.MIMETYPE}=?",
            arrayOf(mime),
            null
        )?.use { cur ->
            val ii = cur.getColumnIndex(ContactsContract.Data._ID)
            val ni = cur.getColumnIndex(ContactsContract.Data.DISPLAY_NAME)
            while (cur.moveToNext()) {
                val n = cur.getString(ni) ?: continue
                val s = scoreName(variants, n)
                if (s > bestScore) {
                    bestScore = s
                    bestId = cur.getLong(ii)
                    bestName = n
                }
            }
        }

        if (bestId >= 0 && bestScore >= 0.6 && bestScore < 0.95 && confirmAsk != null) {
            val id = bestId
            spokeThisTurn = true
            confirmAsk?.invoke("$bestName ga $appName orqali qo'ng'iroq qilaymi?") {
                for (p in pkgs) {
                    val i = Intent(Intent.ACTION_VIEW)
                        .setDataAndType(Uri.parse("content://com.android.contacts/data/$id"), mime)
                        .setPackage(p)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (runCatching { ctx.startActivity(i) }.isSuccess) break
                }
            }
            return "Tasdiq kutilmoqda: $bestName"
        }

        if (bestId >= 0 && bestScore >= 0.6) {
            for (p in pkgs) {
                val i = Intent(Intent.ACTION_VIEW)
                    .setDataAndType(Uri.parse("content://com.android.contacts/data/$bestId"), mime)
                    .setPackage(p)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    ctx.startActivity(i)
                    return "$appName qo'ng'irog'i: $bestName"
                } catch (e: ActivityNotFoundException) {
                    // keyingi paketni sinaymiz
                }
            }
        }

        // Zaxira: kontakt $appName bilan sinxronlanmagan bo'lsa, chatni ochamiz.
        val hit = bestPhone(variants) ?: return "Kontakt topilmadi: «$spoken»"
        val digits = hit.number.filter { it.isDigit() }
        if (digits.isEmpty()) return "Kontaktda raqam yo'q: ${hit.name}"
        for (p in pkgs) {
            val uri = if (appName == "WhatsApp") Uri.parse("https://wa.me/$digits")
            else Uri.parse("tg://resolve?phone=$digits")
            try {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(p).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return "$appName chati ochildi: ${hit.name}. Qo'ng'iroq tugmasini o'zingiz bosing " +
                    "(kontaktlar $appName bilan sinxronlanmagan)."
            } catch (e: ActivityNotFoundException) {
                // keyingi paketni sinaymiz
            }
        }
        return "$appName topilmadi yoki ochilmadi."
    }

    // ---------- Ovoz darajasi, rejimlar, sozlamalar ----------

    private fun volSet(pct: Int): String {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(max * pct / 100f), AudioManager.FLAG_SHOW_UI)
        return "Ovoz $pct foiz"
    }

    private fun ringer(mode: String): String {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return try {
            when (mode) {
                "vibrate" -> { am.ringerMode = AudioManager.RINGER_MODE_VIBRATE; "Vibratsiya rejimi" }
                "normal" -> { am.ringerMode = AudioManager.RINGER_MODE_NORMAL; "Ovozli rejim" }
                else -> try {
                    am.ringerMode = AudioManager.RINGER_MODE_SILENT
                    "Jim rejim"
                } catch (e: SecurityException) {
                    am.ringerMode = AudioManager.RINGER_MODE_VIBRATE
                    "Jim rejim uchun «Bezovta qilmang» ruxsati kerak. Hozircha vibratsiya rejimi qo'yildi"
                }
            }
        } catch (e: Exception) {
            "Rejimni o'zgartirib bo'lmadi"
        }
    }

    private fun panel(kind: String): String {
        val i = when (kind) {
            "wifi" -> if (android.os.Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
            else Intent(Settings.ACTION_WIFI_SETTINGS)
            "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            else -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
        }
        return if (launch(i)) "Sozlama ochildi" else "Sozlamani ochib bo'lmadi"
    }

    // ---------- Sana, ob-havo, namoz vaqti, valyuta kursi ----------

    private val uzDays = listOf("yakshanba", "dushanba", "seshanba", "chorshanba", "payshanba", "juma", "shanba")
    private val uzMonths = listOf(
        "yanvar", "fevral", "mart", "aprel", "may", "iyun", "iyul", "avgust", "sentabr", "oktabr", "noyabr", "dekabr"
    )

    private fun dateNow(): String {
        val c = java.util.Calendar.getInstance()
        val r = when (langProvider()) {
            "uz" -> "Bugun ${c.get(java.util.Calendar.DAY_OF_MONTH)} ${uzMonths[c.get(java.util.Calendar.MONTH)]}, " +
                uzDays[c.get(java.util.Calendar.DAY_OF_WEEK) - 1]
            else -> java.text.SimpleDateFormat("d MMMM, EEEE", Locale(langProvider())).format(c.time)
        }
        speak(r)
        return r
    }

    /** Oxirgi ma'lum joylashuv; bo'lmasa Urganch. */
    private fun latLon(): Triple<Double, Double, Boolean> {
        val url = locationUrl()
        if (url != null) {
            val p = url.substringAfter("?q=").split(",")
            val la = p.getOrNull(0)?.toDoubleOrNull()
            val lo = p.getOrNull(1)?.toDoubleOrNull()
            if (la != null && lo != null) return Triple(la, lo, true)
        }
        return Triple(41.55, 60.63, false)
    }

    private fun background(label: String, work: () -> String): String {
        Thread {
            val r = try {
                work()
            } catch (e: Exception) {
                "Internetdan ma'lumot olib bo'lmadi"
            }
            main.post {
                Bus.addLine("    → $r")
                speak(r)
            }
        }.start()
        return label
    }

    private fun weatherWord(code: Int): String = when (code) {
        0 -> "ochiq"
        1, 2 -> "asosan ochiq"
        3 -> "bulutli"
        45, 48 -> "tumanli"
        in 51..57 -> "mayda yomg'ir"
        in 61..67 -> "yomg'ir"
        in 71..77 -> "qor"
        in 80..82 -> "jala"
        in 85..86 -> "qor"
        in 95..99 -> "momaqaldiroq"
        else -> "o'zgaruvchan"
    }

    private fun weather(): String {
        val (la, lo, exact) = latLon()
        return background("Ob-havo olinmoqda...") {
            val body = Net.get(
                "https://api.open-meteo.com/v1/forecast?latitude=$la&longitude=$lo" +
                    "&current=temperature_2m,weather_code,wind_speed_10m" +
                    "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
                    "&timezone=auto&forecast_days=1"
            ) ?: return@background "Internet yo'q yoki ob-havo xizmati javob bermadi"
            val j = org.json.JSONObject(body)
            val cur = j.getJSONObject("current")
            val d = j.getJSONObject("daily")
            val t = Math.round(cur.getDouble("temperature_2m")).toInt()
            val hi = Math.round(d.getJSONArray("temperature_2m_max").getDouble(0)).toInt()
            val lw = Math.round(d.getJSONArray("temperature_2m_min").getDouble(0)).toInt()
            val rain = d.getJSONArray("precipitation_probability_max").optInt(0, 0)
            val w = weatherWord(cur.getInt("weather_code"))
            val wind = Math.round(cur.getDouble("wind_speed_10m")).toInt()
            "Hozir $t daraja, $w. Bugun $lw dan $hi gacha. Yog'ingarchilik $rain foiz. Shamol soatiga $wind kilometr." +
                if (exact) "" else " Joylashuv topilmadi, Urganch uchun."
        }
    }

    private fun prayer(): String {
        val (la, lo, exact) = latLon()
        return background("Namoz vaqtlari olinmoqda...") {
            val body = Net.get("https://api.aladhan.com/v1/timings?latitude=$la&longitude=$lo&method=3&school=1")
                ?: return@background "Internet yo'q yoki xizmat javob bermadi"
            val t = org.json.JSONObject(body).getJSONObject("data").getJSONObject("timings")
            val names = listOf("Fajr" to "Bomdod", "Sunrise" to "Quyosh chiqishi", "Dhuhr" to "Peshin",
                "Asr" to "Asr", "Maghrib" to "Shom", "Isha" to "Xufton")
            val now = java.util.Calendar.getInstance()
            val nowMin = now.get(java.util.Calendar.HOUR_OF_DAY) * 60 + now.get(java.util.Calendar.MINUTE)
            val parts = ArrayList<String>()
            var next: String? = null
            for ((k, uz) in names) {
                val hhmm = t.getString(k).take(5)
                val hh = hhmm.substringBefore(":").toInt()
                val mm = hhmm.substringAfter(":").toInt()
                parts.add("${Tr.t(uz)} $hh:${"%02d".format(mm)}")
                if (next == null && hh * 60 + mm > nowMin && k != "Sunrise") next = "${Tr.t(uz)} $hh:${"%02d".format(mm)}"
            }
            parts.joinToString(", ") + "." + (if (next != null) " Keyingisi: $next." else "") +
                if (exact) "" else " Joylashuv topilmadi, Urganch uchun."
        }
    }

    private fun currency(code: String?): String {
        return background("Kurs olinmoqda...") {
            val body = Net.get("https://cbu.uz/uz/arkhiv-kursov-valyut/json/")
                ?: return@background "Internet yo'q yoki Markaziy bank xizmati javob bermadi"
            val arr = org.json.JSONArray(body)
            val want = if (code == null) listOf("USD", "EUR", "RUB") else listOf(code)
            val names = mapOf("USD" to "Dollar", "EUR" to "Yevro", "RUB" to "Rubl")
            val parts = ArrayList<String>()
            for (w in want) {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    if (o.optString("Ccy") == w) {
                        val rate = o.optString("Rate").toDoubleOrNull() ?: continue
                        parts.add("${Tr.t(names[w].orEmpty())} ${Math.round(rate)} ${Tr.t("so'm")}")
                    }
                }
            }
            if (parts.isEmpty()) "Kurs topilmadi" else "Markaziy bank kursi: " + parts.joinToString(", ")
        }
    }

    // ---------- Yozuvlar ----------

    private fun noteRead(): String {
        val n = Store.notes()
        if (n.isEmpty()) {
            speak("Yozuvlar yo'q")
            return "Yozuvlar yo'q"
        }
        val last = n.takeLast(5)
        speakSeq(listOf("Yozuvlar soni ${n.size}") + last, 800)
        return "Yozuvlar: " + last.joinToString(" | ").take(200)
    }

    // ---------- Zal rejimi: dam olish taymeri, sanash, setlar ----------

    private val gymTasks = ArrayList<Runnable>()

    private fun gymAt(ms: Long, f: () -> Unit) {
        val r = Runnable {
            f()
        }
        gymTasks.add(r)
        main.postDelayed(r, ms)
    }

    /** Ishlayotgan taymer/sanoq bo'lsa to'xtatadi va true qaytaradi. */
    fun gymCancel(): Boolean {
        val had = gymTasks.isNotEmpty()
        gymTasks.forEach { main.removeCallbacks(it) }
        gymTasks.clear()
        return had
    }

    private fun uzNum(n: Int): String {
        val ones = listOf("", "bir", "ikki", "uch", "to'rt", "besh", "olti", "yetti", "sakkiz", "to'qqiz")
        val tens = listOf("", "o'n", "yigirma", "o'ttiz", "qirq", "ellik", "oltmish", "yetmish", "sakson", "to'qson")
        if (n == 0) return "nol"
        return (tens[n / 10 % 10] + " " + ones[n % 10]).trim()
    }

    private fun sayNum(n: Int): String = if (langProvider() == "uz") uzNum(n) else n.toString()

    private fun gymRest(sec: Int): String {
        gymCancel()
        val s = sec.coerceIn(5, 900)
        speak(if (s % 60 == 0) "Dam olish ${sayNum(s / 60)} daqiqa" else "Dam olish ${sayNum(s)} soniya")
        if (s > 25) gymAt((s - 10) * 1000L) { speak("O'n soniya qoldi") }
        gymAt(s * 1000L) {
            gymTasks.clear()
            speak("Dam olish tugadi. Keyingi setga tayyorlaning")
        }
        return "Dam olish: $s soniya"
    }

    private fun gymCount(n: Int): String {
        gymCancel()
        val k = n.coerceIn(1, 50)
        val step = 2600L
        for (i in 1..k) {
            gymAt(1500L + (i - 1) * step) { speak(sayNum(i)) }
        }
        gymAt(1500L + k * step) {
            gymTasks.clear()
            speak("Tamom. ${sayNum(k)} ta")
        }
        return "Sanayman: $k ta (to'xtatish uchun «to'xta» deng)"
    }

    /** delta: 1 = yangi set, 0 = hozirgi raqam, -1 = nolga tushirish. */
    private fun setBump(delta: Int): String {
        val r = when {
            delta < 0 -> { Store.setCount = 0; "Setlar nolga tushirildi" }
            delta == 0 -> "Hozir ${sayNum(Store.setCount)}-set"
            else -> { Store.setCount = Store.setCount + 1; "${sayNum(Store.setCount)}-set" }
        }
        speak(r)
        return r
    }

    /** Ilova nomini aytish bilan ochish: nom yetarlicha aniq mos kelsa nomini, aks holda null. */
    fun guessApp(spoken: String): String? {
        val n = Text.norm(spoken)
        if (n.length < 4) return null
        val pm = ctx.packageManager
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val forms = AppAliases.forms(spoken)
        for (ri in pm.queryIntentActivities(q, 0)) {
            val label = Text.norm(ri.loadLabel(pm).toString())
            if (label.length < 3) continue
            for (f in forms) {
                if (f.length >= 4 && Text.similarity(f, label) >= 0.82) return ri.loadLabel(pm).toString()
            }
        }
        return null
    }

    /** Ilovalar nomlaridagi so'zlar (Vosk va Google'ga yordam berish uchun). */
    fun appWords(): Set<String> {
        val out = LinkedHashSet<String>()
        try {
            val pm = ctx.packageManager
            val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            for (ri in pm.queryIntentActivities(q, 0)) {
                for (w in ri.loadLabel(pm).toString().lowercase().split(Regex("[^\\p{L}]+"))) {
                    if (w.length in 3..14) out.add(w)
                }
                if (out.size >= 160) break
            }
        } catch (e: Exception) {
            // ruxsat bo'lmasa bo'sh qoladi
        }
        return out
    }

    // ---------- Ovoz bilan javob ----------

    val canSpeak: Boolean get() = ttsReady

    /** Tilni, ovozni, tezlikni sozlaydi. Matnni o'qiladigan shaklga o'tkazuvchi funksiyani qaytaradi. */
    private fun prep(): ((String) -> String)? {
        val t = tts ?: return null
        if (!ttsReady) return null
        val candidates = when (langProvider()) {
            "ru" -> listOf(Locale("ru", "RU"))
            "tr" -> listOf(Locale("tr", "TR"))
            // Uzbek ovozi bo'lmasa, lotin yozuvini turkcha ovoz yaxshiroq o'qiydi.
            else -> listOf(Locale("uz", "UZ"), Locale("tr", "TR"))
        }
        var ok = false
        for (l in candidates) {
            val r = t.setLanguage(l)
            if (r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED) {
                ok = true
                break
            }
        }
        if (!ok) return null
        val wanted = Store.ttsVoice
        if (wanted.isNotBlank()) {
            try {
                // Saqlangan ovoz faqat tanlangan tilga mos bo'lsa qo'llanadi: aks holda
                // turkcha ovoz ruscha matndagi sonlarni o'zicha («on bir») o'qiydi.
                val fits = candidates.map { it.language }
                t.voices?.firstOrNull { it.name == wanted && it.locale.language in fits }?.let { t.voice = it }
            } catch (e: Exception) {
                // tanlangan ovoz yo'q bo'lsa, avtomatik ovoz qoladi
            }
        }
        t.setSpeechRate(Store.ttsRate)
        t.setPitch(Store.ttsPitch)
        // O'zbekcha ovoz bo'lmasa, turkcha ovoz o'qiydi: matnni turkcha imloga o'tkazamiz.
        val vl = t.voice?.locale?.language
        val turkish = langProvider() == "uz" && (vl == "tr" || vl == "az")
        return { x -> if (turkish) Say.toTurkishReading(x) else x }
    }

    /** Matnni ovozda aytadi. Aytish boshlangan bo'lsa true. */
    fun speak(text: String): Boolean = speakSeq(listOf(text), 0)

    /** Bir nechta gapni ketma-ket aytadi, orasida gapMs millisekund jim turadi. */
    fun speakSeq(items: List<String>, gapMs: Long = 1000): Boolean {
        val t = tts ?: return false
        val conv = prep() ?: return false
        val clean = items.filter { it.isNotBlank() }.map { Tr.t(it) }
        if (clean.isEmpty()) return false
        spokeThisTurn = true
        lastSpoken = clean.joinToString(". ")
        val ids = clean.map { "u" + (++idCounter) }
        lastId = ids.last()
        var ok = true
        clean.forEachIndexed { i, s ->
            val mode = if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            if (i > 0 && gapMs > 0) t.playSilentUtterance(gapMs, TextToSpeech.QUEUE_ADD, "g" + ids[i])
            if (t.speak(conv(s), mode, null, ids[i]) != TextToSpeech.SUCCESS) ok = false
        }
        return ok
    }

    /** Xabarlarni "Ona yozdi" - bir soniya pauza - matn tarzida o'qiydi. */
    fun speakMessages(msgs: List<Msg>) {
        val parts = ArrayList<String>()
        for (m in msgs) {
            parts.add(Say.msgFrom(langProvider(), m.sender))
            parts.add(m.text.take(300))
        }
        speakSeq(parts, 1000)
    }
}
