package uz.maqsad.ovoz

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.provider.ContactsContract
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Favqulodda yordam sozlamalari: kontaktlar (10 tagacha), Telegram bot, ism, sinov. */
class SosActivity : Activity() {

    private lateinit var content: LinearLayout
    private lateinit var status: TextView
    private lateinit var nameEdit: EditText
    private lateinit var tokenEdit: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        val root = Ui.screen(this, Store.blindMode)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(
            ScrollView(this).apply { addView(content) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )
        setContentView(root)
        build()
    }

    private fun tv(text: String, bold: Boolean = false, size: Float = 14f) =
        Ui.label(this, text, size, if (bold) Ui.TEXT else Ui.MUTED, bold).apply {
            setPadding(0, Ui.dp(this@SosActivity, 12), 0, Ui.dp(this@SosActivity, 4))
        }

    private fun btn(text: String, onClick: () -> Unit) = Ui.button(this, text, Ui.CARD2, Ui.TEXT, 52, onClick)

    private fun build() {
        content.removeAllViews()

        content.addView(tv("Favqulodda yordam", true, 20f))
        content.addView(
            tv(
                "«Yordam» desangiz: 8 soniya ichida «yo'q» demasangiz, kontaktlarga SMS (joylashuv bilan) ketadi, " +
                    "Telegram bot orqali joylashuv yuboriladi, birinchi kontaktga Telegram qo'ng'irog'i boshlanadi. " +
                    "Keyin 5 daqiqada bir marta, 3 marta yangi joylashuv ketadi. «Men xavfsizman» desangiz to'xtaydi."
            )
        )

        // Ism
        content.addView(tv("1. Sizning ismingiz (xabarda ko'rinadi)", true))
        nameEdit = EditText(this).apply {
            setText(Store.myName)
            hint = Tr.t("Masalan: Maqsadbek")
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setTextColor(Ui.TEXT)
            setHintTextColor(Ui.MUTED)
        }
        content.addView(nameEdit)
        content.addView(btn("Ismni saqlash") {
            Store.myName = nameEdit.text.toString()
            setStatus("Ism saqlandi.")
        })

        // Bot
        content.addView(tv("2. Telegram bot", true))
        val hasToken = Store.botToken.isNotBlank()
        content.addView(
            tv(
                if (hasToken) "✓ Bot tokeni saqlangan. Yangi token kiritsangiz, almashadi."
                else "Bot tokenini BotFather bergan. Uni faqat shu yerga kiriting (hech kimga yubormang)."
            )
        )
        tokenEdit = EditText(this).apply {
            hint = Tr.t("Bot tokeni")
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(Ui.TEXT)
            setHintTextColor(Ui.MUTED)
        }
        content.addView(tokenEdit)
        content.addView(btn("Tokenni saqlash va tekshirish") { saveToken() })

        content.addView(
            tv(
                "Xabar oladigan har bir odam botga kirib «Start» ni bosgan bo'lishi kerak. " +
                    "Keyin pastdagi tugmani bosing."
            )
        )
        content.addView(btn("Ulangan odamlarni yangilash") { discover() })

        val chats = Store.botChats()
        content.addView(tv("Telegram'da xabar oladiganlar (${chats.size}/10):", true))
        if (chats.isEmpty()) content.addView(tv("Hozircha hech kim yo'q."))
        for (c in chats) {
            content.addView(row("${c.name}  (id ${c.id})") {
                Store.removeBotChat(c.id)
                build()
            })
        }

        // Kontaktlar
        val contacts = Store.contacts()
        content.addView(tv("3. SMS va qo'ng'iroq kontaktlari (${contacts.size}/10)", true))
        if (contacts.isEmpty()) content.addView(tv("Hozircha hech kim yo'q."))
        contacts.forEachIndexed { i, c ->
            content.addView(row("${if (i == 0) "★ " else ""}${c.name}: ${c.number}") {
                Store.removeContact(i)
                build()
            })
        }
        content.addView(tv("★ birinchi kontaktga Telegram qo'ng'irog'i qilinadi."))
        content.addView(btn("Kontakt qo'shish (${contacts.size}/10)") {
            if (contacts.size >= 10) {
                setStatus("10 ta to'ldi. Avval bittasini o'chiring.")
            } else {
                val i = Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
                try {
                    startActivityForResult(i, 77)
                } catch (e: Exception) {
                    setStatus("Kontaktlar ilovasi ochilmadi.")
                }
            }
        })

        // Sinov
        content.addView(tv("4. Sinov", true))
        content.addView(btn("Sinov xabari (faqat Telegram bot orqali)") { testBot() })

        status = tv("")
        content.addView(status)

        content.addView(btn("Orqaga") { finish() })
    }

