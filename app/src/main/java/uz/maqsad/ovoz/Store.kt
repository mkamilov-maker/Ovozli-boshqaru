package uz.maqsad.ovoz

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Sozlamalar va o'rgatilgan so'zlar (telefon xotirasida saqlanadi).
 * - wake: "Jarvis" so'zini model qanday eshitishi (siz o'rgatgan variantlar)
 * - aliases: model eshitgan ibora -> to'g'ri buyruq (masalan "keyinchi" -> "keyingi")
 */
object Store {
    private var sp: SharedPreferences? = null
    private var wakeLearned: MutableSet<String>? = null
    private var aliasMap: MutableMap<String, String>? = null

    /** Standart variantlar (Text.norm shaklida). */
    private val defaultWake = setOf(
        "oy", "hoy", "oyy", "jarvis", "djarvis", "jarvic", "charvis", "jarvi", "carvis",
        "xarvis", "jarviz", "garvis", "yarvis", "jarvus", "jarvas",
        "klod", "klot", "claude", "cloud", "clou", "ciloud", "cloude", "klaud", "kloud", "klad", "klaut", "clod", "glod", "kold"
    )

    fun init(ctx: Context) {
        if (sp == null) sp = ctx.applicationContext.getSharedPreferences("ovoz", Context.MODE_PRIVATE)
    }

    // ---------- Oddiy sozlamalar ----------

    var lang: String
        get() = sp?.getString("lang", "uz") ?: "uz"
        set(v) { sp?.edit()?.putString("lang", v)?.apply() }

    var wakeEnabled: Boolean
        get() = sp?.getBoolean("wake", false) ?: false
        set(v) { sp?.edit()?.putBoolean("wake", v)?.apply() }

    var speakReplies: Boolean
        get() = sp?.getBoolean("speak", true) ?: true
        set(v) { sp?.edit()?.putBoolean("speak", v)?.apply() }

    /** "vosk" (internetsiz) yoki "google" (internet kerak, aniqroq, sheva uchun yaxshi). */
    var engine: String
        get() = sp?.getString("engine", "vosk") ?: "vosk"
        set(v) { sp?.edit()?.putString("engine", v)?.apply() }

    /** Dasturiy mikrofon kuchaytirish (past ovoz uchun): 1, 2, 3 yoki 4 marta. */
    var gain: Float
        get() = sp?.getFloat("gain", 1f) ?: 1f
        set(v) { sp?.edit()?.putFloat("gain", v.coerceIn(1f, 4f))?.apply() }

    /** Avtomatik kuchaytirish (AGC): shovqinni ham kuchaytirishi mumkin, shuning uchun standart o'chiq. */
    var agc: Boolean
        get() = sp?.getBoolean("agc", false) ?: false
        set(v) { sp?.edit()?.putBoolean("agc", v)?.apply() }

    private var rawSet: MutableSet<String>? = null

    /** Model eshitgan so'zlar asl imlosi bilan (apostroflar bilan): cheklangan ro'yxat uchun. */
    fun rawWords(): Set<String> {
        rawSet?.let { return it }
        val s = mutableSetOf<String>()
        try {
            val arr = JSONArray(sp?.getString("raw_words", "[]") ?: "[]")
            for (i in 0 until arr.length()) s.add(arr.getString(i))
        } catch (e: Exception) {
            // bo'sh boshlaymiz
        }
        rawSet = s
        return s
    }

    fun addRaw(w: String) {
        if (w.length < 2 || w.length > 24) return
        val s = rawWords() as MutableSet<String>
        if (s.size >= 400) return
        if (s.add(w)) sp?.edit()?.putString("raw_words", JSONArray(s.toList()).toString())?.apply()
    }

    /** Ovoz bilan javob: tezlik va ton. */
    var ttsRate: Float
        get() = sp?.getFloat("tts_rate", 0.95f) ?: 0.95f
        set(v) { sp?.edit()?.putFloat("tts_rate", v.coerceIn(0.5f, 1.5f))?.apply() }

    var ttsPitch: Float
        get() = sp?.getFloat("tts_pitch", 1.0f) ?: 1.0f
        set(v) { sp?.edit()?.putFloat("tts_pitch", v.coerceIn(0.7f, 1.3f))?.apply() }

    /** Favqulodda kontakt (SOS). */
    var sosName: String
        get() = sp?.getString("sos_name", "") ?: ""
        set(v) { sp?.edit()?.putString("sos_name", v)?.apply() }

    var sosNumber: String
        get() = sp?.getString("sos_number", "") ?: ""
        set(v) { sp?.edit()?.putString("sos_number", v)?.apply() }

    // ---------- Favqulodda kontaktlar (10 tagacha) va Telegram bot ----------

