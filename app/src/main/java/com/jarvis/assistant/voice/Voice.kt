package com.jarvis.assistant.voice

import android.content.Context
import com.jarvis.assistant.CLOUD_VOICES
import com.jarvis.assistant.Settings
import com.jarvis.assistant.ai.AiMode
import com.jarvis.assistant.ai.Endpoints
import com.jarvis.assistant.persona.ReplyLanguage
import com.jarvis.assistant.router.GreekCommands

interface VoiceEngine {
    /** Speak [text], replacing anything currently being said. [onDone] runs on the main thread. */
    fun speak(text: String, onDone: () -> Unit)
    fun shutdown()
}

/**
 * The voice Jarvis talks with: a cloud voice or Kokoro when one is selected and available,
 * otherwise Android's built-in voice. If a cloud voice fails (no internet, bad key), that sentence
 * is spoken locally instead, so Jarvis never goes silent. Settings are read on every call.
 */
/** Cloud voices whose models speak Greek (fork). The "custom" server is often Kokoro, which speaks English only. */
internal val GREEK_CLOUD_VOICES = setOf("openai", "gemini", "elevenlabs")

class Speaker(context: Context, private val offlineOnly: Boolean = false) {
    private val app = context.applicationContext
    private val settings = Settings(app)
    private val system by lazy { SystemVoice(app) }
    private val cloud by lazy { CloudVoice() }
    private var usedSystem = false
    private var speakingWithSystem = false
    private var speakingWithKokoro = false
    private var speakingWithPiper = false
    val playbackFailed get() = (speakingWithSystem && system.playbackFailed) || (speakingWithKokoro && Kokoro.lastError != null) ||
        (speakingWithPiper && GreekPiper.lastError != null)
    val canSpeakOffline get() = kokoroReady
    private var usedCloud = false
    private var configurationError: String? = null
    /** Whether the current speech can report its loudness (everything except Android's voice). */
    @Volatile private var measurable = false

    val usingKokoro get() = settings.voiceEngine == "kokoro" && kokoroReady

    private val kokoroReady get() = Kokoro.isInstalled(app) && !Kokoro.failed

    /** Fork: the Piper Greek voice is downloaded and working. */
    private val greekPiperReady get() = GreekPiper.isInstalled(app) && !GreekPiper.failed

    /** Fork: Greek text is read by Piper when it is the chosen Greek voice (or "automatic" and downloaded). */
    private fun piperFor(text: String) = GreekCommands.hasGreek(text) && settings.greekVoice != "system" && greekPiperReady

    /** The cloud voice's settings, or null if a cloud voice isn't selected or has no key yet. */
    private fun cloudConfig() = CLOUD_VOICES.firstOrNull { it.id == settings.voiceEngine }?.let { preset ->
        settings.cloudVoice(preset.id).takeIf { !preset.needsKey || it.apiKey.isNotBlank() }
    }

    /** The last problem with the chosen voice, for Settings. */
    val lastError: String?
        get() = configurationError ?: if (cloudConfig() != null || settings.voiceEngine in CLOUD_VOICES.map { it.id }) cloud.lastError else Kokoro.lastError

