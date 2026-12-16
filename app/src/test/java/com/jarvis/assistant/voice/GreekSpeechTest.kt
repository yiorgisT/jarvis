package com.jarvis.assistant.voice

import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import com.jarvis.assistant.voice.UtteranceCapture.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale

/** Fork: end-of-speech detection for Whisper and the choice of Android's Greek voice. */
@RunWith(RobolectricTestRunner::class)
class GreekSpeechTest {
    private val block = FloatArray(1600) // 100 ms

    private fun feed(c: UtteranceCapture, ms: Int, speech: Boolean): Decision {
        var d = Decision.CONTINUE
        repeat(ms / 100) { d = c.add(block, speech); if (d != Decision.CONTINUE) return d }
        return d
    }

    @Test fun silenceOnlyEndsWithNothing() {
        val c = UtteranceCapture(silenceTimeoutMs = 3000)
        assertEquals(Decision.NOTHING, feed(c, 3000, speech = false))
    }

    @Test fun speechThenPauseIsDecoded() {
        val c = UtteranceCapture(silenceTimeoutMs = 3000, endSilenceMs = 800)
        assertEquals(Decision.CONTINUE, feed(c, 500, speech = false))
        assertEquals(Decision.CONTINUE, feed(c, 1200, speech = true))
        assertEquals(Decision.CONTINUE, feed(c, 400, speech = false)) // a short pause inside the sentence
        assertEquals(Decision.CONTINUE, feed(c, 300, speech = true))
        assertEquals(Decision.DECODE, feed(c, 800, speech = false))
        // Leading silence is cut to half a second and the trailing silence mostly removed.
        assertTrue(c.audio().size <= (500 + 1900 + 400) * 16)
    }

    @Test fun aClickIsNotSpeech() {
        val c = UtteranceCapture(silenceTimeoutMs = 2000, endSilenceMs = 800)
        feed(c, 100, speech = true)
        assertEquals(Decision.NOTHING, feed(c, 2000, speech = false))
    }

    @Test fun longSpeechIsCutForWhisper() {
        val c = UtteranceCapture(silenceTimeoutMs = 3000, maxMs = 5000)
        assertEquals(Decision.DECODE, feed(c, 5000, speech = true))
    }

    @Test fun whisperModels() {
        assertEquals(WhisperModel.SMALL, WhisperModel.parse("small"))
        assertNull(WhisperModel.parse("large"))
        for (m in WhisperModel.entries) assertEquals(64, m.sha256.length)
    }

    private fun v(name: String, tag: String, quality: Int = Voice.QUALITY_NORMAL, network: Boolean = false, installed: Boolean = true) =
        Voice(name, Locale.forLanguageTag(tag), quality, Voice.LATENCY_NORMAL, network,
            if (installed) emptySet() else setOf(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))

    @Test fun picksAnInstalledGreekVoice() {
        val greek = Locale.forLanguageTag("el-GR")
        val voices = listOf(
            v("en-us-x-1", "en-US", Voice.QUALITY_VERY_HIGH),
            v("el-gr-x-net", "el-GR", Voice.QUALITY_VERY_HIGH, network = true),
            v("el-gr-x-missing", "el-GR", Voice.QUALITY_VERY_HIGH, installed = false),
            v("el-gr-x-local", "el-GR", Voice.QUALITY_HIGH),
            v("el-cy-x-local", "el-CY", Voice.QUALITY_VERY_HIGH),
        )
        assertEquals("el-gr-x-local", SystemVoice.bestVoice(voices, greek)?.name)
        assertEquals("el-cy-x-local", SystemVoice.bestVoice(voices.filter { it.locale.country != "GR" }, greek)?.name)
        assertNull(SystemVoice.bestVoice(voices.take(1), greek))
    }
}