    private fun row(text: String, onRemove: () -> Unit): LinearLayout {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        r.addView(
            Ui.label(this, text, 15f, Ui.TEXT),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        r.addView(btn("✕") { onRemove() })
        return r
    }

    private fun setStatus(s: String) {
        runOnUiThread { if (::status.isInitialized) status.text = Tr.t(s) }
    }

    private fun saveToken() {
        val t = tokenEdit.text.toString().trim()
        if (t.length < 20 || !t.contains(":")) {
            setStatus("Token noto'g'ri ko'rinadi (raqamlar:harflar shaklida bo'lishi kerak).")
            return
        }
        setStatus("Tekshirilmoqda...")
        Thread {
            val user = Bot.getMe(t)
            runOnUiThread {
                if (user == null) {
                    setStatus("Token ishlamadi. Internetni va tokenni tekshiring.")
                } else {
                    Store.botToken = t
                    tokenEdit.setText("")
                    build()
                    setStatus("✓ Bot ulandi: @$user")
                }
            }
        }.start()
    }

    private fun discover() {
        val t = Store.botToken
        if (t.isBlank()) {
            setStatus("Avval bot tokenini saqlang.")
            return
        }
        setStatus("Qidirilmoqda...")
        Thread {
            val found = Bot.discoverChats(t)
            runOnUiThread {
                val known = Store.botChats().map { it.id }.toSet()
                if (found.isEmpty()) setStatus("Hech kim topilmadi. Odam botga kirib «Start» bosganini tekshiring.")
                else askAdd(found.filter { it.first !in known }, 0)
            }
        }.start()
    }

    /** Har bir yangi odamni alohida tasdiqlatadi: u joylashuvingizni oladi. */
    private fun askAdd(list: List<Pair<Long, String>>, i: Int) {
        if (i >= list.size) {
            build()
            return
        }
        val (id, name) = list[i]
        android.app.AlertDialog.Builder(this)
            .setTitle(Tr.t("$name SOS ro'yxatiga qo'shilsinmi?"))
            .setMessage(Tr.t("U favqulodda holatda joylashuvingizni oladi."))
            .setCancelable(false)
            .setPositiveButton(Tr.t("Ha")) { _, _ -> Store.addBotChat(id, name); askAdd(list, i + 1) }
            .setNegativeButton(Tr.t("Yo'q")) { _, _ -> askAdd(list, i + 1) }
            .show()
    }

    private fun testBot() {
        val t = Store.botToken
        val chats = Store.botChats()
        if (t.isBlank() || chats.isEmpty()) {
            setStatus("Avval token kiriting va «Ulangan odamlarni yangilash» ni bosing.")
            return
        }
        setStatus("Joylashuv aniqlanmoqda...")
        Locator.current(this, 12000) { loc ->
            Thread {
                var ok = 0
                val who = Store.myName.ifBlank { "Foydalanuvchi" }
                for (c in chats) {
                    if (loc != null) Bot.sendLocation(t, c.id, loc.latitude, loc.longitude)
                    val sent = Bot.sendMessage(
                        t, c.id,
                        "SINOV: bu $who ning Ovozli boshqaruv ilovasidan sinov xabari. " +
                            if (loc != null) "Joylashuv yuqorida." else "Joylashuv aniqlanmadi."
                    )
                    if (sent) ok++
                }
                setStatus("Sinov: $ok/${chats.size} ga yuborildi" + if (loc == null) " (joylashuvsiz)" else "")
            }.start()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 77 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            contentResolver.query(
                uri,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null, null, null
            )?.use { cur ->
                if (cur.moveToFirst()) {
                    val n = cur.getString(0) ?: ""
                    val p = cur.getString(1) ?: ""
                    val ok = Store.addContact(n, p)
                    build()
                    setStatus(if (ok) "Qo'shildi: $n" else "Qo'shib bo'lmadi (raqam noto'g'ri yoki 10 ta to'lgan).")
                }
            }
        } catch (e: Exception) {
            setStatus("Kontaktni o'qib bo'lmadi: ${e.message}")
        }
    }
}