    fun speak(text: String, onDone: () -> Unit = {}) {
        // Fork: Greek text goes only to cloud voices that speak Greek; otherwise Android's Greek voice reads it.
        // Fork: Greek text goes to the chosen Greek voice: Piper, or Android's Greek voice. On "automatic" without Piper,
        // a cloud voice that speaks Greek is used if one is selected.
        val greek = GreekCommands.hasGreek(text)
        val config = cloudConfig()?.takeIf { !greek || (it.id in GREEK_CLOUD_VOICES && settings.greekVoice == "" && !greekPiperReady) }
        configurationError = null
        speakingWithSystem = false
        speakingWithKokoro = false
        speakingWithPiper = false
        if (piperFor(text)) {
            speakWithPiper(text, onDone)
        } else if (greek && settings.greekVoice == "system") {
            speakWithSystem(text, onDone)
        } else if (offlineOnly) {
            if (kokoroReady && !greek) {
                speakingWithKokoro = true
                Kokoro.speak(app, text, settings.kokoroSpeaker, settings.voiceSpeed, onDone)
            }
            else android.os.Handler(android.os.Looper.getMainLooper()).post(onDone)
        } else if (settings.aiMode == AiMode.OFFLINE) {
            // No cloud voice offline, but never silence either: Kokoro, or Android's own voice when Kokoro can't speak.
            speakLocally(text, onDone)
        } else if (config != null && Endpoints.secure(config.baseUrl)) {
            usedCloud = true
            measurable = true
            cloud.speak(config, text, settings.voiceSpeed, onDone) { speakLocally(text, onDone) }
        } else {
            if (config != null) configurationError = "Update the voice server address to use HTTPS."
            speakLocally(text, onDone)
        }
    }

    private fun speakLocally(text: String, onDone: () -> Unit) {
        if (offlineOnly) { speak(text, onDone); return }
        // Kokoro when chosen, or as the fallback for a cloud voice; otherwise Android's voice.
        // Fork: Kokoro speaks English only, so Greek text always goes to Android's Greek voice.
        if (kokoroReady && settings.voiceEngine != "system" && !GreekCommands.hasGreek(text)) {
            measurable = true
            speakingWithKokoro = true
            // If Kokoro fails on this sentence (it could not load, or ran out of memory), Android's voice says it instead.
            Kokoro.speak(app, text, settings.kokoroSpeaker, settings.voiceSpeed, onDone) { speakWithSystem(text, onDone) }
        } else {
            speakWithSystem(text, onDone)
        }
    }

    private fun speakWithPiper(text: String, onDone: () -> Unit) {
        measurable = true
        speakingWithPiper = true
        // If Piper can't speak (it failed to load or run), Android's Greek voice says it instead.
        GreekPiper.speak(app, text, settings.voiceSpeed, onDone) { speakingWithPiper = false; speakWithSystem(text, onDone) }
    }

    private fun speakWithSystem(text: String, onDone: () -> Unit) {
        usedSystem = true
        speakingWithKokoro = false
        speakingWithSystem = true
        measurable = false
        // Replies are in English, so read them with an English voice whatever the phone's language is.
        // Fork: a reply written in Greek is read with a Greek voice.
        system.locale = java.util.Locale.forLanguageTag(ReplyLanguage.speechTag(text))
        system.speak(text, onDone)
    }

    /**
     * Says that [text] will be spoken straight after the current speech, so the voice can make it
     * meanwhile. Only Kokoro uses this; the other voices start quickly enough without it.
     */
    fun prepare(text: String) {
        if (cloudConfig() == null && kokoroReady && settings.voiceEngine != "system" && !GreekCommands.hasGreek(text)) {
            Kokoro.prepare(app, text, settings.kokoroSpeaker, settings.voiceSpeed)
        }
    }

    /** The Greek voice is missing on this phone (fork): Android had no installed voice for the last Greek reply. */
    val greekVoiceMissing get() = usedSystem && system.missingLanguage?.language == "el"

    /** Load the voice now so the next reply starts without delay. */
    fun warmUp() {
        if (usingKokoro) Kokoro.warmUp(app)
        if (settings.speechLanguage == "el" && settings.greekVoice != "system") GreekPiper.warmUp(app) // fork
    }

    fun stop() {
        Kokoro.stop() // stops the shared speaker output, whichever voice is using it
        if (usedCloud) cloud.stop()
        if (usedSystem) system.stop()
    }

    /** Loudness of the speech playing now (0..1), or null if this voice can't tell. */
    fun level(): Float? = if (measurable) AudioOut.level() else null

    fun shutdown() {
        stop()
        if (usedSystem) system.shutdown()
    }
}
