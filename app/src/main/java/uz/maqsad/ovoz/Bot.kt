package uz.maqsad.ovoz

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Telegram Bot API bilan oddiy aloqa. Faqat fon oqimida chaqiring (tarmoq). */
object Bot {

    private fun call(token: String, method: String, params: Map<String, String>): JSONObject? {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL("https://api.telegram.org/bot$token/$method").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 10000
            conn.readTimeout = 15000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            val body = params.entries.joinToString("&") {
                URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8")
            }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            val txt = stream?.bufferedReader()?.use { it.readText() }
            if (txt == null) null else JSONObject(txt)
        } catch (e: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun ok(o: JSONObject?) = o != null && o.optBoolean("ok", false)

    /** Token to'g'ri bo'lsa botning username'ini qaytaradi. */
    fun getMe(token: String): String? {
        val o = call(token, "getMe", emptyMap())
        return if (ok(o)) o?.optJSONObject("result")?.optString("username") else null
    }

    /** Botga /start yozgan odamlar: (chat id, ism). */
    fun discoverChats(token: String): List<Pair<Long, String>> {
        val o = call(token, "getUpdates", mapOf("limit" to "100", "timeout" to "0"))
        val out = LinkedHashMap<Long, String>()
        if (!ok(o)) return emptyList()
        val arr = o?.optJSONArray("result") ?: return emptyList()
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i)?.optJSONObject("message") ?: continue
            val chat = m.optJSONObject("chat") ?: continue
            if (chat.optString("type") != "private") continue
            val id = chat.optLong("id", 0L)
            if (id == 0L) continue
            val first = chat.optString("first_name")
            val user = chat.optString("username")
            val name = when {
                first.isNotBlank() -> first
                user.isNotBlank() -> "@$user"
                else -> "id $id"
            }
            out[id] = name
        }
        return out.map { it.key to it.value }
    }

    fun sendMessage(token: String, chatId: Long, text: String): Boolean =
        ok(call(token, "sendMessage", mapOf("chat_id" to chatId.toString(), "text" to text)))

    fun sendLocation(token: String, chatId: Long, lat: Double, lon: Double): Boolean =
        ok(
            call(
                token, "sendLocation",
                mapOf("chat_id" to chatId.toString(), "latitude" to lat.toString(), "longitude" to lon.toString())
            )
        )
}
