package uz.maqsad.ovoz

import android.content.Context
import android.content.Intent
import android.os.Build

/** VoiceService'ni boshqarish yordamchisi. */
object Svc {

    fun start(ctx: Context, action: String = VoiceService.ACTION_START): Boolean {
        val i = Intent(ctx, VoiceService::class.java)
            .setAction(action)
            .putExtra(VoiceService.EXTRA_LANG, Bus.lang)
        return try {
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
            true
        } catch (e: Exception) {
            Bus.updateStatus("Boshlab bo'lmadi: ${e.message}")
            false
        }
    }

    fun stop(ctx: Context) {
        ctx.startService(Intent(ctx, VoiceService::class.java).setAction(VoiceService.ACTION_STOP))
    }

    fun restartIfRunning(ctx: Context) {
        if (Bus.running) start(ctx)
    }
}
