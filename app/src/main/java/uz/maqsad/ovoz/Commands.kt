package uz.maqsad.ovoz

/** Qo'ng'iroq kanali. */
enum class Chan { PHONE, WHATSAPP, TELEGRAM }

/** Buyruq turlari. */
sealed class Cmd {
    object Next : Cmd()
    object Prev : Cmd()
    object SwipeNext : Cmd()
    object SwipePrev : Cmd()
    object Pause : Cmd()
    object Play : Cmd()
    object VolUp : Cmd()
    object VolDown : Cmd()
    object NowPlaying : Cmd()
    object TorchOn : Cmd()
    object TorchOff : Cmd()
    object Home : Cmd()
    object Lock : Cmd()
    object CloseAll : Cmd()
    object Unknown : Cmd()
    object Teach : Cmd()
    object Help : Cmd()
    object Time : Cmd()
    object Battery : Cmd()
    object Back : Cmd()
    object Recents : Cmd()
    object Notifs : Cmd()
    object QuickSettings : Cmd()
    object Screenshot : Cmd()
    data class Alarm(val hour: Int, val minute: Int) : Cmd()
    object Answer : Cmd()
    object Reject : Cmd()
    object ReadMsg : Cmd()
    object Reply : Cmd()
    object Sos : Cmd()
    object Safe : Cmd()
    object Repeat : Cmd()
    object Slower : Cmd()
    object Faster : Cmd()
    object WakeOn : Cmd()
    object WakeOff : Cmd()
    object ReadScreen : Cmd()
    object Where : Cmd()
    data class ClickText(val label: String) : Cmd()
    data class Scroll(val down: Boolean) : Cmd()
    /** Yangi xabar: kimga, qaysi kanal orqali ("sms", "telegram", "whatsapp"). */
    data class Compose(val name: String, val chan: String) : Cmd()
    data class SetSos(val name: String) : Cmd()
    data class Search(val kind: String, val query: String) : Cmd()
    data class Timer(val seconds: Int) : Cmd()
    data class OpenApp(val name: String) : Cmd()
    data class CloseApp(val name: String?) : Cmd()
    data class Call(val name: String, val chan: Chan, val video: Boolean) : Cmd()
    /** Musiqa/videoni oldinga (+) yoki orqaga (-) o'tkazish, soniyada. Int.MIN_VALUE/2 = boshidan. */
    data class Seek(val seconds: Int) : Cmd()
    object DateNow : Cmd()
    object Weather : Cmd()
    object Prayer : Cmd()
    data class Currency(val code: String?) : Cmd()
    data class VolSet(val percent: Int) : Cmd()
    data class Ringer(val mode: String) : Cmd()
    data class Panel(val kind: String) : Cmd()
    data class NoteAdd(val text: String) : Cmd()
    object NoteRead : Cmd()
    object NoteClear : Cmd()
    data class Remind(val hour: Int, val minute: Int, val text: String) : Cmd()
    data class GymRest(val seconds: Int) : Cmd()
    object GymStop : Cmd()
    data class GymCount(val n: Int) : Cmd()
    object SetAdd : Cmd()
    object SetAsk : Cmd()
    object SetReset : Cmd()
}

/** Matnni normallashtirish: kirill/turkcha harflar -> oddiy lotin, belgilarni olib tashlash. */
object Text {
    private val translit = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ё' to "e",
        'ж' to "j", 'з' to "z", 'и' to "i", 'й' to "y", 'к' to "k", 'л' to "l", 'м' to "m",
        'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'у' to "u",
        'ф' to "f", 'х' to "x", 'ц' to "s", 'ч' to "ch", 'ш' to "sh", 'щ' to "sh", 'ъ' to "",
        'ы' to "i", 'ь' to "", 'э' to "e", 'ю' to "yu", 'я' to "ya",
        'ў' to "o", 'қ' to "k", 'ғ' to "g", 'ҳ' to "x",
        'ı' to "i", 'ç' to "c", 'ş' to "s", 'ğ' to "g", 'ö' to "o", 'ü' to "u"
    )

    /** Nomlarni solishtirish uchun: faqat lotin harf/raqam, bir xil imlo. */
    fun norm(s: String): String {
        val sb = StringBuilder()
        for (ch in s.lowercase()) {
            val tr = translit[ch]
            if (tr != null) sb.append(tr) else if (ch.isLetterOrDigit()) sb.append(ch)
        }
        return sb.toString().replace('q', 'k').replace('w', 'v').replace('h', 'x')
    }

    fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }

    /** 0..1 o'xshashlik. */
    fun similarity(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        if ((a.length >= 3 && b.contains(a)) || (b.length >= 3 && a.contains(b))) return 0.9
        val d = levenshtein(a, b)
        return 1.0 - d.toDouble() / maxOf(a.length, b.length)
    }
}

