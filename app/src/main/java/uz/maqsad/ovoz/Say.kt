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
        "${Store.wakeWord} deng, keyin buyruq bering. Masalan: keyingi, oldingi, to'xta, davom et, ovozni oshir, " +
            "chiroqni yoq, telegramni och, onamga qo'ng'iroq qil, besh daqiqaga taymer qo'y, " +
            "bu qaysi musiqa, soat nechi, batareya, o'rgat, youtubeda qo'shiq qidir, skrinshot, ortga qayt, oxirgi ilovalar, ertalab oltiga budilnik qo'y, xabarni o'qi, javob yoz, qo'ng'iroqni ko'tar, Alisherga xabar yoz, telegramdan Alisherga xabar yoz, yordam, men xavfsizman, takrorla, sekinroq gapir, tezroq gapir, ekranda nima bor, qayerdaman, Alisherga xabar yoz, pastga aylantir. " +
            "Yangi: dam olish to'qson soniya, o'n marta sanab ber, set qo'sh, eslatma yoz, yozuvlarni o'qi, ob-havo, namoz vaqtlari, dollar kursi, bugun nechanchi sana, o'n soniya oldinga, ovozni yarimga qo'y, jim rejim, wifi. Ilovani faqat nomini aytib ham ochsa bo'ladi. Qo'ng'iroq paytida: uz.",
        "Скажите Джарвис, затем команду. Например: следующий, предыдущий, стоп, продолжай, громче, " +
            "включи фонарик, открой телеграм, позвони маме, возьми трубку, сбрось, таймер на пять минут, что играет, " +
            "который час, заряд, обучение, прочитай сообщения, напиши ответ, где я, что на экране, " +
            "повтори, говори медленнее, говори быстрее, погода, намаз, курс доллара, какое сегодня число, " +
            "отдых девяносто секунд, заметки, перемотай назад на десять секунд, поставь будильник, скриншот, помогите.",
        "Jarvis deyin, sonra komut verin. Örneğin: sonraki, önceki, dur, devam et, sesi arttır, " +
            "feneri aç, telegram aç, anneyi ara, beş dakika zamanlayıcı, bu hangi şarkı, saat kaç, pil, öğret."
    )

    /**
     * O'zbek lotin matnini turkcha imloga o'tkazadi: turkcha ovoz uni to'g'ri o'qiydi.
     * sh->ş, ch->ç, g'->ğ, o'->o, j->c, x->h, q->k, apostrof olib tashlanadi.
     */
    fun toTurkishReading(text: String): String {
        var s = text.lowercase()
        s = s.replace(Regex("[ʻʼ’`‘]"), "'")
        s = s.replace("sh", "ş").replace("ch", "ç")
        s = s.replace("g'", "ğ").replace("o'", "o")
        s = s.replace("'", "")
        return s.replace('j', 'c').replace('x', 'h').replace('q', 'k')
    }

    fun msgFrom(lang: String, who: String) = pick(lang, "$who yozdi", "$who пишет", "$who yazdı")

    fun noMsg(lang: String) = pick(lang, "Yangi xabar yo'q", "Новых сообщений нет", "Yeni mesaj yok")
    fun noReply(lang: String) = pick(
        lang, "Javob beradigan xabar topilmadi", "Нет сообщения для ответа", "Yanıtlanacak mesaj yok"
    )
    fun replyPrompt(lang: String, who: String) = pick(
        lang, "$who ga javob. Javobingizni ayting", "Ответ для $who. Говорите", "$who için yanıt. Söyleyin"
    )
    fun confirmSend(lang: String, text: String) = pick(
        lang, "Yuboraymi: $text. Ha yoki yo'q?", "Отправить: $text. Да или нет?",
        "Göndereyim mi: $text. Evet mi hayır mı?"
    )
    fun sent(lang: String) = pick(lang, "Yuborildi", "Отправлено", "Gönderildi")
    fun cancelled(lang: String) = pick(lang, "Bekor qilindi", "Отменено", "Iptal edildi")
    fun saved(lang: String) = pick(lang, "Saqlandi", "Сохранено", "Kaydedildi")
    fun sosNone(lang: String) = pick(
        lang,
        "Favqulodda kontakt yo'q. Ilovada favqulodda yordam sozlamalarini oching",
        "Нет экстренных контактов. Откройте настройки экстренной помощи в приложении",
        "Acil kişi yok. Uygulamada acil yardım ayarlarını açın"
    )
    fun sosStart(lang: String, name: String) = pick(
        lang,
        "Yordam chaqirilmoqda. Bekor qilish uchun yo'q deng",
        "Вызываю помощь. Для отмены скажите нет",
        "Yardım çağrılıyor. İptal için hayır deyin"
    )
    fun composePrompt(lang: String, who: String) = pick(
        lang, "$who ga xabar. Nima deb yozay?", "Сообщение для $who. Что написать?", "$who için mesaj. Ne yazayım?"
    )
    fun ready(lang: String) = pick(
        lang, "Tayyorman. Buyruq bering", "Готов. Говорите команду", "Hazırım. Komut verin"
    )
    fun enrollStart(lang: String) = pick(
        lang,
        "Ovoz izingizni o'rgataman. Oltita uzunroq gap ayting. Masalan: bugun havo juda yaxshi, men ishga ketyapman",
        "Запоминаю ваш голос. Скажите шесть длинных фраз. Например: сегодня очень хорошая погода, я иду на работу",
        "Sesinizi öğreniyorum. Altı uzun cümle söyleyin. Örneğin: bugün hava çok güzel, işe gidiyorum"
    )
    fun enrollLonger(lang: String) = pick(
        lang, "Qisqa bo'ldi. Uzunroq gapiring", "Слишком коротко. Говорите длиннее", "Kısa oldu. Daha uzun konuşun"
    )
    fun enrollDone(lang: String) = pick(
        lang,
        "Ovoz izingiz saqlandi. Endi faqat sizning ovozingizga javob beraman",
        "Голос сохранён. Теперь я отвечаю только вам",
        "Sesiniz kaydedildi. Artık sadece sizi dinleyeceğim"
    )
    fun enrollStopped(lang: String) = pick(
        lang, "Ovoz izi saqlanmadi", "Голос не сохранён", "Ses kaydedilmedi"
    )
    fun sosNameAsk(lang: String) = pick(
        lang,
        "Kimni favqulodda kontakt qilay? Masalan: favqulodda kontakt Ona",
        "Кого сделать экстренным контактом? Например: экстренный контакт мама",
        "Kimi acil kişi yapayım? Örneğin: acil kişi anne"
    )
    fun sosConfirm(lang: String, name: String) = pick(
        lang,
        "Favqulodda kontakt: $name. Saqlaymi? Ha yoki yo'q?",
        "Экстренный контакт: $name. Сохранить? Да или нет?",
        "Acil kişi: $name. Kaydedeyim mi? Evet mi hayır mı?"
    )
    fun contactNotFound(lang: String, name: String) = pick(
        lang, "Kontakt topilmadi: $name", "Контакт не найден: $name", "Kişi bulunamadı: $name"
    )
    fun safeDone(lang: String) = pick(
        lang, "Yaxshi, hammaga xabar yuborildi: xavfsizsiz",
        "Хорошо, всем сообщено, что вы в безопасности", "Tamam, herkese güvende olduğunuz bildirildi"
    )
    fun incoming(lang: String, who: String) = pick(
        lang,
        "Qo'ng'iroq: $who. Ko'tar yoki rad et, deng",
        "Звонок: $who. Скажите: возьми или отклони",
        "Arama: $who. Cevapla veya reddet deyin"
    )

    fun isYes(tk: List<String>) = tk.any {
        it in setOf("ha", "xa", "xop", "hop", "yubor", "yuboring", "да", "давай", "evet", "tamam") ||
            it.startsWith("yubor") || it.startsWith("отправ") || it.startsWith("gonder")
    }

    fun isNo(tk: List<String>) = tk.any {
        it.startsWith("yoq") || it.startsWith("bekor") || it.startsWith("нет") ||
            it.startsWith("отмен") || it.startsWith("hayir") || it.startsWith("iptal") ||
            it.startsWith("yuborma")
    }

    /** Natija matni muvaffaqiyatsizlik belgisini o'z ichiga oladimi. */
    private val failMarks = listOf(
        "topilmadi", "kerak", "yo'q", "Xato", "bo'lmadi", "tanilmadi", "Ruxsat", "o'zimni"
    )

    fun looksFailed(result: String) = failMarks.any { result.contains(it, ignoreCase = true) }

    /** Ekran uchun matnni ovozda aytiladigan matnga aylantiradi. */
    fun reply(lang: String, result: String): String {
        val clean = result.replace("♪", "").replace("«", "").replace("»", "")
        if (lang == "uz") return clean.take(120)
        if (lang == "ru") {
            val t = Tr.t(clean)
            if (t != clean || clean.any { it in 'а'..'я' }) return t.take(160)
        }
        return if (looksFailed(result)) fail(lang) else ok(lang)
    }

    /** O'rgatiladigan so'zlar ro'yxati. canon - parser tushunadigan to'g'ri ibora. */
    fun teachItems(lang: String): List<TeachItem> = when (lang) {
        "ru" -> listOf(
            TeachItem(if (Store.wakeWord == "Klod") "Клод" else "Джарвис", "", true),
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
            TeachItem(if (Store.wakeWord == "Klod") "Klod" else "Jarvis", "", true),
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
            TeachItem(Store.wakeWord, "", true),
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
