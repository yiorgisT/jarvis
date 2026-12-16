package com.jarvis.assistant.voice

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import java.io.File

/**
 * Optional offline Greek speech recognition with OpenAI's multilingual Whisper, run by the same sherpa-onnx engine as
 * the wake word. Fork addition (yiorgisT/jarvis).
 *
 * Whisper is not a streaming model: the command is recorded until the user stops talking ([UtteranceCapture]) and then
 * transcribed in one go, so the answer comes about one decode-time later than with Google's recognizer. Measured on
 * this repository's synthetic Greek command set (scripts/greek-asr, see docs/GREEK.md), the small model is clearly the
 * most accurate and tiny/base make many errors; Google's el-GR recognizer therefore stays the default.
 */
enum class WhisperModel(
    val id: String,
    /** Download size and the files kept after unpacking (int8 only), for the settings screen. */
    val downloadMb: Int,
    val installedMb: Int,
    /** SHA-256 of the release archive: a changed or corrupted download is refused. */
    val sha256: String,
) {
    TINY("tiny", 111, 104, "c46116994e539aa165266d96b325252728429c12535eb9d8b6a2b10f129e66b1"),
    BASE("base", 198, 160, "911b2083efd7c0dca2ac3b358b75222660dc09fb716d64fbfc417ba6c99ff3de"),
    SMALL("small", 610, 375, "486a46afbb7ba798507190ffe02fea2dd726049af212e774537efac6afb210a6");

    val url get() = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-$id.tar.bz2"
    val encoder get() = "$id-encoder.int8.onnx"
    val decoder get() = "$id-decoder.int8.onnx"
    val tokens get() = "$id-tokens.txt"
    val keepFiles get() = setOf(encoder, decoder, tokens)

    fun dir(context: Context) = File(context.filesDir, "whisper-$id")
    fun isInstalled(context: Context) = keepFiles.all { File(dir(context), it).exists() }

    companion object {
        fun parse(id: String?): WhisperModel? = entries.firstOrNull { it.id == id }

        /** The installed model to use: the chosen one if installed, otherwise the most accurate one that is. */
        fun installed(context: Context, preferred: String?): WhisperModel? =
            parse(preferred)?.takeIf { it.isInstalled(context) } ?: entries.reversed().firstOrNull { it.isInstalled(context) }
    }
}

/** A loaded Whisper model. [transcribe] may take a second or more: call it off the main and microphone threads. */
class WhisperTranscriber private constructor(val model: WhisperModel, private val recognizer: OfflineRecognizer) {
    private val lock = Any()
    @Volatile private var released = false

    /** Greek text for 16 kHz mono [samples], or "" (also when the model failed). */
    fun transcribe(samples: FloatArray): String = synchronized(lock) {
        if (released || samples.isEmpty()) return ""
        return try {
            val stream = recognizer.createStream()
            try {
                stream.acceptWaveform(samples, VoiceInput.SAMPLE_RATE)
                recognizer.decode(stream)
                recognizer.getResult(stream).text.trim()
            } finally {
                stream.release()
            }
        } catch (e: Throwable) {
            Log.e(TAG, "Whisper failed", e)
            ""
        }
    }

    fun release() = synchronized(lock) {
        if (!released) { released = true; recognizer.release() }
    }

    companion object {
        private const val TAG = "Whisper"

        /** Loads [model]; throws if the files are missing or the engine cannot load them. */
        fun load(context: Context, model: WhisperModel): WhisperTranscriber {
            val dir = model.dir(context)
            val config = OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = VoiceInput.SAMPLE_RATE, featureDim = 80),
                modelConfig = OfflineModelConfig(
                    whisper = OfflineWhisperModelConfig(
                        encoder = File(dir, model.encoder).absolutePath,
                        decoder = File(dir, model.decoder).absolutePath,
                        language = "el",
                        task = "transcribe",
                    ),
                    tokens = File(dir, model.tokens).absolutePath,
                    numThreads = VOICE_THREADS,
                    modelType = "whisper",
                ),
            )
            return WhisperTranscriber(model, OfflineRecognizer(config = config))
        }
    }
}

/**
 * Decides when a spoken command recorded for Whisper is complete, from loudness alone (Whisper gives no partial text).
 * Pure logic. Feed it 100 ms blocks in order.
 */
class UtteranceCapture(
    private val silenceTimeoutMs: Long,
    private val endSilenceMs: Long = VoiceInput.END_OF_SPEECH_MS,
    private val maxMs: Long = MAX_MS,
    private val minSpeechMs: Long = 250,
) {
    enum class Decision { CONTINUE, DECODE, NOTHING }

    private val blocks = ArrayList<FloatArray>()
    private var totalMs = 0L
    private var speechMs = 0L
    private var lastSpeechEndMs = -1L

    val heardSpeech get() = speechMs >= minSpeechMs

    fun add(samples: FloatArray, speech: Boolean): Decision {
        val ms = samples.size * 1000L / VoiceInput.SAMPLE_RATE
        // Long silence before the first word is not kept: Whisper is slower on longer audio.
        if (speechMs == 0L && !speech && blocks.size >= LEAD_BLOCKS) blocks.removeAt(0)
        blocks += samples
        totalMs += ms
        if (speech) { speechMs += ms; lastSpeechEndMs = totalMs }
        return when {
            !heardSpeech && totalMs >= silenceTimeoutMs -> Decision.NOTHING
            totalMs >= maxMs -> if (heardSpeech) Decision.DECODE else Decision.NOTHING
            heardSpeech && totalMs - lastSpeechEndMs >= endSilenceMs -> Decision.DECODE
            else -> Decision.CONTINUE
        }
    }

    /** The recorded audio, with most of the trailing silence cut. */
    fun audio(): FloatArray {
        val keepMs = (lastSpeechEndMs + TAIL_MS).coerceAtMost(totalMs)
        val all = blocks.fold(FloatArray(0)) { acc, b -> acc + b }
        val dropMs = totalMs - keepMs
        val drop = (dropMs * VoiceInput.SAMPLE_RATE / 1000).toInt().coerceIn(0, all.size)
        return all.copyOf(all.size - drop)
    }

    companion object {
        /** Whisper reads at most 30 seconds at once. */
        const val MAX_MS = 28_000L
        private const val LEAD_BLOCKS = 5 // 0.5 s before speech
        private const val TAIL_MS = 400L
    }
}