/** Ilova nomlari uchun sinonimlar (o'zbekcha, ruscha, inglizcha, turkcha). */
object AppAliases {
    private val groups: List<Set<String>> = listOf(
        listOf("kalkulyator", "kalkulator", "calculator", "калькулятор", "hesap makinesi"),
        listOf("kamera", "camera", "камера"),
        listOf("sozlamalar", "sozlama", "settings", "настройки", "nastroyki", "ayarlar"),
        listOf("youtube", "yutub", "ютуб", "ютьюб"),
        listOf("telegram", "телеграм", "telegramm"),
        listOf("whatsapp", "vatsap", "vatsapp", "ватсап", "вотсап", "watsap"),
        listOf("instagram", "insta", "инстаграм", "instagramm"),
        listOf("xarita", "karta", "maps", "карты", "google maps", "maks", "map", "harita"),
        listOf("soat", "clock", "часы", "budilnik", "будильник", "saat"),
        listOf("galereya", "gallery", "галерея", "photos", "foto", "galeri"),
        listOf("telefon", "phone", "телефон", "dialer"),
        listOf("brauzer", "browser", "браузер", "chrome", "xrom", "хром", "tarayici"),
        listOf("kontaktlar", "contacts", "контакты", "kisiler"),
        listOf("xabarlar", "messages", "сообщения", "sms", "mesajlar"),
        listOf("musiqa", "music", "музыка", "muzika", "muzik"),
        listOf("fayllar", "files", "файлы", "fayl", "dosyalar"),
        listOf("eslatma", "notes", "заметки", "zametki", "notlar"),
        listOf("kalendar", "calendar", "календарь", "takvim"),
        listOf("gmail", "pochta", "почта"),
        listOf("tiktok", "tik tok", "тикток"),
        listOf("play market", "google play", "play store", "плей маркет", "plei market")
    ).map { g -> g.map { Text.norm(it) }.toSet() }

    /** Aytilgan nomning mumkin bo'lgan barcha shakllari. */
    fun forms(spoken: String): Set<String> {
        val base = Text.norm(spoken)
        val out = mutableSetOf(base)
        for (suf in listOf("ni", "yi", "i")) {
            if (base.length > suf.length + 3 && base.endsWith(suf)) out.add(base.dropLast(suf.length))
        }
        for (f in out.toList()) {
            for (g in groups) {
                if (g.any { Text.similarity(f, it) >= 0.6 }) out.addAll(g)
            }
        }
        return out
    }
}

/** Kontakt ismini topish: qo'shimchalar (-ga, -ni...) va qarindosh so'zlar. */
object NameAliases {
    private val groups: List<Set<String>> = listOf(
        listOf("ona", "onam", "oyim", "oyijon", "onajon", "mama", "мама", "mamochka", "anne", "anam"),
        listOf("ota", "otam", "dada", "dadam", "dadajon", "otajon", "papa", "папа", "baba", "babam"),
        listOf("aka", "akam", "akajon", "brat", "брат", "abi"),
        listOf("uka", "ukam", "ukajon"),
        listOf("opa", "opam", "sestra", "сестра", "abla"),
        listOf("singil", "singlim"),
        listOf("xotin", "xotinim", "jena", "жена", "esim"),
        listOf("ustoz", "ustozim", "domla")
    ).map { g -> g.map { Text.norm(it) }.toSet() }

    /** (shakl, vazn) juftliklari. Vazn qancha yuqori, shuncha ishonchli. */
    fun variants(spoken: String): List<Pair<String, Double>> {
        val base = Text.norm(spoken)
        val out = LinkedHashMap<String, Double>()
        fun add(s: String, w: Double) {
            if (s.length >= 2 && (out[s] ?: 0.0) < w) out[s] = w
        }
        add(base, 1.0)
        for (suf in listOf("ga", "ka", "ni", "ning", "dan", "ge", "yi", "na")) {
            if (base.length > suf.length + 1 && base.endsWith(suf)) add(base.dropLast(suf.length), 0.98)
        }
        if (base.length >= 5) {
            add(base.dropLast(1), 0.9)
            add(base.dropLast(2), 0.85)
        }
        if (base.endsWith("e") || base.endsWith("u")) add(base.dropLast(1) + "a", 0.9)
        for (v in out.keys.toList()) {
            for (g in groups) {
                if (v in g) for (m in g) add(m, 0.95)
            }
        }
        return out.map { it.key to it.value }
    }
}

object CommandParser {

