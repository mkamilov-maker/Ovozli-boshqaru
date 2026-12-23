package uz.maqsad.ovoz

import java.net.HttpURLConnection
import java.net.URL

/** Oddiy internet so'rovlari (ob-havo, valyuta, namoz vaqtlari). Fon oqimida chaqiriladi. */
object Net {
    fun get(url: String): String? {
        var c: HttpURLConnection? = null
        return try {
            c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 10000
            c.setRequestProperty("User-Agent", "OvozliBoshqaruv/2.2")
            if (c.responseCode != 200) null else c.inputStream.bufferedReader().readText()
        } catch (e: Exception) {
            null
        } finally {
            c?.disconnect()
        }
    }
}
