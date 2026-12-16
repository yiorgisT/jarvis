package com.jarvis.assistant

import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.jarvis.assistant.router.FastCommand
import com.jarvis.assistant.router.FastCommandRouter
import com.jarvis.assistant.router.GreekCommands
import com.jarvis.assistant.service.JarvisService
import com.jarvis.assistant.voice.AudioOut
import com.jarvis.assistant.voice.GreekPiper
import com.jarvis.assistant.voice.Kokoro
import com.jarvis.assistant.voice.ModelDownloader
import com.jarvis.assistant.voice.SpeechModel
import com.jarvis.assistant.voice.Speaker
import com.jarvis.assistant.voice.WakeModel
import com.jarvis.assistant.voice.WhisperModel
import com.jarvis.assistant.voice.WhisperTranscriber
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAudioRecord
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration

/**
 * Fork: the whole Greek voice pipeline in the real service, on the real sherpa-onnx engine (Linux build), with the
 * models a Greek user downloads in onboarding: the "Hey Jarvis" detector, Whisper Base and the Piper Greek voice; no
 * English speech recognition model. Greek audio is played into a simulated microphone in real time.
 *
 * Skipped unless test-native/ holds the engine and models/{kws,kokoro,whisper-base,piper-el}.tar.bz2 (Kokoro only
 * makes the English "Hey Jarvis" audio). Run with ./gradlew testDebugUnitTest -Preal
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GreekServiceRealEngineTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val native = File(System.getProperty("jarvis.nativeDir") ?: "test-native")
    private val models = File(native, "models")

    @Before
    fun setUp() {
        val lib = File(native, "sherpa-onnx-v1.13.8-linux-x64-jni/lib")
        val needed = listOf("kws", "kokoro", "whisper-base", "piper-el").map { File(models, "$it.tar.bz2") }
        assumeTrue("real engine or Greek models not set up", File(lib, "libsherpa-onnx-jni.so").exists() && needed.all { it.exists() })
        System.load(File(lib, "libonnxruntime.so").absolutePath)
        System.load(File(lib, "libsherpa-onnx-jni.so").absolutePath)
        org.robolectric.shadows.ShadowLog.stream = System.out
        ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE).edit().clear().commit()
        JarvisService.resetForTest()
        install()
    }

    private fun install() {
        if (!WakeModel.isInstalled(ctx)) {
            ModelDownloader.unpack(File(models, "kws.tar.bz2"), WakeModel.dir(ctx), ModelDownloader::openTarBz2)
            ModelDownloader.prune(WakeModel.dir(ctx), WakeModel.KEEP_FILES)
        }
        val base = WhisperModel.BASE
        if (!base.isInstalled(ctx)) {
            ModelDownloader.unpack(File(models, "whisper-base.tar.bz2"), base.dir(ctx), ModelDownloader::openTarBz2)
            ModelDownloader.prune(base.dir(ctx), base.keepFiles)
        }
        if (!GreekPiper.isInstalled(ctx)) ModelDownloader.unpack(File(models, "piper-el.tar.bz2"), GreekPiper.dir(ctx), ModelDownloader::openTarBz2)
        // Only to synthesise "Hey Jarvis"; Jarvis itself speaks Greek with Piper.
        if (!Kokoro.isInstalled(ctx)) ModelDownloader.unpack(File(models, "kokoro.tar.bz2"), Kokoro.modelDir(ctx), ModelDownloader::openTarBz2)
        // A Greek user without the English recognizer: Greek must not depend on it.
        SpeechModel.dir(ctx).deleteRecursively()
        assertTrue(WakeModel.isInstalled(ctx) && base.isInstalled(ctx) && GreekPiper.isInstalled(ctx))
        assertFalse(SpeechModel.isInstalled(ctx))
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

    private val kokoro by lazy {
        val dir = Kokoro.modelDir(ctx)
        OfflineTts(config = OfflineTtsConfig(model = OfflineTtsModelConfig(
            kokoro = OfflineTtsKokoroModelConfig(
                model = File(dir, "model.int8.onnx").path, voices = File(dir, "voices.bin").path,
                tokens = File(dir, "tokens.txt").path, dataDir = File(dir, "espeak-ng-data").path,
            ), numThreads = 2)))
    }

    private fun resample(x: FloatArray, from: Int): FloatArray {
        val ratio = from / 16000.0
        return FloatArray((x.size / ratio).toInt()) { i ->
            val p = i * ratio; val j = p.toInt(); val f = (p - j).toFloat()
            x[j] * (1 - f) + x[minOf(j + 1, x.size - 1)] * f
        }
    }

    private fun heyJarvis(): FloatArray = kokoro.generate("Hey Jarvis.", 5, 1.0f).let { resample(it.samples, it.sampleRate) }
    private fun silence(seconds: Double) = FloatArray((seconds * 16000).toInt())

    private val live = java.util.concurrent.LinkedBlockingDeque<Float>()
    private fun liveMic() {
        live.clear()
        ShadowAudioRecord.setSource(object : ShadowAudioRecord.AudioRecordSource {
            override fun readInShortArray(audioData: ShortArray, offsetInShorts: Int, sizeInShorts: Int, isBlocking: Boolean): Int {
                Thread.sleep(sizeInShorts * 1000L / 16000)
                for (i in 0 until sizeInShorts) {
                    val v = live.pollFirst() ?: 0f
                    audioData[offsetInShorts + i] = (v.coerceIn(-1f, 1f) * 32767).toInt().toShort()
                }
                return sizeInShorts
            }
        })
    }
    private fun speakIntoMic(vararg parts: FloatArray) = parts.forEach { p -> p.forEach { live.addLast(it) } }

    @Test
    fun wakeWordFollowUpAndMicButtonAllUseWhisperAndAnswerWithPiper() {
        liveMic()
        shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>()).grantPermissions(android.Manifest.permission.RECORD_AUDIO)
        val settings = Settings(ctx)
        settings.switchedOn = true
        settings.speechLanguage = "el" // as chosen in onboarding; recognizer and voice stay on "automatic"
        val controller = Robolectric.buildService(JarvisService::class.java).create().startCommand(0, 1)
        try {
            assertTrue("ready: ${JarvisService.status}", waitFor(60_000) { JarvisService.status.startsWith("Say") })

            // Strict: each path hands Whisper's Greek text (without the wake word) to the agent, and Piper answers.
            // Routing depends on how well Whisper base hears the robotic test voice, so it is counted, not required
            // on every path (base on espeak-ng: docs/GREEK.md).
            var routed = 0
            fun check(path: String, expected: FastCommand) {
                val task = JarvisService.lastTask!!
                val command = FastCommandRouter.parse(task)
                println("GREEK-SERVICE $path -> task=\"$task\" -> $command")
                assertTrue("$path: Greek text reached the agent: $task", GreekCommands.hasGreek(task))
                assertFalse("$path: wake word left in: $task", task.split(' ').take(3).any { GreekCommands.isWakeWord(it) })
                if (command == expected) routed++
            }

            // 1. Wake word, then a Greek command in the same breath.
            speakIntoMic(silence(0.3), heyJarvis(), silence(0.3), wav("open_youtube.espeak.wav"), silence(0.5))
            assertTrue("after wake word: ${JarvisService.lastTask}", waitFor(40_000) { JarvisService.lastTask != null })
            check("wake word", FastCommand.OpenApp("youtube"))
            assertTrue("result: ${JarvisService.lastResult}", waitFor(30_000) { JarvisService.lastResult != null })
            println("GREEK-SERVICE result=\"${JarvisService.lastResult}\"")

            // The reply is spoken in Greek by Piper; afterwards Jarvis listens for a follow-up without the wake word.
            assertTrue("follow-up listening: ${JarvisService.status}", waitFor(30_000) { JarvisService.status == "Listening…" })
            assertTrue("Piper spoke: ${AudioOut.lastSamplesPlayed}", AudioOut.lastSamplesPlayed > 0)

            // 2. Follow-up, no wake word.
            val first = JarvisService.lastTask
            speakIntoMic(silence(0.3), wav("open_camera.espeak.wav"), silence(0.5))
            assertTrue("follow-up: ${JarvisService.lastTask}", waitFor(40_000) { JarvisService.lastTask !== first })
            check("follow-up", FastCommand.OpenCamera)

            // 3. The mic button (ACTION_LISTEN) once Jarvis is idle again.
            assertTrue("idle: ${JarvisService.status}", waitFor(60_000) { JarvisService.status.startsWith("Say") })
            JarvisService.resetForTest()
            controller.withIntent(Intent(ctx, JarvisService::class.java).setAction(JarvisService.ACTION_LISTEN)).startCommand(0, 2)
            waitFor(1500) { false }
            speakIntoMic(wav("open_youtube.espeak.wav"), silence(0.5))
            assertTrue("mic button: ${JarvisService.lastTask}", waitFor(40_000) { JarvisService.lastTask != null })
            check("mic button", FastCommand.OpenApp("youtube"))
            println("GREEK-SERVICE routed $routed of 3")
            assertTrue("routed $routed of 3", routed >= 2)
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun piperSpeaksGreekThatWhisperUnderstands() {
        val whisper = WhisperTranscriber.load(ctx, WhisperModel.BASE)
        try {
            for (text in listOf("Άνοιξε την κάμερα.", "Η ώρα είναι δέκα και μισή.", "Δεν βρήκα το Instagram σε αυτό το κινητό.")) {
                val audio = GreekPiper.synthesize(ctx, text)
                assertTrue("Piper made audio for $text", audio != null && audio.size > GreekPiper.SAMPLE_RATE / 2)
                val rms = kotlin.math.sqrt(audio!!.fold(0.0) { a, x -> a + x * x } / audio.size)
                val heard = whisper.transcribe(audio)
                println("GREEK-TTS \"$text\" -> ${audio.size * 1000 / GreekPiper.SAMPLE_RATE} ms, rms=${"%.3f".format(rms)} -> Whisper base: \"$heard\"")
                assertTrue(rms > 0.01)
                assertTrue("Whisper heard Greek in Piper's speech: $heard", GreekCommands.hasGreek(heard))
            }
        } finally {
            whisper.release()
        }

        // Through Jarvis's speaker, with the Greek voice on "automatic": Piper plays it.
        Settings(ctx).speechLanguage = "el"
        var done = false
        Speaker(ctx).speak("Η ώρα είναι 10:30.") { done = true }
        assertTrue("spoken", waitFor(30_000) { done })
        println("GREEK-TTS speaker played ${AudioOut.lastSamplesPlayed} samples")
        assertTrue(AudioOut.lastSamplesPlayed > Kokoro.SAMPLE_RATE / 2)
    }
}
