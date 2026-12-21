package uz.maqsad.ovoz

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean

/** Joylashuvni aniqlash. current() ni faqat asosiy oqimda chaqiring; natija ham asosiy oqimda keladi. */
object Locator {

    fun hasPermission(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun lastKnown(ctx: Context): Location? {
        if (!hasPermission(ctx)) return null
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
        return best
    }

    /** Yangi joylashuv; belgilangan vaqtda topilmasa, oxirgi ma'lumini beradi (yoki null). */
    fun current(ctx: Context, timeoutMs: Long, cb: (Location?) -> Unit) {
        if (!hasPermission(ctx)) {
            cb(null)
            return
        }
        val done = AtomicBoolean(false)
        fun finish(l: Location?) {
            if (done.compareAndSet(false, true)) cb(l ?: lastKnown(ctx))
        }
        Handler(Looper.getMainLooper()).postDelayed({ finish(null) }, timeoutMs)
        if (Build.VERSION.SDK_INT < 30) {
            finish(null)
            return
        }
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        if (providers.isEmpty()) {
            finish(null)
            return
        }
        var pending = providers.size
        for (p in providers) {
            try {
                lm.getCurrentLocation(p, null, ctx.mainExecutor) { loc ->
                    if (loc != null) {
                        finish(loc)
                    } else {
                        pending--
                        if (pending <= 0) finish(null)
                    }
                }
            } catch (e: Exception) {
                pending--
                if (pending <= 0) finish(null)
            }
        }
    }

    fun link(l: Location) = "https://maps.google.com/?q=${l.latitude},${l.longitude}"
}
