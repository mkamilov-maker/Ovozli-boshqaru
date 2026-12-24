package uz.maqsad.ovoz

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.SystemClock
import org.vosk.Model
import org.vosk.Recognizer

/**
 * Mikrofondan o'qib, bir vaqtda ikkita Vosk tanuvchiga beradi:
 * - erkin (har qanday so'z),
 * - cheklangan (faqat buyruq so'zlari ro'yxati; buyruqlarda ancha aniq).
 * Natija: onFinal(erkinJson, cheklanganJson). Callback'lar fon oqimida chaqiriladi.
 */
class MicLoop(
    model: Model,
    grammar: String?,
    private val gain: Float,
    private val onFinal: (String, String?) -> Unit,
    private val onPartial: (String) -> Unit,
    private val onFail: (String) -> Unit,
    spk: org.vosk.SpeakerModel? = null
) {
    private val rate = 16000
    private val free = Recognizer(model, rate.toFloat()).also {
        it.setWords(true)
        if (spk != null) it.setSpeakerModel(spk)
    }
    private val gram: Recognizer? = if (grammar == null) null else try {
        Recognizer(model, rate.toFloat(), grammar).also { it.setWords(true) }
    } catch (e: Exception) {
        null
    }

    @Volatile
    private var running = false

    @Volatile
    private var paused = false

    private var closed = false
    private var thread: Thread? = null

    @Synchronized
    fun start() {
        if (closed || thread != null) return
        running = true
        thread = Thread {
            try {
                loop()
            } finally {
                closeRecognizers()
            }
        }.also { it.start() }
    }

    fun setPause(p: Boolean) {
        paused = p
    }

    // Faqat worker tugagach yoki hali boshlanmaganda yopiladi.
    @Synchronized
    private fun closeRecognizers() {
        if (closed) return
        closed = true
        runCatching { free.close() }
        runCatching { gram?.close() }
    }

    fun stop() {
        val worker: Thread?
        synchronized(this) {
            running = false
            worker = thread
            if (worker == null) {
                closeRecognizers()
                return
            }
        }
        if (worker === Thread.currentThread()) return
        // Recognizer va model yopilishidan oldin worker tugashini kutamiz.
        var interrupted = false
        while (worker!!.isAlive) {
            try { worker.join() } catch (_: InterruptedException) { interrupted = true }
        }
        if (interrupted) Thread.currentThread().interrupt()
    }

    fun shutdown() = stop()

    private fun loop() {
        var rec: AudioRecord? = null
        val effects = ArrayList<android.media.audiofx.AudioEffect>()
        try {
            val minBuf = AudioRecord.getMinBufferSize(
                rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) {
                onFail("Mikrofon bufer xatosi")
                return
            }
            rec = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, rate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, rate)
            )
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                onFail("Mikrofonni ochib bo'lmadi (boshqa ilova band qilgan bo'lishi mumkin)")
                return
            }
            val sid = rec.audioSessionId
            runCatching { if (Store.agc && AutomaticGainControl.isAvailable()) AutomaticGainControl.create(sid)?.let { it.enabled = true; effects.add(it) } }
            runCatching { if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(sid)?.let { it.enabled = true; effects.add(it) } }
            runCatching { if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(sid)?.let { it.enabled = true; effects.add(it) } }

            rec.startRecording()
            val buf = ShortArray(1600) // 100 ms
            var wasPaused = false
            var lastGram: String? = null
            var lastGramTime = 0L

            while (running) {
                if (paused) {
                    if (!wasPaused) {
                        runCatching { rec.stop() }
                        free.reset()
                        gram?.reset()
                        lastGram = null
                        wasPaused = true
                    }
                    Thread.sleep(40)
                    continue
                }
                if (wasPaused) {
                    rec.startRecording()
                    wasPaused = false
                }
                val n = rec.read(buf, 0, buf.size, AudioRecord.READ_NON_BLOCKING)
                if (n < 0) {
                    if (running) onFail("Mikrofon o'qishda xato ($n)")
                    return
                }
                if (n == 0) { Thread.sleep(10); continue }

                if (gain != 1f) {
                    for (i in 0 until n) {
                        val v = (buf[i] * gain).toInt()
                        buf[i] = v.coerceIn(-32768, 32767).toShort()
                    }
                }

                val freeDone = free.acceptWaveForm(buf, n)
                val gramDone = gram?.acceptWaveForm(buf, n) ?: false
                if (gramDone) {
                    lastGram = gram?.result
                    lastGramTime = SystemClock.elapsedRealtime()
                }
                if (freeDone) {
                    val fr = free.result
                    var g: String? = null
                    if (gram != null) {
                        val fresh = lastGram != null && SystemClock.elapsedRealtime() - lastGramTime < 3000
                        if (fresh) {
                            g = lastGram
                        } else {
                            g = gram.finalResult
                            gram.reset()
                        }
                    }
                    lastGram = null
                    onFinal(fr, g)
                } else {
                    onPartial(free.partialResult)
                }
            }
        } catch (e: Exception) {
            if (running) onFail("Eshitishda xato: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            for (e in effects) runCatching { e.release() }
            runCatching { rec?.stop() }
            runCatching { rec?.release() }
        }
    }
}
