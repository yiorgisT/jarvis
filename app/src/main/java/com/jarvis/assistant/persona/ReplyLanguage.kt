package com.jarvis.assistant.persona

import java.util.Locale

/**
 * The language Jarvis answers in. Its voices speak English, so answers are always English: in Hindi mode only the
 * listening changes (Google's Hindi recognizer), never the reply. Models are told so explicitly, because a request,
 * a remembered note or the screen (Hindi video titles, say) containing Hindi otherwise makes them switch.
 */
object ReplyLanguage {

    /** One line for the model, given with every request. [speechLanguage] is "en", "hi" or "el" (see Settings). */
    fun instruction(speechLanguage: String): String =
        if (speechLanguage == "el") {
            // Fork: Greek is both heard and spoken (Android's Greek voice), so the answer is in Greek.
            "The user speaks Greek and may mix in English words and app names. Always answer in Modern Greek, written " +
                "in the Greek alphabet, even when the screen or earlier messages are in English. Keep app names, brand " +
                "names and on-screen labels exactly as written (for example Instagram, Bluetooth, YouTube)."
        } else if (speechLanguage == "hi") {
            "The user may speak Hindi or Hinglish. Understand it, but always answer in English, in Latin letters, " +
                "because your voice speaks English only."
        } else {
            "Always answer in English, even when the request, the screen or earlier messages contain Hindi or another language."
        }

    /**
     * The language Google's recognizer listens for. English is asked for by name: left unset, the recognizer uses the
     * phone's language, so a phone set to Hindi heard English commands as Hindi.
     */
    fun recognizerTag(speechLanguage: String, phone: Locale = Locale.getDefault()): String = when {
        speechLanguage == "hi" -> "hi-IN"
        speechLanguage == "el" -> GREEK_TAG
        else -> englishTag(phone)
    }

    /** Greek as spoken in Greece (fork addition). */
    const val GREEK_TAG = "el-GR"

    /** The voice language for a reply: Greek for text in Greek letters, otherwise English. */
    fun speechTag(text: String, phone: Locale = Locale.getDefault()): String =
        if (com.jarvis.assistant.router.GreekCommands.hasGreek(text)) GREEK_TAG else englishTag(phone)

    /** English for the phone's region where that is a common variant (India, UK...), otherwise US English. */
    fun englishTag(phone: Locale = Locale.getDefault()): String = when {
        phone.language == "en" && phone.country.isNotEmpty() -> "en-${phone.country}"
        phone.country == "IN" -> "en-IN"
        else -> "en-US"
    }
}