    private val nums: Map<String, Int> = mapOf(
        // o'zbekcha
        "nol" to 0, "bir" to 1, "bitta" to 1, "ikki" to 2, "uch" to 3, "tort" to 4,
        "besh" to 5, "olti" to 6, "yetti" to 7, "sakkiz" to 8, "toqqiz" to 9, "on" to 10,
        "yigirma" to 20, "ottiz" to 30, "qirq" to 40, "ellik" to 50, "oltmish" to 60,
        "yetmish" to 70, "sakson" to 80, "toqson" to 90,
        // turkcha
        "iki" to 2, "dort" to 4, "bes" to 5, "alti" to 6, "yedi" to 7, "sekiz" to 8,
        "dokuz" to 9, "yirmi" to 20, "otuz" to 30, "kirk" to 40, "elli" to 50, "altmis" to 60,
        // ruscha
        "один" to 1, "одну" to 1, "одна" to 1, "два" to 2, "две" to 2, "три" to 3,
        "четыре" to 4, "пять" to 5, "шесть" to 6, "семь" to 7, "восемь" to 8, "девять" to 9,
        "десять" to 10, "одиннадцать" to 11, "двенадцать" to 12, "тринадцать" to 13,
        "четырнадцать" to 14, "пятнадцать" to 15, "шестнадцать" to 16, "семнадцать" to 17,
        "восемнадцать" to 18, "девятнадцать" to 19, "двадцать" to 20, "тридцать" to 30,
        "сорок" to 40, "пятьдесят" to 50, "шестьдесят" to 60, "семьдесят" to 70, "восемьдесят" to 80,
        "девяносто" to 90
    )

    private val fillers = setOf(
        "ni", "ga", "ka", "dan", "da", "ilovani", "ilova", "ilovasini", "iltimos", "lutfen",
        "приложение", "пожалуйста", "uygulamayi", "uygulama", "bilan", "orqali", "uchun",
        "в", "во", "по", "через", "на", "и", "мне", "men", "menga", "bana"
    )

    /** Matnni so'zlarga ajratadi: kichik harf, apostroflarsiz ("qo'y" -> "qoy"), turkcha harflar ASCII. */
    fun tokens(s: String): List<String> {
        val t = s.lowercase().replace("̇", "").replace('ё', 'е')
            .replace('ı', 'i').replace('ü', 'u').replace('ö', 'o')
            .replace('ş', 's').replace('ç', 'c').replace('ğ', 'g').replace('â', 'a')
            .replace("'", "").replace("’", "").replace("ʻ", "").replace("ʼ", "").replace("`", "")
            .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
        return t.split(Regex("\\s+")).filter { it.isNotEmpty() }
    }

    private fun has(tk: List<String>, vararg prefixes: String) =
        tk.any { t -> prefixes.any { p -> t.startsWith(p) } }

    private fun parseSeconds(tk: List<String>): Int {
        var total = 0
        var cur = 0
        var curSet = false
        var half = false
        if (tk.any { it.startsWith("полчаса") }) return 1800
        for (t in tk) {
            if (t == "yarim" || t == "пол" || t == "половиной" || t == "buchuk") {
                half = true
                continue
            }
            val n = t.toIntOrNull() ?: nums[t]
            if (n != null) {
                cur += n
                curSet = true
                continue
            }
            val mult = when {
                t.startsWith("soat") || t.startsWith("saat") || t.startsWith("час") -> 3600
                t.startsWith("daqiq") || t.startsWith("dakik") || t.startsWith("minut") || t.startsWith("минут") -> 60
                t.startsWith("soniy") || t.startsWith("saniy") || t.startsWith("sekund") || t.startsWith("секунд") -> 1
                else -> null
            }
            if (mult != null) {
                total += if (half) (if (curSet) cur * mult else 0) + mult / 2 else (if (curSet) cur else 1) * mult
                half = false
                cur = 0
                curSet = false
            }
        }
        if (curSet) total += cur * 60 // birlik aytilmasa - daqiqa
        return total
    }

    private fun numOf(t: String): Int? {
        t.toIntOrNull()?.let { return it }
        nums[t]?.let { return it }
        for (suf in listOf("ga", "da", "ka", "dan")) {
            if (t.endsWith(suf) && t.length > suf.length + 1) nums[t.dropLast(suf.length)]?.let { return it }
        }
        return null
    }

    /** "ertalab olti yarimga budilnik qo'y" -> Alarm(6, 30). Soat aytilmasa hour = -1. */
    private fun parseAlarm(tk: List<String>): Cmd.Alarm {
        val vals = ArrayList<Int>()
        var i = 0
        while (i < tk.size) {
            val n = numOf(tk[i])
            if (n == null) {
                i++
                continue
            }
            var v = n
            // «o'n besh» = 15, «yigirma bir» = 21 (qo'shimchasiz o'nlikdan keyingi birlik)
            if (n >= 10 && n % 10 == 0 && i + 1 < tk.size && (tk[i].toIntOrNull() != null || nums[tk[i]] != null)) {
                val m = numOf(tk[i + 1])
                if (m != null && m in 1..9) {
                    v = n + m
                    i++
                }
            }
            vals.add(v)
            i++
        }
        var h = vals.getOrNull(0) ?: return Cmd.Alarm(-1, 0)
        val half = has(tk, "yarim", "половин")
        val m = vals.getOrNull(1) ?: if (half) 30 else 0
        if (h in 1..11 && has(tk, "kech", "tushdan", "вечер", "днем", "днём", "aksam")) h += 12
        if (h > 23 || m > 59) return Cmd.Alarm(-1, 0)
        return Cmd.Alarm(h, m)
    }

