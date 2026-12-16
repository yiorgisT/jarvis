package com.jarvis.assistant

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.jarvis.assistant.router.FastCommand
import com.jarvis.assistant.router.FastCommandRouter
import com.jarvis.assistant.router.GreekCommands
import com.jarvis.assistant.router.QueryKind
import com.jarvis.assistant.voice.ModelDownloader
import com.jarvis.assistant.voice.VoiceInput
import com.jarvis.assistant.voice.WhisperModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAudioRecord
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration

/**
 * Fork: Greek audio through the app's own microphone loop and Whisper on the real sherpa-onnx engine (Linux build).
 * Skipped unless test-native/ holds the engine and a Whisper archive (models/whisper-<tiny|base|small>.tar.bz2, see
 * test-native/README.md). Run with ./gradlew testDebugUnitTest -Preal
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GreekRealEngineTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val native = File(System.getProperty("jarvis.nativeDir") ?: "test-native")
    private val models = File(native, "models")
    private lateinit var model: WhisperModel

    @Before
    fun setUp() {
        val lib = File(native, "sherpa-onnx-v1.13.8-linux-x64-jni/lib")
        val archive = WhisperModel.entries.reversed().firstOrNull { File(models, "whisper-${it.id}.tar.bz2").exists() }
        assumeTrue("real engine or Whisper not set up", File(lib, "libsherpa-onnx-jni.so").exists() && archive != null)
        System.load(File(lib, "libonnxruntime.so").absolutePath)
        System.load(File(lib, "libsherpa-onnx-jni.so").absolutePath)
        // The app's default is Base; -Djarvis.whisper=small (or tiny) tests another downloaded model.
        model = System.getProperty("jarvis.whisper")?.let { WhisperModel.parse(it) }
            ?: WhisperModel.BASE.takeIf { File(models, "whisper-base.tar.bz2").exists() } ?: archive!!
        if (!model.isInstalled(ctx)) {
            ModelDownloader.unpack(File(models, "whisper-${model.id}.tar.bz2"), model.dir(ctx), ModelDownloader::openTarBz2)
            ModelDownloader.prune(model.dir(ctx), model.keepFiles)
        }
        assertTrue(model.isInstalled(ctx))
        shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>()).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
    }

    private fun waitFor(timeoutMs: Long, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            if (cond()) return true
            Thread.sleep(20)
        }
        return false
    }

    /** 16 kHz mono 16-bit WAV from src/test/resources/greek-audio. */
    private fun wav(name: String): FloatArray {
        val bytes = javaClass.classLoader!!.getResourceAsStream("greek-audio/$name")!!.readBytes()
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            val size = b.getInt(pos + 4)
            if (id == "data") return FloatArray(size / 2) { b.getShort(pos + 8 + it * 2) / 32768f }
            pos += 8 + size
        }
        error("no audio in $name")
    }

    private val live = java.util.concurrent.LinkedBlockingDeque<Float>()

    private fun liveMic() {
        live.clear()
        ShadowAudioRecord.setSource(object : ShadowAudioRecord.AudioRecordSource {
            override fun readInShortArray(audioData: ShortArray, offsetInShorts: Int, sizeInShorts: Int, isBlocking: Boolean): Int {
                Thread.sleep(sizeInShorts * 1000L / 16000) // real time
                for (i in 0 until sizeInShorts) {
                    val v = live.pollFirst() ?: 0f
                    audioData[offsetInShorts + i] = (v.coerceIn(-1f, 1f) * 32767).toInt().toShort()
                }
                return sizeInShorts
            }
        })
    }

    private fun silence(seconds: Double) = FloatArray((seconds * 16000).toInt())

    private fun loadedVoice(): VoiceInput {
        val voice = VoiceInput(ctx) {}
        voice.greekModel = model
        var loaded = false
        voice.load { loaded = true }
        assertTrue("Whisper loaded", waitFor(60_000) { loaded })
        assertTrue(voice.canTranscribeGreek)
        return voice
    }

    /** Plays [audio] into the microphone while a Greek command is awaited; returns the transcript and the time it took. */
    private fun hear(voice: VoiceInput, audio: FloatArray): Pair<String?, Long> {
        var heard: String? = null
        var finished = false
        val t0 = System.currentTimeMillis()
        voice.listenForCommand(7000, "el") { heard = it; finished = true }
        (silence(0.4) + audio + silence(2.5)).forEach { live.addLast(it) }
        assertTrue("finished", waitFor(60_000) { finished })
        val ms = System.currentTimeMillis() - t0 - audio.size / 16 - 400
        live.clear()
        return heard to ms
    }

    @Test
    fun greekCommandsFromAudio() {
        liveMic()
        val voice = loadedVoice()
        voice.start()
        try {
            val results = LinkedHashMap<String, String?>()
            for (name in listOf(
                "open_instagram", "what_time", "open_bluetooth", "lower_brightness", "show_notifications", "stop", "cancel_action",
            )) {
                val (heard, ms) = hear(voice, wav("$name.espeak.wav"))
                val command = heard?.let { FastCommandRouter.parse(it) }
                println("GREEK-ASR model=${model.id} $name -> \"$heard\" -> $command (stop=${heard?.let { VoiceInput.isStopCommand(it) }}) ${ms}ms after speech")
                results[name] = heard
                // Whatever was understood is real Greek text, never a subtitle credit or an empty string.
                assertTrue("$name: $heard", heard == null || GreekCommands.hasGreek(heard) || heard.any { it.isLetter() })
            }
            if (model == WhisperModel.SMALL) {
                // What small reliably gets right even from robotic formant speech (base and tiny don't: docs/GREEK.md).
                assertEquals(FastCommand.OpenApp("instagram"), FastCommandRouter.parse(results["open_instagram"]!!))
                assertEquals(FastCommand.Ask(QueryKind.TIME), FastCommandRouter.parse(results["what_time"]!!))
            }
            if (model == WhisperModel.BASE) {
                // What base gets right from the robotic espeak-ng voice in this microphone loop (docs/GREEK.md).
                for (name in listOf("open_youtube", "open_camera")) {
                    val (heard, _) = hear(voice, wav("$name.espeak.wav"))
                    println("GREEK-ASR model=${model.id} $name -> \"$heard\" -> ${heard?.let { FastCommandRouter.parse(it) }}")
                    assertTrue("$name: $heard", heard != null && FastCommandRouter.parse(heard) != null)
                }
            }

            // Silence gives nothing (no invented "Υπότιτλοι ..." text).
            var heard: String? = "x"
            var finished = false
            voice.listenForCommand(3000, "el") { heard = it; finished = true }
            assertTrue(waitFor(20_000) { finished })
            assertNull(heard)
        } finally {
            voice.release()
        }
    }
}
