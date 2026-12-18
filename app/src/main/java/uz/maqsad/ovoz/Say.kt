package uz.maqsad.ovoz

/** Ovozli javoblar va o'rgatish iboralari (3 tilda). */
object Say {

    class TeachItem(val prompt: String, val canon: String, val wake: Boolean = false)

    private fun pick(lang: String, uz: String, ru: String, tr: String) =
        when (lang) { "ru" -> ru; "tr" -> tr; else -> uz }

    fun ack(lang: String) = pick(lang, "Eshitaman", "Слушаю", "Dinliyorum")
    fun again(lang: String) = pick(lang, "Tushunmadim, qaytaring", "Не понял, повторите", "Anlamadım, tekrar edin")
    fun ok(lang: String) = pick(lang, "Tayyor", "Готово", "Tamam")
    fun fail(lang: String) = pick(lang, "Bo'lmadi", "Не получилось", "Olmadı")
    fun more(lang: String) = pick(lang, "Yana", "Ещё", "Yine")

    fun teachStart(lang: String) = pick(
        lang,
        "O'rgatish boshlandi. Men aytganimni uch martadan ayting. To'xtatish uchun: bekor.",
        "Обучение началось. Повторяйте каждую фразу три раза. Для выхода скажите: отмена.",
        "Öğretme başladı. Her ifadeyi üç kez söyleyin. Çıkmak için: iptal."
    )

    fun teachDone(lang: String) = pick(
        lang, "O'rgatish tugadi. Rahmat.", "Обучение закончено. Спасибо.", "Öğretme bitti. Teşekkürler."
    )

    fun teachStopped(lang: String) = pick(
        lang, "O'rgatish to'xtatildi.", "Обучение остановлено.", "Öğretme durduruldu."
    )

    fun isCancel(tk: List<String>) = tk.any {
        it.startsWith("bekor") || it.startsWith("отмен") || it.startsWith("iptal")
    }

    fun time(lang: String, hhmm: String) = pick(lang, "Soat $hhmm", "Сейчас $hhmm", "Saat $hhmm")

    fun battery(lang: String, pct: Int) = pick(
        lang, "Batareya $pct foiz", "Заряд $pct процентов", "Pil yüzde $pct"
    )

    fun help(lang: String) = pick(
        lang,
        "Jarvis deng, keyin buyruq bering. Masalan: keyingi, oldingi, to'xta, davom et, ovozni oshir, " +
            "chiroqni yoq, telegramni och, onamga qo'ng'iroq qil, besh daqiqaga taymer qo'y, " +
            "bu qaysi musiqa, soat nechi, batareya, o'rgat.",
        "Скажите Джарвис, затем команду. Например: следующий, предыдущий, стоп, продолжай, громче, " +
            "включи фонарик, открой телеграм, позвони маме, таймер на пять минут, что играет, " +
            "который час, заряд, обучение.",
        "Jarvis deyin, sonra komut verin. Örneğin: sonraki, önceki, dur, devam et, sesi arttır, " +
            "feneri aç, telegram aç, anneyi ara, beş dakika zamanlayıcı, bu hangi şarkı, saat kaç, pil, öğret."
    )

    /** Natija matni muvaffaqiyatsizlik belgisini o'z ichiga oladimi. */
    private val failMarks = listOf(
        "topilmadi", "kerak", "yo'q", "Xato", "bo'lmadi", "tanilmadi", "Ruxsat", "o'zimni"
    )

    fun looksFailed(result: String) = failMarks.any { result.contains(it, ignoreCase = true) }

    /** Ekran uchun matnni ovozda aytiladigan matnga aylantiradi. */
    fun reply(lang: String, result: String): String {
        if (looksFailed(result)) {
            return if (lang == "uz") result.take(120) else fail(lang)
        }
        return if (lang == "uz") result.replace("♪", "").replace("«", "").replace("»", "").take(120)
        else ok(lang)
    }

    /** O'rgatiladigan so'zlar ro'yxati. canon - parser tushunadigan to'g'ri ibora. */
    fun teachItems(lang: String): List<TeachItem> = when (lang) {
        "ru" -> listOf(
            TeachItem("Джарвис", "", true),
            TeachItem("следующий", "следующий"),
            TeachItem("предыдущий", "предыдущий"),
            TeachItem("стоп", "стоп"),
            TeachItem("продолжай", "продолжай"),
            TeachItem("громче", "громче"),
            TeachItem("тише", "тише"),
            TeachItem("что играет", "что играет"),
            TeachItem("включи фонарик", "включи фонарик"),
            TeachItem("выключи фонарик", "выключи фонарик"),
            TeachItem("домой", "домой"),
            TeachItem("заблокируй экран", "заблокируй экран")
        )
        "tr" -> listOf(
            TeachItem("Jarvis", "", true),
            TeachItem("sonraki", "sonraki"),
            TeachItem("önceki", "onceki"),
            TeachItem("dur", "dur"),
            TeachItem("devam et", "devam et"),
            TeachItem("sesi arttır", "sesi arttir"),
            TeachItem("sesi azalt", "sesi azalt"),
            TeachItem("bu hangi şarkı", "bu hangi sarki"),
            TeachItem("feneri aç", "feneri ac"),
            TeachItem("feneri kapat", "feneri kapat"),
            TeachItem("ana ekran", "ana ekran"),
            TeachItem("ekranı kilitle", "ekrani kilitle")
        )
        else -> listOf(
            TeachItem("Jarvis", "", true),
            TeachItem("keyingi", "keyingi"),
            TeachItem("oldingi", "oldingi"),
            TeachItem("to'xta", "toxta"),
            TeachItem("davom et", "davom et"),
            TeachItem("ovozni oshir", "ovozni oshir"),
            TeachItem("ovozni pasaytir", "ovozni pasaytir"),
            TeachItem("bu qaysi musiqa", "bu qaysi musiqa"),
            TeachItem("chiroqni yoq", "chiroqni yoq"),
            TeachItem("chiroqni o'chir", "chiroqni ochir"),
            TeachItem("bosh ekran", "bosh ekran"),
            TeachItem("ekranni qulfla", "ekranni qulfla")
        )
    }

    fun teachPrompt(lang: String, item: TeachItem) = pick(
        lang, "${item.prompt}, deb ayting", "Скажите: ${item.prompt}", "Deyin: ${item.prompt}"
    )
}
