package uz.maqsad.ovoz

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView

/** Bir martalik sozlash: 5 qadam, har biri ✓ yoki ✗ bilan. */
class SetupActivity : Activity() {

    private lateinit var box: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        val blind = Store.blindMode
        val root = Ui.screen(this, blind)
        val scroll = ScrollView(this)
        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(box)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        render()
    }

    private class Step(val title: String, val why: String, val ok: Boolean, val act: () -> Unit)

    private fun render() {
        box.removeAllViews()
        val steps = listOf(
            Step(
                "Ruxsatlar", "mikrofon, kontakt, qo'ng'iroq, SMS, joylashuv, bildirishnoma",
                Perms.runtimeOk(this)
            ) { requestPermissions(Perms.runtime(), 1) },
            Step(
                "Maxsus imkoniyatlar", "ilovani yopish, ekranni qulflash, ekranni o'qish, tugma bosish",
                Perms.a11yOk()
            ) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            Step(
                "Bildirishnomalarga kirish", "kelgan xabarlarni o'qish, musiqa nomi, qo'ng'iroqni sezish",
                Perms.notifOk(this)
            ) { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
            Step(
                "Boshqa ilovalar ustida", "ilovani fonda ochish",
                Perms.overlayOk(this)
            ) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            },
            Step(
                "Batareya cheklovisiz", "telefon ilovani o'chirib qo'ymasligi uchun",
                Perms.batteryOk(this)
            ) { Perms.openBattery(this) }
        )
        val left = steps.count { !it.ok }

        box.addView(Ui.label(this, "Tayyorlash", 22f, Ui.TEXT, true))
        val head = Ui.card(this).apply {
            background = Ui.shape(if (left == 0) 0xFF16A34A.toInt() else Ui.CARD2, 20, this@SetupActivity)
        }
        head.addView(
            Ui.label(
                this,
                if (left == 0) "✓ Hammasi tayyor! Endi ilovadan bemalol foydalanishingiz mumkin."
                else "Xush kelibsiz! Yana $left ta qadam qoldi. Har birini bosing.",
                18f, Ui.TEXT, true
            )
        )
        box.addView(head)

        for ((i, s) in steps.withIndex()) {
            val card = Ui.card(this)
            card.isClickable = true
            card.setOnClickListener { s.act() }
            card.contentDescription = "${i + 1}. ${Tr.t(s.title)}. " + Tr.t(if (s.ok) "Tayyor." else "Hali sozlanmagan. Bosing.")
            val mark = if (s.ok) "✓" else "✗"
            card.addView(Ui.label(this, "$mark  ${i + 1}. ${Tr.t(s.title)}", 18f, if (s.ok) Ui.GREEN else Ui.TEXT, true))
            card.addView(Ui.label(this, s.why, 14f, Ui.MUTED))
            box.addView(card)
        }

        box.addView(Ui.hint(this, "Agar «Maxsus imkoniyatlar» yoki «Bildirishnomalar» kulrang bo'lsa, quyidagini bosib, «Cheklangan sozlamalarga ruxsat berish» ni yoqing."))
        box.addView(Ui.button(this, "Cheklangan sozlamalar (ilova ma'lumoti)", Ui.CARD2) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })
        box.addView(
            Ui.button(this, "← Orqaga", Ui.BLUE) { finish() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = Ui.dp(this@SetupActivity, 12) }
        )
    }
}
