package uz.maqsad.ovoz

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Bosh ekran: tilni tanlash, ishga tushirish/to'xtatish va bir martalik ruxsatlarni sozlash.
 * Eshitish va buyruqlarni bajarish VoiceService (fon xizmati) ichida bo'ladi.
 */
class MainActivity : Activity() {

    private val langNames = mapOf("uz" to "O'zbekcha", "ru" to "Русский", "tr" to "Türkçe")
    private val langOrder = listOf("uz", "ru", "tr")

    private lateinit var langBtn: Button
    private lateinit var mainBtn: Button
    private lateinit var permBtn: Button
    private lateinit var a11yBtn: Button
    private lateinit var notifBtn: Button
    private lateinit var overlayBtn: Button
    private lateinit var batteryBtn: Button
    private lateinit var engineBtn: Button
    private lateinit var wakeBtn: Button
    private lateinit var speakBtn: Button
    private lateinit var teachBtn: Button
    private lateinit var clearBtn: Button
    private lateinit var autoReadBtn: Button
    private lateinit var gainBtn: Button
    private lateinit var rateBtn: Button
    private lateinit var pitchBtn: Button
    private lateinit var sosBtn: Button
    private lateinit var voiceSetBtn: Button
    private lateinit var statusText: TextView
    private lateinit var logText: TextView
    private lateinit var scroll: ScrollView

    private var pendingStart = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun mkButton(text: String, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        setOnClickListener { onClick() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(28), dp(16), dp(12))
        }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        content.addView(TextView(this).apply {
            text = "Ovozli boshqaruv"
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
        })

        langBtn = mkButton("") { cycleLang() }
        content.addView(langBtn)

