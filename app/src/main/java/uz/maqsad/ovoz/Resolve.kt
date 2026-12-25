package uz.maqsad.ovoz

/**
 * Eshitilgan matnni buyruqqa aylantirishdan oldin tuzatadi:
 * 1) siz o'rgatgan variantlar (Store.aliases),
 * 2) bitta-ikkita harfi xato so'zlarni eng yaqin buyruq so'ziga tuzatish.
 */
object Resolver {

    /** Buyruq so'zlari (CommandParser.tokens shaklida: kichik harf, apostrofsiz). */
    private val vocab: List<String> = listOf(
        // o'zbekcha
        "keyingi", "oldingi", "orqaga", "toxta", "davom", "ovozni", "oshir", "pasaytir",
        "chiroq", "chiroqni", "ochir", "yop", "qongiroq", "taymer", "musiqa", "musiqani",
        "pauza", "pastga", "tepaga", "qulfla", "ekran", "hammasini", "orgat", "buyruqlar",
        "batareya", "vaqt", "skrinshot", "bildirishnoma", "budilnik", "ortga", "qaysi", "kuylayapti", "chalinayapti", "telefon",
        "oldinga", "eslatma", "namoz", "dollar", "valyuta", "sanab", "soniya", "daqiqa", "yozuvlarni", "bluetooth",
        // ruscha
        "следующий", "предыдущий", "назад", "продолжай", "громче", "тише", "фонарик",
        "закрой", "открой", "заблокируй", "экран", "домой", "музыка", "позвони",
        // turkcha
        "sonraki", "onceki", "devam", "fener", "kapat", "kilitle", "ses", "muzik"
    )

    private val grammarUz = (
        "keyingi oldingi orqaga to'xta toxta davom et ovozni oshir pasaytir chiroqni yoq " +
            "o'chir ochir bosh ekran ekranni qulfla bu qaysi musiqa soat nechi batareya " +
            "o'rgat orgat buyruqlar yordam qidir youtubeda internetdan xaritadan " +
            "qo'shig'ini qo'shiq qo'y qoy javob yoz xabarni o'qi oqi yangi xabar bormi " +
            "ko'tar kotar rad tugat favqulodda kontakt ha yo'q yoq bekor pastga tepaga " +
            "hammasini yop och taymer daqiqaga soniyaga soatga nol bir ikki uch to'rt tort " +
            "besh olti yetti sakkiz to'qqiz toqqiz on yigirma o'ttiz ottiz qirq ellik oltmish " +
            "pauza ortga qayt oxirgi ilovalar bildirishnomalar bildirishnomani ko'rsat " +
            "tezkor sozlamalar skrinshot rasmi budilnik ertalab kechqurun yarim oy " +
            "xavfsizman xavfsiz men takrorla sekinroq tezroq gapir chaqiruv rejimini yoqing " +
            "ekranda nima bor ekranni o'qi qayerdaman bos tugmasini " +
            "uz uzing aloqani qo'ng'iroqni oldinga soniya orqaga boshidan dam olish sanab ber set " +
            "eslatma yozuv yozuvlarni bugun sana ob-havo havo namoz vaqtlari dollar kurs yevro rubl " +
            "foiz yarim oxirigacha rejim vibratsiya jim wifi bluetooth kir ishga tushir"
        ).split(" ")

    private val grammarRu = (
        "следующий предыдущий назад стоп продолжай громче тише что играет включи выключи фонарик " +
            "домой заблокируй экран который час заряд обучение помощь ответь возьми трубку отклони " +
            "прочитай сообщения напиши ответ помогите да нет отмена вниз вверх закрой открой все я в безопасности"
        ).split(" ")

    private val grammarTr = (
        "sonraki önceki onceki dur devam et sesi arttır arttir azalt bu hangi şarkı sarki feneri aç ac " +
            "kapat ana ekran ekranı ekrani kilitle saat kaç kac pil öğret ogret komutlar cevapla " +
            "reddet evet hayır hayir iptal aşağı yukarı asagi"
        ).split(" ")

    /** Telefondagi ilovalar nomlari (ilovani nomini aytib ochish uchun). VoiceService to'ldiradi. */
    @Volatile
    var extraWords: Set<String> = emptySet()