    class Contact(val name: String, val number: String)
    class BotChat(val id: Long, val name: String)

    private fun digits(s: String) = s.filter { it.isDigit() }

    fun contacts(): List<Contact> {
        val out = ArrayList<Contact>()
        try {
            val arr = JSONArray(sp?.getString("sos_contacts", "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(Contact(o.getString("n"), o.getString("p")))
            }
        } catch (e: Exception) {
            // buzilgan bo'lsa, bo'sh
        }
        if (out.isEmpty() && sosNumber.isNotBlank()) out.add(Contact(sosName.ifBlank { sosNumber }, sosNumber))
        return out
    }

    private fun saveContacts(list: List<Contact>) {
        val arr = JSONArray()
        for (c in list) arr.put(JSONObject().put("n", c.name).put("p", c.number))
        sp?.edit()?.putString("sos_contacts", arr.toString())?.apply()
    }

    /** true: qo'shildi. false: to'lgan yoki raqam noto'g'ri. Takror raqam yangilanadi. */
    fun addContact(name: String, number: String): Boolean {
        if (digits(number).length < 5) return false
        val list = contacts().toMutableList()
        val d = digits(number)
        val idx = list.indexOfFirst { digits(it.number).takeLast(9) == d.takeLast(9) }
        if (idx >= 0) {
            list[idx] = Contact(name, number)
        } else {
            if (list.size >= 10) return false
            list.add(Contact(name, number))
        }
        saveContacts(list)
        return true
    }

    fun removeContact(index: Int) {
        val list = contacts().toMutableList()
        if (index !in list.indices) return
        list.removeAt(index)
        saveContacts(list)
        if (list.isEmpty()) {
            sosName = ""
            sosNumber = ""
        }
    }

    /** Telegram bot tokeni (faqat shu telefonda saqlanadi). */
    var botToken: String
        get() = sp?.getString("bot_token", "") ?: ""
        set(v) { sp?.edit()?.putString("bot_token", v.trim())?.apply() }

    /** Xabarda ko'rinadigan ismingiz. */
    var myName: String
        get() = sp?.getString("my_name", "") ?: ""
        set(v) { sp?.edit()?.putString("my_name", v.trim())?.apply() }

    fun botChats(): List<BotChat> {
        val out = ArrayList<BotChat>()
        try {
            val arr = JSONArray(sp?.getString("bot_chats", "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(BotChat(o.getLong("id"), o.getString("n")))
            }
        } catch (e: Exception) {
            // bo'sh
        }
        return out
    }

    private fun saveChats(list: List<BotChat>) {
        val arr = JSONArray()
        for (c in list) arr.put(JSONObject().put("id", c.id).put("n", c.name))
        sp?.edit()?.putString("bot_chats", arr.toString())?.apply()
    }

    fun addBotChat(id: Long, name: String): Boolean {
        val list = botChats().toMutableList()
        if (list.any { it.id == id }) return false
        if (list.size >= 10) return false
        list.add(BotChat(id, name))
        saveChats(list)
        return true
    }

    fun removeBotChat(id: Long) {
        saveChats(botChats().filter { it.id != id })
    }

    /** Ko'zi ko'rmaydiganlar rejimi: qora fon, ulkan tugmalar, hammasi ovozda. */
    var blindMode: Boolean
        get() = sp?.getBoolean("blind", false) ?: false
        set(v) { sp?.edit()?.putBoolean("blind", v)?.apply() }

    /** Katta yozuv. */
    var bigText: Boolean
        get() = sp?.getBoolean("big_text", false) ?: false
        set(v) { sp?.edit()?.putBoolean("big_text", v)?.apply() }

    /** Birinchi ochilishdagi savol berildimi. */
    var firstRunDone: Boolean
        get() = sp?.getBoolean("first_run", false) ?: false
        set(v) { sp?.edit()?.putBoolean("first_run", v)?.apply() }

    /** Chaqiruv so'zi (ekranda va o'rgatishda ishlatiladi): "Oy" yoki "Klod" (Claude). */
    var wakeWord: String
        get() = sp?.getString("wake_word", "Oy") ?: "Oy"
        set(v) { sp?.edit()?.putString("wake_word", v)?.apply() }

    /** Tanlangan TTS ovozi nomi (bo'sh = avtomatik). */
    var ttsVoice: String
        get() = sp?.getString("tts_voice", "") ?: ""
        set(v) { sp?.edit()?.putString("tts_voice", v)?.apply() }

    /** Faqat o'z ovozimga javob berish (Vosk rejimida). */
    var speakerOnly: Boolean
        get() = sp?.getBoolean("spk_only", false) ?: false
        set(v) { sp?.edit()?.putBoolean("spk_only", v)?.apply() }

    /** Ovoz izi masofasi chegarasi: kichik = qattiqroq. */
    var spkThreshold: Float
        get() = sp?.getFloat("spk_thr", 0.45f) ?: 0.45f
        set(v) { sp?.edit()?.putFloat("spk_thr", v)?.apply() }

    fun voicePrint(): FloatArray? {
        val s = sp?.getString("voice_print", "") ?: ""
        if (s.isBlank()) return null
        return try {
            val a = JSONArray(s)
            FloatArray(a.length()) { a.getDouble(it).toFloat() }
        } catch (e: Exception) {
            null
        }
    }

    fun setVoicePrint(v: FloatArray?) {
        if (v == null) {
            sp?.edit()?.remove("voice_print")?.apply()
            return
        }
        val a = JSONArray()
        for (x in v) a.put(x.toDouble())
        sp?.edit()?.putString("voice_print", a.toString())?.apply()
    }

    /** Kelgan xabarlarni o'zi o'qib bersinmi. */
    var autoRead: Boolean
        get() = sp?.getBoolean("autoread", false) ?: false
        set(v) { sp?.edit()?.putBoolean("autoread", v)?.apply() }

    /** "Jarvis" dan keyin buyruq kutish vaqti (soniya). */
    var windowSec: Int
        get() = sp?.getInt("window", 6) ?: 6
        set(v) { sp?.edit()?.putInt("window", v.coerceIn(3, 20))?.apply() }

    /** Shundan past ishonchli natijalar e'tiborsiz qoldiriladi (shovqin). */
    var minConf: Float
        get() = sp?.getFloat("minconf", 0.25f) ?: 0.25f
        set(v) { sp?.edit()?.putFloat("minconf", v.coerceIn(0f, 0.95f))?.apply() }

    // ---------- "Jarvis" variantlari ----------

    private fun loadWake(): MutableSet<String> {
        wakeLearned?.let { return it }
        val s = mutableSetOf<String>()
        try {
            val arr = JSONArray(sp?.getString("wake_learned", "[]") ?: "[]")
            for (i in 0 until arr.length()) s.add(arr.getString(i))
        } catch (e: Exception) {
            // buzilgan ma'lumot bo'lsa, bo'sh boshlaymiz
        }
        wakeLearned = s
        return s
    }

    fun wakeSet(): Set<String> = defaultWake + loadWake()

    fun addWake(norm: String) {
        if (norm.length < 3 || norm.length > 24) return
        val s = loadWake()
        if (s.size >= 80) return
        s.add(norm)
        sp?.edit()?.putString("wake_learned", JSONArray(s.toList()).toString())?.apply()
    }

    // ---------- Buyruq variantlari ----------

    private fun loadAliases(): MutableMap<String, String> {
        aliasMap?.let { return it }
        val m = LinkedHashMap<String, String>()
        try {
            val o = JSONObject(sp?.getString("aliases", "{}") ?: "{}")
            for (k in o.keys()) m[k] = o.getString(k)
        } catch (e: Exception) {
            // buzilgan ma'lumot bo'lsa, bo'sh boshlaymiz
        }
        aliasMap = m
        return m
    }

    fun aliases(): Map<String, String> = loadAliases()

    fun addAlias(heard: String, canonical: String) {
        if (heard.isBlank() || heard == canonical) return
        val m = loadAliases()
        if (m.size >= 600 && !m.containsKey(heard)) return
        m[heard] = canonical
        val o = JSONObject()
        for ((k, v) in m) o.put(k, v)
        sp?.edit()?.putString("aliases", o.toString())?.apply()
    }

    fun learnedCount(): Int = loadWake().size + loadAliases().size

    fun clearLearned() {
        wakeLearned = mutableSetOf()
        aliasMap = LinkedHashMap()
        rawSet = mutableSetOf()
        sp?.edit()?.remove("wake_learned")?.remove("aliases")?.remove("raw_words")?.apply()
    }

    // ---------- Yozuvlar (eslatmalar) va setlar ----------

    fun notes(): List<String> {
        val out = ArrayList<String>()
        try {
            val arr = JSONArray(sp?.getString("notes", "[]") ?: "[]")
            for (i in 0 until arr.length()) out.add(arr.getString(i))
        } catch (e: Exception) {
            // bo'sh
        }
        return out
    }

    fun addNote(text: String) {
        val l = notes().toMutableList()
        l.add(text.take(400))
        while (l.size > 40) l.removeAt(0)
        sp?.edit()?.putString("notes", JSONArray(l).toString())?.apply()
    }

    fun clearNotes() {
        sp?.edit()?.remove("notes")?.apply()
    }

    var setCount: Int
        get() = sp?.getInt("set_count", 0) ?: 0
        set(v) { sp?.edit()?.putInt("set_count", v.coerceIn(0, 99))?.apply() }
}