        mainBtn = mkButton("") { onMainButton() }
        mainBtn.textSize = 18f
        content.addView(
            mainBtn,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(68)).apply { topMargin = dp(8) }
        )

        statusText = TextView(this).apply {
            textSize = 14f
            setPadding(0, dp(8), 0, dp(8))
        }
        content.addView(statusText)

        logText = TextView(this).apply {
            textSize = 15f
            setPadding(0, 0, 0, dp(4))
        }
        content.addView(logText)
        content.addView(mkButton("Jurnalni ochish (eshitilganlar, xabarlar, xatolar)") {
            startActivity(Intent(this@MainActivity, LogActivity::class.java))
        })

        engineBtn = mkButton("") {
            Store.engine = if (Store.engine == "google") "vosk" else "google"
            if (Bus.running) startVoice()
            render()
        }
        wakeBtn = mkButton("") {
            Store.wakeEnabled = !Store.wakeEnabled
            if (Bus.running) startVoice()
            render()
        }
        speakBtn = mkButton("") {
            Store.speakReplies = !Store.speakReplies
            render()
        }
        teachBtn = mkButton("") { startTeaching() }
        clearBtn = mkButton("") {
            Store.clearLearned()
            render()
        }
        autoReadBtn = mkButton("") {
            Store.autoRead = !Store.autoRead
            render()
        }
        rateBtn = mkButton("") {
            val r = listOf(0.8f, 0.9f, 1.0f, 1.1f, 1.2f)
            val i = r.indexOfFirst { Math.abs(it - Store.ttsRate) < 0.03f }
            Store.ttsRate = r[(i + 1) % r.size]
            render()
        }
        pitchBtn = mkButton("") {
            val p = listOf(0.9f, 1.0f, 1.1f)
            val i = p.indexOfFirst { Math.abs(it - Store.ttsPitch) < 0.03f }
            Store.ttsPitch = p[(i + 1) % p.size]
            render()
        }
        gainBtn = mkButton("") {
            Store.gain = if (Store.gain >= 4f) 1f else Store.gain + 1f
            if (Bus.running) startVoice()
            render()
        }
        sosBtn = mkButton("") {
            startActivity(Intent(this, SosActivity::class.java))
        }
        voiceSetBtn = mkButton("Ovoz sozlamalari: chaqiruv so'zi (Oy/Klod), javob ovozi, faqat mening ovozim") {
            startActivity(Intent(this, VoiceSettingsActivity::class.java))
        }
        for (b in listOf(engineBtn, gainBtn, wakeBtn, speakBtn, rateBtn, pitchBtn, autoReadBtn, voiceSetBtn, sosBtn, teachBtn, clearBtn)) content.addView(b)

        content.addView(TextView(this).apply {
            text = "Bir martalik sozlash (hammasi ✓ bo'lsa tayyor):"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
        })

        permBtn = mkButton("") { requestPermissions(runtimePerms(), 1) }
        a11yBtn = mkButton("") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        notifBtn = mkButton("") { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        overlayBtn = mkButton("") {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        }
        batteryBtn = mkButton("") { openBatterySettings() }
        for (b in listOf(permBtn, a11yBtn, notifBtn, overlayBtn, batteryBtn)) content.addView(b)

        content.addView(mkButton("Sozlama kulrang bo'lsa: «Cheklangan sozlamalar»ni yoqish") {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            )
        })

        scroll = ScrollView(this).apply { addView(content) }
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

    // ---------- Ruxsatlar ----------

    private fun runtimePerms(): Array<String> {
        val l = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.CALL_PHONE
        )
        if (Build.VERSION.SDK_INT >= 26) l.add(Manifest.permission.ANSWER_PHONE_CALLS)
        l.add(Manifest.permission.SEND_SMS)
        l.add(Manifest.permission.ACCESS_FINE_LOCATION)
        l.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) l.add(Manifest.permission.POST_NOTIFICATIONS)
        return l.toTypedArray()
    }

    private fun permsOk() = runtimePerms().all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun micOk() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun notifListenerOk(): Boolean {
        val s = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: ""
        return s.contains(packageName)
    }

    private fun batteryOk(): Boolean {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun openBatterySettings() {
        try {
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
            )
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (pendingStart && micOk()) startVoice()
        pendingStart = false
        render()
    }

    // ---------- Boshqaruv ----------

    private fun cycleLang() {
        val next = langOrder[(langOrder.indexOf(Bus.lang) + 1) % langOrder.size]
        Bus.lang = next
        if (Bus.running) startVoice()
        render()
    }

    private fun onMainButton() {
        if (Bus.running) {
            startService(Intent(this, VoiceService::class.java).setAction(VoiceService.ACTION_STOP))
            return
        }
        if (!micOk()) {
            pendingStart = true
            requestPermissions(runtimePerms(), 1)
            return
        }
        startVoice()
    }

    private fun startVoice() {
        val i = Intent(this, VoiceService::class.java)
            .setAction(VoiceService.ACTION_START)
            .putExtra(VoiceService.EXTRA_LANG, Bus.lang)
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
        } catch (e: Exception) {
            Bus.updateStatus("Boshlab bo'lmadi: ${e.message}")
        }
    }

    private fun startTeaching() {
        if (!micOk()) {
            requestPermissions(runtimePerms(), 1)
            return
        }
        val i = Intent(this, VoiceService::class.java)
            .setAction(VoiceService.ACTION_TEACH)
            .putExtra(VoiceService.EXTRA_LANG, Bus.lang)
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
        } catch (e: Exception) {
            Bus.updateStatus("Boshlab bo'lmadi: ${e.message}")
        }
    }

    private fun mark(ok: Boolean) = if (ok) "✓ " else "✗ "

    private fun render() {
        langBtn.text = "Til: ${langNames[Bus.lang]}  (almashtirish)"
        mainBtn.text = if (Bus.running) "To'xtatish" else "Ishga tushirish"
        rateBtn.text = "Ovoz tezligi: ${"%.1f".format(Store.ttsRate)}x (bosib o'zgartiring)"
        pitchBtn.text = "Ovoz toni: ${"%.1f".format(Store.ttsPitch)} (bosib o'zgartiring)"
        gainBtn.text = "Mikrofon kuchaytirish (Vosk): ${Store.gain.toInt()}x  (past ovoz bo'lsa oshiring)"
        autoReadBtn.text = "Kelgan xabarlarni o'zi o'qib bersin: " + if (Store.autoRead) "HA" else "yo'q"
        sosBtn.text = "Favqulodda yordam sozlamalari: ${Store.contacts().size} kontakt, " +
            "${Store.botChats().size} Telegram"
        engineBtn.text = "Eshitish dvigateli: " +
            if (Store.engine == "google") "GOOGLE (internet, aniqroq)" else "VOSK (internetsiz)"
        wakeBtn.text = "Chaqiruv («${Store.wakeWord}») rejimi: " + if (Store.wakeEnabled) "YOQILGAN (avval «${Store.wakeWord}» deng)" else "o'chirilgan (hamma gap buyruq)"
        speakBtn.text = "Javoblarni ovozda aytish: " + if (Store.speakReplies) "HA" else "yo'q (faqat signal)"
        teachBtn.text = "O'rgatish: «${Store.wakeWord}» va buyruqlarni o'z talaffuzimga"
        clearBtn.text = "O'rgatilganlarni tozalash (${Store.learnedCount()} ta)"
        permBtn.text = mark(permsOk()) + "1. Ruxsatlar: mikrofon, kontakt, qo'ng'iroq, SMS, joylashuv"
        a11yBtn.text = mark(VoiceAccessibilityService.instance != null) +
            "2. Maxsus imkoniyatlar (yopish, reels, qulf)"
        notifBtn.text = mark(notifListenerOk()) + "3. Bildirishnomalarga kirish (musiqa nomi)"
        overlayBtn.text = mark(Settings.canDrawOverlays(this)) + "4. Boshqa ilovalar ustida (fonda ochish)"
        batteryBtn.text = mark(batteryOk()) + "5. Batareya cheklovisiz ishlash"
        statusText.text = Bus.status
        logText.text = Bus.lines.takeLast(3).joinToString("\n")
    }
}
