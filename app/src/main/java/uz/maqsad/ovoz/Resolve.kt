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
        "batareya", "vaqt", "qaysi", "kuylayapti", "chalinayapti", "telefon",
        // ruscha
        "следующий", "предыдущий", "назад", "продолжай", "громче", "тише", "фонарик",
        "закрой", "открой", "заблокируй", "экран", "домой", "музыка", "позвони",
        // turkcha
        "sonraki", "onceki", "devam", "fener", "kapat", "kilitle", "ses", "muzik"
    )

    /** Parserga beriladigan, tuzatilgan matn. */
    fun resolve(text: String): String {
        val tk = CommandParser.tokens(text)
        if (tk.isEmpty()) return ""
        val al = Store.aliases()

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