    private fun isChanWord(t: String) = chanOf(t) != null

    private fun chanOf(t: String): Chan? = when {
        t.startsWith("telegram") || t.startsWith("телеграм") -> Chan.TELEGRAM
        t.startsWith("vatsap") || t.startsWith("whatsap") || t.startsWith("watsap") ||
            t.startsWith("uotsap") || t.startsWith("ватсап") || t.startsWith("вотсап") ||
            t.startsWith("вацап") -> Chan.WHATSAPP
        else -> null
    }

    private fun isCallVerbToken(t: String) =
        t.startsWith("qongir") || t.startsWith("zvon") || t.startsWith("звон") ||
            t.startsWith("позвон") || t.startsWith("набер") || t == "call" || t == "ara" ||
            t.startsWith("arama") || t == "telefon" || t == "qil" || t == "qilib" ||
            t == "ber" || t == "et" || t == "yap" || t == "video" || t == "видео"

    private val safePhrases = setOf(
        "men xavfsizman", "xavfsizman", "men xavfsiz", "hammasi yaxshi men xavfsizman",
        "я в безопасности", "все в порядке я в безопасности", "я уже в безопасности",
        "ben guvendeyim", "guvendeyim"
    )
    private val sosPhrases = setOf(
        "yordam", "yordam ber", "yordam bering", "yordam kerak", "menga yordam kerak", "menga yordam bering",
        "sos", "сос", "sos yordam", "помогите", "помогите мне", "спасите", "спасите меня",
        "мне нужна помощь", "вызови помощь", "imdat"
    )
    private val rejectWords = setOf("uz", "uzib", "uzing", "tashla", "tugat", "rad", "сбрось", "сбросить", "отбой", "отклони", "reddet")
    private val rejectHelpers = setOf("et", "qoy", "qil", "ber", "yubor")

