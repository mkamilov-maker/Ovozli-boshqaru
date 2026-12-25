package uz.maqsad.ovoz

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/** Vosk modellarini bir marta internetdan yuklab, telefonga saqlaydi. */
object ModelManager {

    private val URLS = mapOf(
        "uz" to "https://alphacephei.com/vosk/models/vosk-model-small-uz-0.22.zip",
        "ru" to "https://alphacephei.com/vosk/models/vosk-model-small-ru-0.22.zip",
        "tr" to "https://alphacephei.com/vosk/models/vosk-model-small-tr-0.3.zip",
        "spk" to "https://alphacephei.com/vosk/models/vosk-model-spk-0.4.zip"
    )

    /** Modelni tayyorlaydi (kerak bo'lsa yuklaydi) va papkasini qaytaradi. Orqa oqimda chaqiring. */
    fun ensure(ctx: Context, l: String, progress: (String) -> Unit): File {
        val target = File(ctx.filesDir, "model-$l")
        if (File(target, "ready.ok").exists()) return target
        target.deleteRecursively()

        val zip = File(ctx.cacheDir, "model-$l.zip")
        val conn = URL(URLS.getValue(l)).openConnection() as HttpURLConnection
        conn.connectTimeout = 20000
        conn.readTimeout = 60000
        val total = conn.contentLengthLong
        conn.inputStream.use { input ->
            zip.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                var lastPct = -1
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    if (total > 0) {
                        val pct = (done * 100 / total).toInt()
                        if (pct != lastPct) {
                            lastPct = pct
                            progress("Model yuklanmoqda: $pct%")
                        }
                    }
                }
            }
        }

        if (total > 0 && zip.length() != total) {
            zip.delete()
            throw java.io.IOException("Model to'liq yuklanmadi, qayta urinib ko'ring")
        }
        progress("Model ochilmoqda...")
        val tmp = File(ctx.filesDir, "unpack-$l")
        tmp.deleteRecursively()
        tmp.mkdirs()
        val tmpPath = tmp.canonicalPath + File.separator
        ZipInputStream(zip.inputStream().buffered()).use { zin ->
            var e = zin.nextEntry
            while (e != null) {
                val f = File(tmp, e.name)
                if (!f.canonicalPath.startsWith(tmpPath)) throw SecurityException("zip yo'li noto'g'ri")
                if (e.isDirectory) {
                    f.mkdirs()
                } else {
                    f.parentFile?.mkdirs()
                    f.outputStream().use { zin.copyTo(it) }
                }
                e = zin.nextEntry
            }
        }
        val inner = tmp.listFiles()?.firstOrNull { it.isDirectory }
            ?: throw IllegalStateException("zip ichida model papkasi topilmadi")
        if (!inner.renameTo(target)) throw IllegalStateException("modelni ko'chirib bo'lmadi")
        File(target, "ready.ok").writeText("ok")
        tmp.deleteRecursively()
        zip.delete()
        return target
    }
}
