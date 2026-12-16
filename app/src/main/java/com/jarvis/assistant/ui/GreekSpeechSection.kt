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
import com.jarvis.assistant.R
import com.jarvis.assistant.Settings
import com.jarvis.assistant.service.JarvisService
import com.jarvis.assistant.voice.GreekPiper
import com.jarvis.assistant.voice.ModelDownloader
import com.jarvis.assistant.voice.Speaker
import com.jarvis.assistant.voice.SystemVoice
import com.jarvis.assistant.voice.WhisperModel
import java.util.Locale

/**
 * Settings card for Greek speech (fork addition): which recognizer hears Greek (Whisper on the phone or Android's
 * el-GR recognizer), the Whisper model, and which voice speaks Greek (Piper on the phone or Android's el-GR voice).
 * Shown only while Greek is the speech language.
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

        // ---- Recognizer for Greek commands ----
        body.addView(text(R.string.greek_engine_title))
        body.addView(hint().apply { setText(R.string.greek_engine_hint) })
        val engines = ChipGroup(context).apply { isSingleSelection = true; isSelectionRequired = true }
        engines.addChoice(context.getString(R.string.greek_auto), "")
        engines.addChoice(context.getString(R.string.greek_engine_whisper), "whisper")
        engines.addChoice(context.getString(R.string.greek_engine_google), "google")
        engines.select(settings.greekRecognizer)
        engines.setOnCheckedStateChangeListener { _, _ ->
            settings.greekRecognizer = engines.selectedTag ?: ""
            JarvisService.reloadVoice(context)
        }
        body.addView(engines)

        // ---- Whisper model ----
        body.addView(text(R.string.greek_asr_title))
        body.addView(hint().apply { setText(R.string.greek_asr_hint) })
        val chips = ChipGroup(context).apply { isSingleSelection = true; isSelectionRequired = true }
        WhisperModel.entries.forEach { m ->
            chips.addChoice(context.getString(R.string.greek_asr_model, m.id, m.downloadMb), m.id)
        }
        chips.select((WhisperModel.parse(settings.greekWhisperModel) ?: WhisperModel.BASE).id)
        body.addView(chips)
        val asrStatus = hint()
        body.addView(asrStatus)
        val download = MaterialButton(context).apply { setText(R.string.greek_asr_download) }
        val remove = MaterialButton(context, null, com.google.android.material.R.attr.borderlessButtonStyle).apply { setText(R.string.greek_asr_delete) }
        body.addView(LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; addView(download); addView(remove) })

        var downloading = false
        fun selected() = WhisperModel.parse(chips.selectedTag) ?: WhisperModel.BASE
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
        }
        chips.setOnCheckedStateChangeListener { _, _ ->
            settings.greekWhisperModel = selected().id
            refreshAsr()
            JarvisService.reloadVoice(context)
        }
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
                    else JarvisService.reloadVoice(context)
                }
            }, "jarvis-whisper-download").apply { isDaemon = true }.start()
        }
        remove.setOnClickListener {
            selected().dir(context).deleteRecursively()
            refreshAsr()
            JarvisService.reloadVoice(context)
        }

        // ---- Voice for Greek replies ----
        body.addView(text(R.string.greek_voice_title))
        val voices = ChipGroup(context).apply { isSingleSelection = true; isSelectionRequired = true }
        voices.addChoice(context.getString(R.string.greek_auto), "")
        voices.addChoice(context.getString(R.string.greek_voice_piper), "piper")
        voices.addChoice(context.getString(R.string.greek_voice_system), "system")
        voices.select(settings.greekVoice)
        voices.setOnCheckedStateChangeListener { _, _ -> settings.greekVoice = voices.selectedTag ?: "" }
        body.addView(voices)

        // Piper Greek voice (sherpa-onnx)
        val piperStatus = hint()
        body.addView(piperStatus)
        val piperDownload = MaterialButton(context).apply { setText(R.string.greek_voice_piper_download) }
        val piperRemove = MaterialButton(context, null, com.google.android.material.R.attr.borderlessButtonStyle).apply { setText(R.string.greek_asr_delete) }
        body.addView(LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; addView(piperDownload); addView(piperRemove) })
        fun refreshPiper() {
            val progress = Downloads.progress[Setup.Item.GREEK_VOICE]
            val installed = GreekPiper.isInstalled(context)
            piperStatus.text = when {
                progress != null -> context.getString(R.string.greek_voice_piper_downloading, progress)
                Downloads.errors[Setup.Item.GREEK_VOICE] != null -> Downloads.errors[Setup.Item.GREEK_VOICE]
                installed -> context.getString(R.string.greek_voice_piper_installed, GreekPiper.INSTALLED_MB)
                else -> context.getString(R.string.greek_voice_piper_missing, GreekPiper.DOWNLOAD_MB)
            }
            piperDownload.isEnabled = !installed && progress == null
            piperRemove.isEnabled = installed && progress == null
        }
        piperDownload.setOnClickListener { Downloads.start(context.applicationContext, Setup.Item.GREEK_VOICE) }
        piperRemove.setOnClickListener { GreekPiper.unload(); GreekPiper.dir(context).deleteRecursively(); refreshPiper() }
        val onDownload: () -> Unit = { refreshPiper() }
        Downloads.listen(onDownload)

        // Android's Greek voice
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
        var tester: Speaker? = null
        val test = MaterialButton(context, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
            setText(R.string.greek_voice_test)
            // Speaks with the Greek voice chosen above, as Jarvis would.
            setOnClickListener { (tester ?: Speaker(context).also { tester = it }).speak(context.getString(R.string.greek_voice_sample)) }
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

        fun refresh() {
            val greek = settings.speechLanguage == "el"
            title.visibility = if (greek) android.view.View.VISIBLE else android.view.View.GONE
            card.visibility = title.visibility
            if (greek) { checkVoice(); refreshAsr(); refreshPiper() }
        }
        // The card appears as soon as Greek is picked in the Assistant card above.
        val prefs = context.applicationContext.getSharedPreferences("jarvis", Context.MODE_PRIVATE)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == "speech_lang") main.post { refresh() } }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        card.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: android.view.View) = Unit
            override fun onViewDetachedFromWindow(v: android.view.View) {
                prefs.unregisterOnSharedPreferenceChangeListener(listener)
                Downloads.unlisten(onDownload)
                tester?.shutdown(); tester = null
            }
        })
        refresh()
        return ::refresh
    }
}