    private val cyrToLat = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ё' to "yo",
        'ж' to "j", 'з' to "z", 'и' to "i", 'й' to "y", 'к' to "k", 'л' to "l", 'м' to "m",
        'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'у' to "u",
        'ф' to "f", 'х' to "x", 'ц' to "s", 'ч' to "ch", 'ш' to "sh", 'щ' to "sh", 'ъ' to "",
        'ы' to "i", 'ь' to "", 'э' to "e", 'ю' to "yu", 'я' to "ya",
        'ў' to "o", 'қ' to "q", 'ғ' to "g", 'ҳ' to "h"
    )

    /** O'zbekcha kirill yozuvini lotinga o'giradi (Google ba'zan kirillda yozadi). */
    fun toLatin(s: String): String {
        val sb = StringBuilder()
        for (ch in s.lowercase()) sb.append(cyrToLat[ch] ?: ch.toString())
        return sb.toString()
    }

    fun parse(text: String): Cmd {
        val r = parseRaw(text)
        if (r != Cmd.Unknown) return r
        if (text.any { it in 'а'..'я' || it == 'ў' || it == 'қ' || it == 'ғ' || it == 'ҳ' || it == 'ё' }) {
            val lat = toLatin(text)
            if (lat != text) {
                val r2 = parseRaw(lat)
                if (r2 != Cmd.Unknown) return r2
            }
        }
        return Cmd.Unknown
    }

    private fun firstNum(tk: List<String>): Int? {
        for (t in tk) numOf(t)?.let { return it }
        return null
    }

    private fun parseRaw(text: String): Cmd {
        val tk = tokens(text)
        if (tk.isEmpty()) return Cmd.Unknown

        // 0) Yordamchi buyruqlar: o'rgatish, ro'yxat, batareya
        if (has(tk, "orgat", "обуч", "ogret")) return Cmd.Teach
        if (has(tk, "buyruqlar", "команд", "komutlar", "помощ", "yardim")) return Cmd.Help
        if ((has(tk, "qila") && has(tk, "nima", "ola")) || has(tk, "умеешь", "yapabil") ||
            (tk.contains("ne") && has(tk, "yapabil"))
        ) return Cmd.Help
        if (has(tk, "batareya", "zaryad", "батаре", "заряд", "sarj") || tk.contains("pil")) return Cmd.Battery

        // 0y) Zal rejimi: dam olish taymeri, sanash, setlar
        val restWord = tk.any { it == "dam" || it.startsWith("dinlan") || it.startsWith("отдых") }
        if (restWord) {
            if (has(tk, "bekor", "toxta", "ochir", "uchir", "хват", "отмен")) return Cmd.GymStop
            val sec = parseSeconds(tk)
            return Cmd.GymRest(if (sec <= 0) 60 else sec.coerceAtMost(900))
        }
        if (has(tk, "sanab", "sanash", "sanoq", "считай")) return Cmd.GymCount((firstNum(tk) ?: 10).coerceIn(1, 50))
        if (tk.any { it == "set" || it == "sett" || it == "сет" || it.startsWith("setlar") || it.startsWith("setni") }) {
            return when {
                has(tk, "nechanchi", "nechta", "qancha", "nechi") -> Cmd.SetAsk
                has(tk, "nol", "tozala", "boshidan", "ochir", "yangila") -> Cmd.SetReset
                else -> Cmd.SetAdd
            }
        }

        // 0x) Eslatma / yozuvlar
        val plural = setOf("заметки", "yozuvlar", "yozuvlarim", "eslatmalar", "eslatmalarim", "notlar")
        if (tk.any { it in plural } && tk.all { it in plural || it == "мои" }) return Cmd.NoteRead
        val noteWord = has(tk, "eslatma", "yozuv", "zametk", "заметк", "zapis")
        val quickNote = tk.any { it.startsWith("yozib") } && has(tk, "qoy")
        if (noteWord || quickNote) {
            if (noteWord && has(tk, "ochir", "uchir", "tozala", "удал")) return Cmd.NoteClear
            if (noteWord && has(tk, "oqi", "oqib", "ayt", "tingla", "прочит", "bormi", "nima", "korsat")) return Cmd.NoteRead
            val skipP = listOf(
                "eslatma", "yozuv", "zametk", "заметк", "zapis", "yoz", "yozib", "qoy", "qosh", "saqla",
                "soat", "saat", "da", "ga", "ertalab", "kech", "tush", "yarim"
            )
            val content = tk.filter { t -> numOf(t) == null && skipP.none { t == it || (it.length > 3 && t.startsWith(it)) } && t !in fillers }
            val al = parseAlarm(tk)
            if (al.hour >= 0 && has(tk, "soat", "saat", "ertalab", "kech", "tush")) {
                return Cmd.Remind(al.hour, al.minute, content.joinToString(" "))
            }
            return Cmd.NoteAdd(content.joinToString(" "))
        }

        // 0w) Sana, ob-havo, namoz, valyuta kursi
        if (tk.any { it.startsWith("havo") && !it.startsWith("havola") } || has(tk, "погод", "hava")) return Cmd.Weather
        if (has(tk, "namoz", "намаз")) return Cmd.Prayer
        if (has(tk, "kurs", "valyut", "dollar", "курс", "валют", "доллар", "yevro", "evro", "euro", "rubl", "рубл")) {
            val code = when {
                has(tk, "dollar", "доллар") -> "USD"
                has(tk, "yevro", "evro", "euro", "евро") -> "EUR"
                has(tk, "rubl", "рубл") -> "RUB"
                else -> null
            }
            return Cmd.Currency(code)
        }
        if ((tk.contains("sana") && tk.size <= 3) || (has(tk, "bugun") && has(tk, "necha", "qaysi", "kun", "sana")) ||
            has(tk, "дата", "число")
        ) return Cmd.DateNow

        // 0v) Wi-Fi, Bluetooth, joylashuv sozlamalari; jim/vibratsiya rejimi
        if (has(tk, "wifi", "vayfay", "vaifay", "вайфай", "вай")) return Cmd.Panel("wifi")
        if (has(tk, "bluetooth", "blyutuz", "blutuz", "блютуз", "bluetuz", "blutus", "blyutus")) return Cmd.Panel("bluetooth")
        if (has(tk, "geolokatsiya", "lokatsiya", "joylashuv", "локаци") && has(tk, "yoq", "och", "sozlam")) {
            return Cmd.Panel("location")
        }
        if (has(tk, "rejim")) {
            if (has(tk, "vibra", "titra", "вибр")) return Cmd.Ringer("vibrate")
            if (has(tk, "jim", "tinch", "беззвуч", "sessiz")) return Cmd.Ringer("silent")
            if (has(tk, "ovozli", "обычн", "normal")) return Cmd.Ringer("normal")
        }

        // 0u) Ovozni aniq darajaga qo'yish
        if (has(tk, "ovoz", "tovush", "звук", "громк", "ses")) {
            val pct = firstNum(tk)
            when {
                has(tk, "oxirig", "maksimal", "toliq", "полн") || (tk.contains("eng") && has(tk, "baland")) -> return Cmd.VolSet(100)
                has(tk, "yarim", "половин") -> return Cmd.VolSet(50)
                has(tk, "minimal", "jim", "ochir", "uchir", "mute", "выкл") -> return Cmd.VolSet(0)
                pct != null && has(tk, "foiz", "процент") -> return Cmd.VolSet(pct.coerceIn(0, 100))
            }
        }

        // 0t) Oldinga / orqaga o'tkazish (soniyada)
        val wind = has(tk, "перемот")
        val back = has(tk, "orqaga", "ortga", "назад", "geri")
        val fwd = has(tk, "oldinga", "ilgari") || (wind && !back)
        val bwd = back && (wind || has(tk, "soniy", "daqiq", "sekund", "секунд", "saniye", "минут"))
        if (has(tk, "boshidan", "сначала")) return Cmd.Seek(Int.MIN_VALUE / 2)
        if (fwd || bwd) {
            val sec = parseSeconds(tk).let { if (it <= 0) 10 else it }
            return Cmd.Seek(if (fwd) sec else -sec)
        }

        // 0a) Ovozli sozlamalar va ko'zi ko'rmaydiganlar uchun buyruqlar
        if (has(tk, "takror", "повтор", "tekrar")) return Cmd.Repeat
        if (has(tk, "sekin", "медленн", "yavas")) return Cmd.Slower
        if (has(tk, "tezroq", "быстрее", "hizli") || (tk.contains("tez") && has(tk, "gapir"))) return Cmd.Faster
        if (has(tk, "chaqiruv")) {
            return if (has(tk, "ochir", "bekor", "toxtat")) Cmd.WakeOff else Cmd.WakeOn
        }
        if ((has(tk, "ekran") && has(tk, "nima", "oqi", "oqib", "что")) ||
            (has(tk, "экран") && has(tk, "что", "прочит"))
        ) return Cmd.ReadScreen
        if (has(tk, "qayerdaman", "где") || (has(tk, "qayerda") && has(tk, "man", "manzil")) ||
            has(tk, "manzilim")
        ) return Cmd.Where
        if (has(tk, "aylantir", "skroll", "varaqla", "прокрут")) {
            val up = has(tk, "tepa", "yuqori", "oldin", "вверх")
            return Cmd.Scroll(!up)
        }
        if (tk.any { it == "bos" || it == "bosing" || it == "нажми" }) {
            val skipC = listOf("bos", "tugma", "tugmani", "tugmasini", "ni", "нажми", "кнопк")
            val label = tk.filter { t -> t !in skipC && t !in fillers && !t.startsWith("tugma") }.joinToString(" ")
            if (label.isNotBlank()) return Cmd.ClickText(label)
        }

        // 0b) Favqulodda kontakt, SOS, xabarlar
        if (has(tk, "favqulodda", "экстрен", "acil")) {
            val skip = listOf(
                "favqulodda", "экстрен", "acil", "kontakt", "контакт", "kisi", "ornat", "qoy",
                "tanla", "belgila", "установ", "сохран", "ayarla"
            )
            val name = tk.filter { t -> skip.none { t.startsWith(it) } && t !in fillers }.joinToString(" ")
            return Cmd.SetSos(name)
        }
        // SOS va «xavfsizman»: faqat butun gap aniq mos kelsa (gap ichidagi so'z ishga tushirmaydi).
        val whole = tk.filterIndexed { i, t -> i == 0 || t != tk[i - 1] }.joinToString(" ")
        if (whole in safePhrases) return Cmd.Safe
        if (whole in sosPhrases) return Cmd.Sos
        val writeVerb = has(tk, "yoz", "напиш", "yaz", "jonat", "yubor", "отправ")
        val isReplyWord = has(tk, "javob", "ответ", "cevap")
        if (writeVerb && (isReplyWord || has(tk, "xabar", "сообщ", "mesaj", "sms", "смс"))) {
            // "Alisherga xabar yoz": ism bor bo'lsa yangi xabar, bo'lmasa oxirgi xabarga javob.
            val skipPrefix = listOf(
                "yoz", "напиш", "yaz", "jonat", "yubor", "отправ", "xabar", "сообщ", "mesaj", "sms", "смс",
                "javob", "ответ", "cevap", "telegram", "телеграм", "whatsapp", "vatsap", "watsap", "ватсап",
                "orqali", "kerak"
            )
            val skipExact = setOf("dan", "ber", "qil", "et", "ga", "ni", "men", "iltimos")
            val name = tk.filter { t ->
                skipPrefix.none { t.startsWith(it) } && t !in skipExact && t !in fillers
            }.joinToString(" ")
            if (name.isNotBlank() && !isReplyWord) {
                val chan = when {
                    has(tk, "telegram", "телеграм") -> "telegram"
                    has(tk, "whatsapp", "vatsap", "watsap", "ватсап") -> "whatsapp"
                    else -> "sms"
                }
                return Cmd.Compose(name, chan)
            }
            return Cmd.Reply
        }
        if (has(tk, "xabar", "сообщен", "mesaj", "smslar") &&
            has(tk, "oqi", "прочит", "oku", "ayt", "eshit", "bormi", "kelgan", "yangi", "новые")
        ) return Cmd.ReadMsg

        // 0c) Qidirish: "youtubeda ... qidir", "... qo'shig'ini qo'y"
        val searchVerb = has(tk, "qidir", "izla", "найд", "поищ", "ищи", "arastir")
        val songPlay = has(tk, "qoshig", "песн") && has(tk, "qoy", "включ")
        if (searchVerb || songPlay) {
            var kind: String? = if (songPlay) "youtube" else null
            for (t in tk) {
                if (kind != null) break
                kind = when {
                    t.startsWith("youtub") || t.startsWith("yutub") || t.startsWith("ютуб") -> "youtube"
                    t.startsWith("xarita") || t.startsWith("karta") || t.startsWith("карт") ||
                        t.startsWith("harita") || t.startsWith("maps") -> "maps"
                    t.startsWith("internet") || t.startsWith("google") || t.startsWith("gugl") ||
                        t.startsWith("гугл") || t.startsWith("интернет") -> "web"
                    else -> null
                }
            }
            if (kind == null) {
                kind = if (has(tk, "qoshiq", "qoshig", "video", "видео", "песн", "musiq")) "youtube" else "web"
            }
            val drop = listOf(
                "youtub", "yutub", "ютуб", "xarita", "karta", "карт", "harita", "maps",
                "internet", "google", "gugl", "гугл", "интернет",
                "qidir", "izla", "найд", "поищ", "ищи", "arastir", "qoy", "включ"
            )
            val q = tk.filter { t ->
                drop.none { t.startsWith(it) } && t !in fillers &&
                    !(songPlay && (t.startsWith("qoshig") || t.startsWith("песн")))
            }.joinToString(" ")
            return Cmd.Search(kind!!, q)
        }

        // 0d) Telefon boshqaruvi
        if (has(tk, "skrinshot", "скриншот", "снимок", "goruntusu") ||
            (has(tk, "ekran", "экран") && has(tk, "rasm"))
        ) return Cmd.Screenshot
        if (has(tk, "bildirishnoma", "уведомлен") && !has(tk, "oqi", "прочит")) return Cmd.Notifs
        if (has(tk, "tezkor", "быстр")) return Cmd.QuickSettings
        if (has(tk, "oxirgi", "последн") && has(tk, "ilova", "приложен")) return Cmd.Recents
        if (has(tk, "ortga", "вернись") || (has(tk, "orqaga") && has(tk, "qayt"))) return Cmd.Back
        if (has(tk, "budilnik", "будильник", "uygot", "alarm") &&
            has(tk, "qoy", "ornat", "ставь", "постав", "kur")
        ) return parseAlarm(tk)

        // 1) "Hozir nima chalinayapti / kim kuylayapti"
        val ask = has(tk, "kim", "nima", "qanday", "qaysi", "кто", "что", "какая", "какой", "hangi") ||
            tk.contains("ne")
        val music = has(
            tk, "musiq", "muzi", "qoshiq", "qoshik", "kuy", "aytyap", "kuylay", "kuylap",
            "chal", "музык", "песн", "игра", "поет", "пое", "пой", "трек", "sarki", "cal"
        )
        if (ask && music) return Cmd.NowPlaying

        // 2) Taymer
        if (has(tk, "taymer", "timer", "таймер", "zamanlay", "sayac")) return Cmd.Timer(parseSeconds(tk))

        // 2b) Vaqt
        if (has(tk, "vaqt", "vaxt", "врем") ||
            (has(tk, "soat", "saat", "час") && has(tk, "nech", "kac", "qanch", "котор", "сколько"))
        ) return Cmd.Time

        // 3) Chiroq (flesh)
        if (has(tk, "chiroq", "fonar", "фонар", "fener")) {
            val off = has(tk, "ochir", "uchir", "выкл", "погас", "kapat", "sondur")
            return if (off) Cmd.TorchOff else Cmd.TorchOn
        }

        // 4) Ovoz balandligi
        val vol = has(tk, "ovoz", "tovush", "звук", "громк", "ses")
        if (has(tk, "громч", "прибав", "увелич") ||
            (vol && has(tk, "oshir", "baland", "kopay", "art", "kotar"))
        ) return Cmd.VolUp
        if (has(tk, "тише", "убав", "уменьш") ||
            (vol && has(tk, "pasayt", "pasay", "kamayt", "azalt", "kis"))
        ) return Cmd.VolDown

        // 4b) Kiruvchi qo'ng'iroqni ko'tarish / rad etish (qo'ng'iroq qilishdan oldin tekshiriladi)
        val volWord = has(tk, "ovoz", "tovush", "звук", "громк", "ses")
        if (!volWord && (has(tk, "kotar", "возьми", "сними", "cevapla") ||
                (has(tk, "javob") && has(tk, "ber")))
        ) return Cmd.Answer
        // «ishni tugatdim» rad etish emas: qisqa aniq buyruq yoki gapda qo'ng'iroq so'zi bo'lishi kerak.
        val callWord = has(tk, "qongiroq", "звон", "вызов", "trubk", "трубк", "gaplash", "telefon")
        val bare = tk.all { it in rejectWords || it in rejectHelpers } && tk.any { it in rejectWords }
        if (!volWord && has(tk, "goshak") && has(tk, "qoy")) return Cmd.Reject
        if (bare || (callWord && (tk.contains("rad") || tk.contains("uz") || has(tk, "tashla", "tugat", "отклон", "сброс", "отбой", "reddet", "uzing", "uzib", "uzil", "trubk", "трубк", "gaplashishni")))) return Cmd.Reject

        // 5) Ekranni qulflash / bosh ekran
        if (has(tk, "blokir", "qulf", "заблок", "kilitle") ||
            (has(tk, "ekran", "экран") && has(tk, "ochir", "uchir", "выключ", "kapat", "погас"))
        ) return Cmd.Lock
        if ((has(tk, "bosh") && has(tk, "ekran", "sahifa", "menyu")) ||
            has(tk, "домой", "главн") || (tk.contains("ana") && has(tk, "ekran"))
        ) return Cmd.Home

        // 6) Ilovani yopish
        val closeWord = tk.indexOfFirst {
            it.startsWith("yop") || it.startsWith("закро") || it.startsWith("закры") || it.startsWith("kapat")
        }
        if (closeWord >= 0 && !has(tk, "musiq", "muzi", "музык")) {
            if (has(tk, "hammasini", "hamma", "barcha", "все", "vse", "hepsini", "hepsi")) return Cmd.CloseAll
            val name = tk.filterIndexed { i, t -> i != closeWord && t !in fillers }.joinToString(" ")
            return Cmd.CloseApp(name.ifBlank { null })
        }

        // 7) Qo'ng'iroq
        val callTrigger = tk.any {
            it.startsWith("qongir") || it.startsWith("zvon") || it.startsWith("звон") ||
                it.startsWith("позвон") || it.startsWith("набер") || it == "call" ||
                it == "ara" || it.startsWith("arama")
        } || (tk.contains("telefon") && (tk.contains("qil") || tk.contains("qilib") || tk.contains("et")))
        if (callTrigger && !tk.contains("och") && !tk.contains("ac")) {
            var chan = Chan.PHONE
            for (t in tk) chanOf(t)?.let { chan = it }
            val video = tk.contains("video") || tk.contains("видео")
            val name = tk.filter { t -> !isCallVerbToken(t) && !isChanWord(t) && t !in fillers }.joinToString(" ")
            return Cmd.Call(name, chan, video)
        }

        // 8) Reels / lenta: pastga-tepaga surish
        if (has(tk, "pastga", "вниз", "asagi")) return Cmd.SwipeNext
        if (has(tk, "tepaga", "yuqoriga", "вверх", "yukari")) return Cmd.SwipePrev

        // 9) Musiqa boshqaruvi
        if (has(tk, "keyingi", "keyinchi", "keyin", "следующ", "дальше", "вперед", "sonraki", "ileri")) return Cmd.Next
        if (has(tk, "orqaga", "oldingi", "avvalgi", "назад", "предыдущ", "прошл", "onceki", "geri")) return Cmd.Prev
        if (has(tk, "pauz", "pouz", "pause", "toxta", "stop", "стоп", "пауз", "останов", "хватит", "duraklat", "durdur") ||
            tk.contains("dur")
        ) return Cmd.Pause
        if (has(tk, "davom", "play", "pley", "продолж", "devam", "oynat")) return Cmd.Play
        val musicWord = has(tk, "musiq", "muzi", "музык")
        if (musicWord && has(tk, "ochir", "uchir", "выключ", "kapat")) return Cmd.Pause
        if (musicWord && (has(tk, "qoy", "yoq", "включ") || tk.contains("ac") || tk.contains("cal"))) return Cmd.Play

        // 10) Ilova ochish
        val ruVerb = tk.indexOfFirst {
            it.startsWith("открой") || it.startsWith("открыть") || it.startsWith("запусти") || it.startsWith("зайди")
        }
        if (ruVerb >= 0) {
            val name = tk.drop(ruVerb + 1).joinToString(" ")
            if (name.isNotBlank()) return Cmd.OpenApp(name)
        }
        val openVerbs = setOf(
            "och", "oching", "ochib", "ochgin", "ochvor", "ochsin", "ochsang", "kir", "kiring", "kirgin", "ac"
        )
        // «kamerani ishga tushir»: fe'l - «tushir» (oldida «ishga»)
        val runIdx = tk.indexOfFirst { it.startsWith("tushir") }
        val idx = if (runIdx > 0 && tk[runIdx - 1] == "ishga") runIdx else tk.indexOfFirst { it in openVerbs }
        if (idx >= 0) {
            val verbSkip = openVerbs + setOf("ishga")
            var name = tk.subList(0, idx).filter { it !in fillers && it !in verbSkip }.joinToString(" ")
            if (name.isBlank()) name = tk.drop(idx + 1).filter { it !in fillers && it !in verbSkip }.joinToString(" ")
            if (name.isNotBlank()) return Cmd.OpenApp(name)
        }

        return Cmd.Unknown
    }
}
