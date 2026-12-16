package com.jarvis.assistant.ui

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.ChipGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.jarvis.assistant.R
import com.jarvis.assistant.Settings
import com.jarvis.assistant.service.JarvisService
import com.jarvis.assistant.voice.ModelDownloader
import com.jarvis.assistant.voice.SystemVoice
import com.jarvis.assistant.voice.WhisperModel
import java.util.Locale

/**
 * Settings card for Greek speech (fork addition): the Greek voice on this phone, and the optional offline Whisper
 * model. Shown only while Greek is the speech language.
 */
object GreekSpeechSection {
    fun attach(context: Context, settings: Settings, parent: ViewGroup): () -> Unit {
        val main = Handler(Looper.getMainLooper())
        val dp = context.resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()

        val title = TextView(context, null, 0, R.style.Jarvis_Section).apply { setText(R.string.greek_section) }
        val card = MaterialCardView(context, null, com.google.android.material.R.attr.materialCardViewStyle)
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16), px(12), px(16), px(12)) }
        card.addView(body)
        parent.addView(title)
        parent.addView(card, ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(px(16), px(4), px(16), px(8))
        })

        fun text(res: Int) = TextView(context).apply {
            setText(res)
            setTextColor(context.color(R.color.text))
            setPadding(0, px(6), 0, px(2))
        }
        fun hint() = TextView(context).apply { setTextColor(context.color(R.color.text_dim)); textSize = 13f }

        // ---- Greek voice ----
        body.addView(text(R.string.greek_voice_title))
        val voiceStatus = hint()
        body.addView(voiceStatus)
        val voiceButtons = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val install = MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            setText(R.string.greek_voice_install)
            setOnClickListener {
                runCatching {
                    context.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.onFailure {
                    runCatching { context.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            }
        }
        var tester: SystemVoice? = null
        val test = MaterialButton(context, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
            setText(R.string.greek_voice_test)
            setOnClickListener {
                val v = tester ?: SystemVoice(context).also { tester = it }
                v.locale = Locale.forLanguageTag("el-GR")
                v.speak(context.getString(R.string.greek_voice_sample)) {}
            }
        }
        voiceButtons.addView(install); voiceButtons.addView(test)
        body.addView(voiceButtons)

        fun checkVoice() {
            // A short-lived engine instance, only to list the installed voices.
            var engine: TextToSpeech? = null
            engine = TextToSpeech(context.applicationContext) { status ->
                val e = engine
                val voice = if (status == TextToSpeech.SUCCESS && e != null) runCatching {
                    SystemVoice.bestVoice(e.voices.orEmpty(), Locale.forLanguageTag("el-GR"))
                }.getOrNull() else null
                val name = voice?.let { "${it.name}${if (it.isNetworkConnectionRequired) " (online)" else ""}" }
                main.post {
                    voiceStatus.text = if (name != null) context.getString(R.string.greek_voice_ok, name)
                    else context.getString(R.string.greek_voice_missing)
                }
                e?.shutdown()
            }
        }

        // ---- Offline recognition (Whisper) ----
        body.addView(text(R.string.greek_asr_title))
        body.addView(hint().apply { setText(R.string.greek_asr_hint) })
        val chips = ChipGroup(context).apply { isSingleSelection = true; isSelectionRequired = true }
        WhisperModel.entries.forEach { m ->
            chips.addChoice(context.getString(R.string.greek_asr_model, m.id, m.downloadMb), m.id)
        }
        val chosen = WhisperModel.parse(settings.greekWhisperModel) ?: WhisperModel.SMALL
        chips.select(chosen.id)
        body.addView(chips)
        val asrStatus = hint()
        body.addView(asrStatus)
        val download = MaterialButton(context).apply { setText(R.string.greek_asr_download) }
        val remove = MaterialButton(context, null, com.google.android.material.R.attr.borderlessButtonStyle).apply { setText(R.string.greek_asr_delete) }
        val asrButtons = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; addView(download); addView(remove) }
        body.addView(asrButtons)
        val offlineFirst = MaterialSwitch(context).apply {
            setText(R.string.greek_asr_offline_first)
            isChecked = settings.greekOfflineFirst
            setOnCheckedChangeListener { _, v -> settings.greekOfflineFirst = v; JarvisService.start(context, JarvisService.ACTION_WAKE_SETTINGS) }
        }
        body.addView(offlineFirst)

        var downloading = false
        fun selected() = WhisperModel.parse(chips.selectedTag) ?: WhisperModel.SMALL
        fun refreshAsr() {
            val m = selected()
            val installed = m.isInstalled(context)
            if (!downloading) {
                asrStatus.text = context.getString(
                    if (installed) R.string.greek_asr_installed else R.string.greek_asr_not_installed, m.id, m.installedMb,
                )
            }
            download.isEnabled = !installed && !downloading
            remove.isEnabled = installed && !downloading
            offlineFirst.isEnabled = WhisperModel.entries.any { it.isInstalled(context) }
        }
        chips.setOnCheckedStateChangeListener { _, _ -> settings.greekWhisperModel = selected().id; refreshAsr() }
        download.setOnClickListener {
            val m = selected()
            downloading = true
            refreshAsr()
            Thread({
                val error = runCatching {
                    ModelDownloader.downloadWhisper(context, m) { pct ->
                        main.post { asrStatus.text = context.getString(R.string.greek_asr_downloading, m.id, pct) }
                    }
                }.exceptionOrNull()
                main.post {
                    downloading = false
                    settings.greekWhisperModel = m.id
                    refreshAsr()
                    if (error != null) asrStatus.text = context.getString(R.string.greek_asr_failed, error.message ?: "")
                }
            }, "jarvis-whisper-download").apply { isDaemon = true }.start()
        }
        remove.setOnClickListener {
            selected().dir(context).deleteRecursively()
            refreshAsr()
        }

        fun refresh() {
            val greek = settings.speechLanguage == "el"
            title.visibility = if (greek) android.view.View.VISIBLE else android.view.View.GONE
            card.visibility = title.visibility
            if (greek) { checkVoice(); refreshAsr() }
        }
        // The card appears as soon as Greek is picked in the Assistant card above.
        val prefs = context.applicationContext.getSharedPreferences("jarvis", Context.MODE_PRIVATE)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == "speech_lang") main.post { refresh() } }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        card.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: android.view.View) = Unit
            override fun onViewDetachedFromWindow(v: android.view.View) {
                prefs.unregisterOnSharedPreferenceChangeListener(listener)
                tester?.shutdown(); tester = null
            }
        })
        refresh()
        return ::refresh
    }
}