    /** Vosk'ga beriladigan cheklangan so'zlar ro'yxati (JSON). */
    fun grammarJson(lang: String): String {
        val words = LinkedHashSet<String>()
        words.addAll(when (lang) { "ru" -> grammarRu + RuPhrases.words; "tr" -> grammarTr; else -> grammarUz })
        words.addAll(extraWords)
        for (w in Store.wakeSet()) words.add(w)
        // Ruscha model kirillcha eshitadi: chaqiruv so'zini kirillchada ham beramiz.
        if (lang == "ru") words.addAll(listOf("клод", "клот", "клауд"))
        // O'rgatilgan variantlar: model sizning talaffuzingizni qanday eshitgan bo'lsa, o'sha so'zlar.
        for (k in Store.aliases().keys) for (w in k.split(" ")) if (w.isNotBlank()) words.add(w)
        words.addAll(Store.rawWords())
        val arr = org.json.JSONArray()
        for (w in words) arr.put(w)
        arr.put("[unk]")
        return arr.toString()
    }

    /** Faqat bitta-ikki so'zdan iborat "yopiq" buyruqlar: cheklangan tanuvchiga ishonsa bo'ladi. */
    fun isClosed(c: Cmd): Boolean =
        c == Cmd.Next || c == Cmd.Prev || c == Cmd.SwipeNext || c == Cmd.SwipePrev ||
            c == Cmd.Pause || c == Cmd.Play || c == Cmd.VolUp || c == Cmd.VolDown ||
            c == Cmd.NowPlaying || c == Cmd.TorchOn || c == Cmd.TorchOff || c == Cmd.Home ||
            c == Cmd.Lock || c == Cmd.CloseAll || c == Cmd.Teach || c == Cmd.Help ||
            c == Cmd.Time || c == Cmd.Battery || c == Cmd.Answer || c == Cmd.Reject ||
            c == Cmd.ReadMsg || c == Cmd.Reply || c == Cmd.Sos || c == Cmd.Safe ||
            c == Cmd.Repeat || c == Cmd.Slower || c == Cmd.Faster || c == Cmd.ReadScreen || c == Cmd.Where ||
            c == Cmd.Back || c == Cmd.Recents || c == Cmd.Notifs || c == Cmd.QuickSettings ||
            c == Cmd.Screenshot || c == Cmd.DateNow || c == Cmd.Weather || c == Cmd.Prayer ||
            c is Cmd.Currency || c is Cmd.Seek || c is Cmd.VolSet || c == Cmd.NoteRead ||
            c == Cmd.SetAdd || c == Cmd.SetAsk || c == Cmd.SetReset || c == Cmd.GymStop ||
            c is Cmd.GymCount || c is Cmd.GymRest

    /** Parserga beriladigan, tuzatilgan matn. */
    fun resolve(text: String): String {
        val tk = CommandParser.tokens(text)
        if (tk.isEmpty()) return ""
        val al = Store.aliases()
        // o'rgatilgan ibora bo'lmasa, tayyor ruscha aytilishlardan qidiramiz
        if (al[tk.joinToString(" ")] == null) RuPhrases.canon(tk)?.let { return it }

        // 1) butun ibora o'rgatilgan bo'lsa
        al[tk.joinToString(" ")]?.let { return it }

        // 2) alohida so'z o'rgatilgan bo'lsa (faqat bitta so'zga almashtiriladi)
        val replaced = tk.map { t ->
            val c = al[t]
            if (c != null && !c.contains(' ')) c else t
        }
        val s = replaced.joinToString(" ")
        if (CommandParser.parse(s) != Cmd.Unknown) return s

        // 3) bitta-ikkita harf xato bo'lsa, eng yaqin buyruq so'ziga
        return replaced.joinToString(" ") { fuzzyWord(it) }
    }

    private fun fuzzyWord(t: String): String {
        if (t.length < 4) return t
        if (vocab.any { t.startsWith(it) }) return t
        var best = t
        var bestScore = 0.0
        for (w in vocab) {
            val d = Text.levenshtein(t, w)
            val sc = 1.0 - d.toDouble() / maxOf(t.length, w.length)
            if (sc > bestScore) {
                bestScore = sc
                best = w
            }
        }
        return if (bestScore >= 0.74) best else t
    }

    private fun wakeMatches(x: String, wake: Set<String>): Boolean {
        for (w in wake) {
            if (x == w) return true
            val sc = 1.0 - Text.levenshtein(x, w).toDouble() / maxOf(x.length, w.length)
            if (sc >= 0.74) return true
        }
        return false
    }

    /** "Jarvis" so'zi oxirgi marta qaysi indeksda tugasini qaytaradi, topilmasa -1. */
    fun wakeEnd(tk: List<String>): Int {
        val wake = Store.wakeSet()
        for (i in tk.indices) {
            val a = Text.norm(tk[i])
            if (a in wake) return i
            if (a.length >= 4 && wakeMatches(a, wake)) return i
            if (i + 1 < tk.size) {
                val b = a + Text.norm(tk[i + 1])
                if (b.length >= 5 && wakeMatches(b, wake)) return i + 1
            }
        }
        return -1
    }
}
