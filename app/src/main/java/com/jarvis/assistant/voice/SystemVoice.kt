package com.jarvis.assistant.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Android's built-in text-to-speech. Completion callbacks run on the main thread. */
class SystemVoice(context: Context) : VoiceEngine {
    private val main = Handler(Looper.getMainLooper())
    private val pending = ConcurrentHashMap<String, () -> Unit>()
    private var initDone = false
    private var ready = false
    private var generation = 0
    var playbackFailed = false
        private set
    private val queued = mutableListOf<Pair<String, () -> Unit>>()

    /** The language to speak in. Left unset, Android uses its default voice, which on a phone set to Hindi is a Hindi voice. */
    @Volatile var locale: Locale? = null
    private var appliedLocale: Locale? = null

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        main.post {
            initDone = true
            ready = status == TextToSpeech.SUCCESS
            queued.forEach { (t, cb) -> if (ready) speak(t, cb) else { playbackFailed = true; cb() } }
            queued.clear()
        }
    }

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) = finish(utteranceId)
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = finish(utteranceId, failed = true)
            override fun onError(utteranceId: String?, errorCode: Int) = finish(utteranceId, failed = true)
        })
    }

    private fun finish(id: String?, failed: Boolean = false) {
        val cb = id?.let { pending.remove(it) } ?: return
        main.post { playbackFailed = failed; cb() }
    }

    override fun speak(text: String, onDone: () -> Unit) {
        val ticket = generation
        main.post {
            if (generation != ticket) return@post
            playbackFailed = false
            if (!initDone) { queued += text to onDone; return@post }
            if (!ready) { playbackFailed = true; onDone(); return@post }
            locale?.takeIf { it != appliedLocale }?.let { wanted ->
                appliedLocale = wanted
                // Fork: pick the best installed voice for the language (Greek: an offline el-GR voice if there is one).
                val voice = runCatching { bestVoice(tts.voices.orEmpty(), wanted) }.getOrNull()
                if (voice != null && runCatching { tts.setVoice(voice) }.getOrDefault(TextToSpeech.ERROR) == TextToSpeech.SUCCESS) {
                    missingLanguage = null
                } else if (tts.isLanguageAvailable(wanted) >= TextToSpeech.LANG_AVAILABLE) {
                    tts.language = wanted
                    missingLanguage = null
                } else {
                    missingLanguage = wanted
                }
            }
            val id = UUID.randomUUID().toString()
            pending[id] = onDone
            if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.ERROR) finish(id, failed = true)
        }
    }

    /** Set when the last language asked for has no voice installed (Android then speaks with its default voice). */
    @Volatile var missingLanguage: Locale? = null
        private set

    /** Stops speaking. Callbacks for the interrupted speech are dropped. */
    fun stop() {
        generation++
        pending.clear()
        queued.clear()
        tts.stop()
    }

    override fun shutdown() {
        stop()
        tts.shutdown()
    }

    companion object {
        /**
         * The voice to use for [locale] among [voices]: same language, installed, preferring the same country, voices
         * that work offline, then higher quality and lower latency. Null if no installed voice speaks the language.
         */
        fun bestVoice(voices: Collection<Voice>, locale: Locale): Voice? = voices
            .filter { it.locale.language == locale.language }
            .filterNot { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED in it.features.orEmpty() }
            .sortedWith(
                compareByDescending<Voice> { it.locale.country == locale.country }
                    .thenBy { it.isNetworkConnectionRequired }
                    .thenByDescending { it.quality }
                    .thenBy { it.latency }
                    .thenBy { it.name },
            )
            .firstOrNull()
    }
}
