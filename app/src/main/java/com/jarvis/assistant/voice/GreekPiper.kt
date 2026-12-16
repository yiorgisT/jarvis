package com.jarvis.assistant.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Greek on-device voice (fork addition): Piper's "el_GR-rapunzelina-low" VITS model, run by the same sherpa-onnx engine
 * as Kokoro. Downloaded on request from the sherpa-onnx model releases, never bundled.
 *
 * Licence: Piper is MIT; this voice was trained on the CSS10 Greek dataset (CC0) but fine-tuned from Piper's US-English
 * "ryan" voice, whose dataset is CC BY-NC-SA 4.0. Its use is therefore best treated as non-commercial (see docs/GREEK.md).
 */
object GreekPiper {
    private const val TAG = "GreekPiper"
    const val URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-el_GR-rapunzelina-low.tar.bz2"
    /** SHA-256 of the release archive: a changed or corrupted download is refused. */
    const val SHA256 = "bb868070a9ba0d7220b3d7c9291a998c2f60accdb73525bd63b8751b86dd4839"
    const val DOWNLOAD_MB = 67
    const val INSTALLED_MB = 82
    const val MODEL = "el_GR-rapunzelina-low.onnx"
    /** The model makes 16 kHz audio. */
    const val SAMPLE_RATE = 16000
    private const val IDLE_UNLOAD_MS = 600_000L
    private const val RETRY_LOAD_MS = 60_000L

    fun dir(context: Context) = File(context.filesDir, "piper-el")
    fun isInstalled(context: Context): Boolean {
        val d = dir(context)
        return File(d, MODEL).exists() && File(d, "tokens.txt").exists() && File(d, "espeak-ng-data/phontab").exists()
    }

    private val worker = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "piper-el").apply { priority = Thread.MAX_PRIORITY } }
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var tts: OfflineTts? = null
    private var unloadTask: java.util.concurrent.ScheduledFuture<*>? = null
    @Volatile private var failedAt = 0L

    /** The last error, for Settings. */
    @Volatile var lastError: String? = null
        private set

    /** True for a while after the model failed to load, so the caller uses Android's voice instead. */
    val failed get() = failedAt != 0L && SystemClock.elapsedRealtime() - failedAt < RETRY_LOAD_MS

    fun warmUp(context: Context) {
        val app = context.applicationContext
        if (!isInstalled(app) || failed) return
        worker.execute { engine(app); scheduleUnload() }
    }

    /**
     * Speaks [text], cutting off anything being said. [onDone] runs on the main thread when playback ends (not when it
     * was interrupted); [onFailed] instead when no audio could be made, so the caller can use another voice.
     */
    fun speak(context: Context, text: String, speed: Float, onDone: () -> Unit, onFailed: () -> Unit) {
        val app = context.applicationContext
        lastError = null
        val ticket = AudioOut.interrupt()
        worker.execute {
            var played = 0
            try {
                val engine = engine(app) ?: throw IllegalStateException("Greek voice unavailable")
                val out = AudioOut.Playback(ticket)
                val t0 = SystemClock.elapsedRealtime()
                // One sentence at a time: the first is heard while the next is made.
                for (piece in SpeechChunks.split(text)) {
                    if (!AudioOut.isCurrent(ticket)) break
                    val audio = engine.generate(piece, 0, speed.coerceIn(0.5f, 2f))
                    if (!out.write(toOutputRate(audio.samples, audio.sampleRate))) break
                    played += audio.samples.size
                }
                out.finish()
                Log.i(TAG, "spoke ${text.length} chars, made in ${SystemClock.elapsedRealtime() - t0} ms incl. playback")
            } catch (e: Throwable) { // native errors included: never crash, let another voice speak
                Log.e(TAG, "speak failed", e)
                lastError = "Speaking failed: $e"
            } finally {
                scheduleUnload()
            }
            if (AudioOut.isCurrent(ticket)) main.post(if (played == 0) onFailed else onDone)
        }
    }

    /** Speech for [text] at the model's rate, or null if the voice is unavailable (tests, previews). Blocking. */
    fun synthesize(context: Context, text: String, speed: Float = 1f): FloatArray? {
        val engine = engine(context.applicationContext) ?: return null
        return runCatching { engine.generate(text, 0, speed).samples }.getOrNull()
    }

    fun stop() = AudioOut.stop()

    /** Frees the model now (low memory). */
    fun unload() {
        worker.execute { unloadTask?.cancel(false); tts?.release(); tts = null }
    }

    /** Linear resampling to the speaker output's rate. */
    private fun toOutputRate(x: FloatArray, from: Int): FloatArray {
        val to = Kokoro.SAMPLE_RATE // AudioOut plays at Kokoro's rate
        if (from == to || x.isEmpty()) return x
        val ratio = from.toDouble() / to
        val n = (x.size / ratio).toInt()
        return FloatArray(n) { i ->
            val pos = i * ratio
            val j = pos.toInt()
            val f = (pos - j).toFloat()
            val a = x[j.coerceAtMost(x.size - 1)]
            val b = x[(j + 1).coerceAtMost(x.size - 1)]
            a + (b - a) * f
        }
    }

    @Synchronized
    private fun engine(context: Context): OfflineTts? {
        tts?.let { return it }
        if (failed || !isInstalled(context)) return null
        return try {
            val d = dir(context)
            val t0 = SystemClock.elapsedRealtime()
            OfflineTts(
                config = OfflineTtsConfig(
                    model = OfflineTtsModelConfig(
                        vits = OfflineTtsVitsModelConfig(
                            model = File(d, MODEL).absolutePath,
                            tokens = File(d, "tokens.txt").absolutePath,
                            dataDir = File(d, "espeak-ng-data").absolutePath,
                        ),
                        numThreads = VOICE_THREADS,
                    ),
                ),
            ).also {
                tts = it
                Log.i(TAG, "loaded in ${SystemClock.elapsedRealtime() - t0} ms")
            }
        } catch (e: Throwable) {
            Log.e(TAG, "load failed", e)
            lastError = "Loading failed: $e"
            failedAt = SystemClock.elapsedRealtime().coerceAtLeast(1L)
            null
        }
    }

    private fun scheduleUnload() {
        unloadTask?.cancel(false)
        unloadTask = worker.schedule({ tts?.release(); tts = null }, IDLE_UNLOAD_MS, TimeUnit.MILLISECONDS)
    }
}
