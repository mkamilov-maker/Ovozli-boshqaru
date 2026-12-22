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

    init {
        tts = TextToSpeech(ctx) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        main.post { onSpeaking?.invoke(true) }
                    }

                    override fun onDone(utteranceId: String?) {
                        main.post { onSpeaking?.invoke(false) }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        main.post { onSpeaking?.invoke(false) }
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
                Cmd.Pause -> { mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE); "Pauza" }
                Cmd.Play -> { mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY); "Davom" }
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
                typeAndSend(text, true, onDone)
            }
            else -> {
                val uri = Uri.parse("tg://resolve?phone=${intl(number)}")
                if (!openIn(uri, listOf("org.telegram.messenger", "org.telegram.messenger.web"))) {
                    onDone(false, "Telegram topilmadi")
                    return
                }
                typeAndSend(text, false, onDone)
            }
        }
    }

    /** Ochilgan chatda matnni yozib, "yuborish" tugmasini bosadi (bir necha marta urinib). */
    private fun typeAndSend(text: String, preFilled: Boolean, onDone: (Boolean, String) -> Unit) {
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
                if (svc != null) {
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

    private fun alarm(h: Int, m: Int): String {
        if (h < 0) return "Soat nechiga? Masalan: «ertalab oltiga budilnik qo'y»."
        val i = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, h)
            .putExtra(AlarmClock.EXTRA_MINUTES, m)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "Ovozli boshqaruv")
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
                val ok = launch(Intent(Intent.ACTION_VIEW, url).setPackage("com.google.android.youtube")) ||
                    launch(Intent(Intent.ACTION_SEARCH).setPackage("com.google.android.youtube").putExtra("query", q)) ||
                    launch(Intent(Intent.ACTION_VIEW, url))
                if (ok) "YouTube'da qidirilmoqda: $q" else "YouTube ochilmadi"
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

    private fun answerCall(): String {
        if (android.os.Build.VERSION.SDK_INT < 26) return "Bu Android versiyasida ovoz bilan ko'tarib bo'lmaydi"
        if (ctx.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) {
            return "Ruxsat kerak: ilovada «1. Ruxsatlar» tugmasini bosing."
        }
        val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        tm.acceptRingingCall()
        return "Qo'ng'iroq ko'tarildi"
    }

    private fun rejectCall(): String {
        if (android.os.Build.VERSION.SDK_INT < 28) return "Bu Android versiyasida ovoz bilan rad etib bo'lmaydi"
        if (ctx.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) {
            return "Ruxsat kerak: ilovada «1. Ruxsatlar» tugmasini bosing."
        }
        val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        return if (tm.endCall()) "Qo'ng'iroq tugatildi" else "Tugatadigan qo'ng'iroq topilmadi"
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
        val say = unread.joinToString(". ") { "${it.sender}: ${it.text}" }.take(400)
        unread.forEach { it.read = true }
        speak(say)
        return "✉ " + say.take(200)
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
            sm.sendMultipartTextMessage(number, null, sm.divideMessage(text), null, null)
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
        mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
        return "Keyingi"
    }

    private fun prev(): String {
        if (isScrollApp()) return swipe(false)
        mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        return "Orqaga"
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
            if (h > 0) add("$h soat")
            if (m > 0) add("$m daqiqa")
            if (sec > 0) add("$sec soniya")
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
        val foreground = VoiceAccessibilityService.currentPkg == pkg
        killLater(listOf(pkg), foreground)
        return "Yopildi: $label"
    }

    private fun closeAll(): String {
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

    private fun callPhone(variants: List<Pair<String, Double>>, spoken: String): String {
        val hit = bestPhone(variants) ?: return "Kontakt topilmadi: «$spoken»"
        val canCall = ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val i = Intent(
            if (canCall) Intent.ACTION_CALL else Intent.ACTION_DIAL,
            Uri.parse("tel:" + Uri.encode(hit.number))
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        return if (canCall) "Qo'ng'iroq: ${hit.name}" else "Raqam terildi (yashil tugmani bosing): ${hit.name}"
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

    // ---------- Ovoz bilan javob ----------

    val canSpeak: Boolean get() = ttsReady

    /** Matnni ovozda aytadi. Aytish boshlangan bo'lsa true. */
    fun speak(text: String): Boolean {
        val t = tts ?: return false
        if (!ttsReady) return false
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
        if (!ok) return false
        val wanted = Store.ttsVoice
        if (wanted.isNotBlank()) {
            try {
                t.voices?.firstOrNull { it.name == wanted }?.let { t.voice = it }
            } catch (e: Exception) {
                // tanlangan ovoz yo'q bo'lsa, avtomatik ovoz qoladi
            }
        }
        t.setSpeechRate(Store.ttsRate)
        t.setPitch(Store.ttsPitch)
        // O'zbekcha ovoz bo'lmasa, turkcha ovoz o'qiydi: matnni turkcha imloga o'tkazamiz.
        val vl = t.voice?.locale?.language
        val reading = if (langProvider() == "uz" && (vl == "tr" || vl == "az")) {
            Say.toTurkishReading(text)
        } else text
        spokeThisTurn = true
        lastSpoken = text
        return t.speak(reading, TextToSpeech.QUEUE_FLUSH, null, "u1") == TextToSpeech.SUCCESS
    }
}
