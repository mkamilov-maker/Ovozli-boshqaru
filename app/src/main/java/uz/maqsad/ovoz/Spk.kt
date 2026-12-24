package uz.maqsad.ovoz

import org.json.JSONObject

/** Ovoz izi (speaker vector) bilan ishlash: Vosk natijasidan olish va solishtirish. */
object Spk {

    fun vector(json: String?): FloatArray? {
        if (json == null) return null
        return try {
            val a = JSONObject(json).optJSONArray("spk") ?: return null
            if (a.length() < 8) return null
            FloatArray(a.length()) { a.getDouble(it).toFloat() }
        } catch (e: Exception) {
            null
        }
    }

    fun frames(json: String?): Int {
        if (json == null) return 0
        return try {
            JSONObject(json).optInt("spk_frames", 0)
        } catch (e: Exception) {
            0
        }
    }

    private fun norm(a: FloatArray): Double {
        var s = 0.0
        for (x in a) s += x.toDouble() * x
        return Math.sqrt(s)
    }

    /** Kosinus masofasi: 0 = bir xil, 1 = mutlaqo boshqa. */
    fun cosDist(a: FloatArray, b: FloatArray): Double {
        if (a.size != b.size) return 1.0
        var dot = 0.0
        for (i in a.indices) dot += a[i].toDouble() * b[i]
        val d = norm(a) * norm(b)
        if (d == 0.0) return 1.0
        return 1.0 - dot / d
    }

    /** Har bir vektorni birlikka keltirib, o'rtachasini oladi. */
    fun mean(list: List<FloatArray>): FloatArray {
        require(list.isNotEmpty()) { "Ovoz namunalari bo'sh" }
        val n = list[0].size
        require(n > 0 && list.all { it.size == n }) { "Ovoz vektorlari o'lchami mos emas" }
        val out = FloatArray(n)
        for (v in list) {
            val nv = norm(v)
            if (nv == 0.0) continue
            for (i in 0 until n) out[i] += (v[i] / nv).toFloat()
        }
        for (i in 0 until n) out[i] = out[i] / list.size
        return out
    }
}
