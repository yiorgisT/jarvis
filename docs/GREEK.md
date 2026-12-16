# Greek voice interaction (fork addition)

Jarvis can be spoken to in Greek, including Greek sentences with English app names ("Άνοιξε το Instagram"), and
answers in Greek. English, Hindi and the "Hey Jarvis" wake word work as before.

## Turning it on

- **Onboarding**, *Downloads* step: choose **Ελληνικά**. The list then offers the Greek models next to the original
  ones (the "Hey Jarvis" detector stays required; the English speech model and Kokoro stay available):
  - **Greek speech recognition**: multilingual Whisper Base INT8 (sherpa-onnx export, 198 MB download, SHA-256 checked);
  - **Greek voice**: Piper `el_GR-rapunzelina-low` (sherpa-onnx VITS export, 67 MB download, SHA-256 checked).
- **Settings → Assistant**: *Speech language* → **Ελληνικά (Greek)**. The *Greek* card lets the user choose and manage:
  - *Recognition*: **Automatic** (Whisper when it is installed, otherwise Android's recognizer), **Whisper · offline**,
    or **Android · el-GR** (`SpeechRecognizer`);
  - *Whisper model*: tiny, base (default) or small, with download and delete;
  - *Voice*: **Automatic** (Piper when it is installed, otherwise Android's Greek voice), **Piper**, or
    **Android voice** (system TTS, `el-GR`); download/delete for Piper, install button for the Android voice, and a test.

Changing any of these reloads the voice models in the running service at once.

Brightness commands need *Modify system settings* for Jarvis; the first brightness command opens that page.

## Why the first version (0.3.0) did not recognise Greek on a phone

Found by reading the code paths and reproduced in tests (no device log was available):

1. Greek was only reachable in Settings; onboarding offered only English models, so a user who did not change the
   speech language had the English Kroko model transcribing Greek speech.
2. With Greek selected, the default engine was Android's `SpeechRecognizer`. When the phone's recognition service has
   no Greek (or fails), it returned nothing and Jarvis said "Didn't catch that", with no fallback.
3. A downloaded Whisper model was loaded only when a separate "offline first" switch was on (off by default) or in
   offline mode, so in practice it was never used.
4. Changing the language or that switch did not reload the models in the running service.
5. After the wake word, the audio that followed was kept only when the English recognizer was loaded; with only Whisper,
   a command said in one breath with "Hey Jarvis" was lost.
6. Whisper also transcribed the wake word's own audio as Greek words ("Παίδι αρβάς! Ανοίξε το YouTube!"), so the
   command was not recognised. Only the last 0.3 s of the wake audio now goes to Whisper.
7. Greek speech output depended only on an installed Android Greek voice.

All seven are fixed (version 0.3.1). If Android's recognizer fails outright for Greek, Jarvis switches to Whisper for
the rest of the session when it is installed, or says that Greek recognition needs to be downloaded.

## How a Greek command is processed

1. **Wake word**: unchanged ("Hey Jarvis", English keyword spotter). Manual microphone button, floating bubble, wake
   word, follow-up questions and confirmations all go through the same `listen()` path, so they use the same engine.
2. **Recognition** (speech language `el`):
   - Whisper (sherpa-onnx `OfflineRecognizer`, `language = "el"`, `task = "transcribe"`, not translation) when it is
     installed and the setting is Automatic or Whisper; also when the phone is locked, in offline mode, or when no
     Android recognizer is available. Whisper is not streaming: the command is recorded until the user pauses, then
     transcribed on a background thread. Typical Whisper inventions on silence ("Υπότιτλοι…") are discarded.
   - Android's `SpeechRecognizer` with `el-GR` when chosen (or when Whisper is not installed).
3. **Fast commands** (`router/GreekCommands.kt`): the Greek sentence is rewritten into the English command the existing
   router understands, keeping the payload ("Άνοιξε το YouTube και ψάξε για μουσική" → "open youtube and search for
   μουσική"). Matching ignores case and accents, tolerates small recognition errors and Greek spelled as it sounds
   ("Τι όρα είναι", "Ανοίκσε"), understands Greek number words, and splits multi-step commands on "και/μετά/έπειτα"
   only when a new command verb follows.
4. **Everything else goes to the AI model unchanged, in Greek**, with the instruction to answer in Modern Greek.
5. **Safety**: stop/cancel ("Σταμάτα", "Άκυρο", "Ακύρωσε την ενέργεια"), confirmations ("Ναι", "Όχι"), memory
   ("Θυμήσου ότι…", "Ξέχασε…") and task controls work in Greek. Buttons with Greek labels that send, call, pay, post or
   delete need the same spoken confirmation as English ones.
6. **Speech**: Jarvis's own sentences are spoken in Greek. Text in Greek letters is spoken by Piper (on the phone,
   `voice/GreekPiper.kt`, resampled to the app's 24 kHz output) or by Android's Greek voice, as selected; if Piper fails
   the Android voice is used. With Automatic and no Piper, a cloud voice that speaks Greek (OpenAI, Gemini, ElevenLabs)
   is used when configured. Kokoro (English only) is never used for Greek text.

## Piper Greek voice: compatibility and licence

- Runtime: the sherpa-onnx project publishes `vits-piper-el_GR-rapunzelina-low` as an `OfflineTtsVitsModelConfig`
  model (model, `tokens.txt`, `espeak-ng-data`), which the app's sherpa-onnx 1.13.8 AAR loads; tested with the same
  version's Linux build (`GreekServiceRealEngineTest`). Output: 16 kHz mono.
- Licence: Piper's code is MIT. The voice's model card lists the CSS10 Greek dataset (CC0) and says it was fine-tuned
  from the US English "ryan" voice, whose dataset (RyanSpeech) is licensed CC BY-NC-SA 4.0. The resulting voice should
  therefore be treated as **non-commercial**. It is not bundled in the APK: the user downloads it, and the download
  row says "non-commercial licence". Android's own Greek voice has no such restriction.

## Whisper model evaluation

Script: `scripts/greek-asr/` (`make_audio.py` builds the corpus, `eval_whisper.py` measures). 30 Greek commands ×
4 synthetic voices = 120 clips: a neural Greek TTS voice (Piper `el_GR-rapunzelina-low`), the same voice 20 % faster,
the same voice with white noise at 10 dB SNR, and espeak-ng's formant Greek voice. Models: sherpa-onnx int8 exports,
2 threads, x86-64 VM. WER/CER computed after folding case, accents and punctuation.

| Model | Download | WER | CER | Exact | Mean decode | Real-time factor | Load | Peak RSS |
|---|---|---|---|---|---|---|---|---|
| tiny  | 111 MB | 108.2 % | 63.9 % | 1/120 | 0.33 s | 0.12 | 0.4 s | 255 MB |
| base  | 198 MB | 100.2 % | 56.8 % | 2/120 | 0.58 s | 0.22 | 0.7 s | 404 MB |
| small | 610 MB | 86.1 %  | 45.2 % | 6/120 | 2.01 s | 0.75 | 1.7 s | 811 MB |

How to read this:

- **The absolute numbers are pessimistic.** The synthetic voices are hard to understand (the Piper "low" Greek voice is
  of limited intelligibility, espeak-ng is robotic); a human speaker is expected to be recognised far better. The
  measurement is useful for **ranking** the models and for latency and memory, not as an estimate of real accuracy.
- **small is the only model that is usable**: it is clearly the most accurate on every voice (CER: espeak 33 %,
  Piper 45 %, fast 50 %, noise 52 %), at ~4× the decode time of base. tiny and base mostly produce Greek-looking
  nonsense on this material. This matches the general finding of Radford et al. (2022) that Whisper's accuracy grows
  with model size, most for languages with less training data.
- On a phone, decode time scales with CPU: expect it to be slower than on the test VM, especially for small on older
  phones. This has **not** been measured on a phone.
- Base is the default as asked for this version (size and speed suit most phones); small can be chosen in Settings
  when the phone has the memory and speed for it. The parser is tolerant of the error patterns Whisper showed
  (sound-alike spellings, one-letter errors).
- INT8 versus FP32 base (CER, same clips): Piper 56.0 vs 54.4 %, espeak-ng 33.3 vs 32.2 %; quantisation is not what
  limits accuracy.
- Adding 0.5 s of silence around a clip lowered base's CER on bare clips (e.g. Piper 56.0 → 52.9 %), but inside the
  app's microphone loop, which already records silence around speech, it made results worse, so it is not used.

Regression tests: `GreekCommandsTest`, `GreekRepliesTest`, `GreekSpeechTest` (unit tests), and with `-Preal` on the
real sherpa-onnx engine:

- `GreekRealEngineTest`: Greek recordings from `app/src/test/resources/greek-audio/` through the app's microphone loop
  and Whisper; silence must give nothing.
- `GreekServiceRealEngineTest`: the whole service with only the models a Greek user downloads (wake word, Whisper Base,
  Piper; no English recognizer). "Hey Jarvis" + "Άνοιξε το YouTube" into the simulated microphone → Whisper → agent
  task; Jarvis answers in Greek with Piper ("Καλησπέρα. Το Youtube δεν είναι εγκατεστημένο σε αυτό το κινητό."), then
  listens for a follow-up ("Άνοιξε την κάμερα" → camera), then the microphone button ("Άνοιξε το YouTube"). Three
  consecutive runs: 3 of 3 commands routed correctly each time. Also Piper output transcribed back by Whisper.

With Whisper base and the robotic espeak-ng voice, "Άνοιξε το Instagram/YouTube/την κάμερα" are recognised and routed;
"Τι ώρα είναι", "Άνοιξε το Bluetooth", "Χαμήλωσε τη φωτεινότητα", "Δείξε μου τις ειδοποιήσεις", "Σταμάτα" and
"Ακύρωσε την ενέργεια" are **not** recognised from that voice (e.g. "Σταμάτα" → "Στο μάκο"). Results vary between runs
because the microphone loop's timing changes which samples are transcribed. How well base recognises a human Greek
speaker has not been measured here.

## Known limitations

- **Bluetooth and Wi-Fi** cannot be switched by apps on Android 10+; "Άνοιξε το Bluetooth" opens the Bluetooth settings
  page (same as English).
- **Interrupting Jarvis in Greek**: while Jarvis speaks, the English offline recognizer listens for interruptions. In
  Greek mode, Greek words don't interrupt (they would be misheard as English); say the wake word or "stop".
- The Greek voice depends on the phone's text-to-speech engine. The "custom" and "fish" cloud voices are not used for
  Greek text.
- Real-phone behaviour (Google's recognizer on the device, installed voices, Whisper and Piper latency and memory on
  ARM, microphone quality, a real human voice) is not covered by the tests and must be checked on a phone. On the test
  VM a Greek command took about 1.3-1.8 s after the user stopped speaking (end-of-speech wait plus decoding).
- Whisper Base is only moderately accurate for Greek; if commands are misheard, choose Whisper small in Settings or
  Android's recognizer (if the phone's recognition service supports Greek).
- Piper's Greek voice is "low" quality (16 kHz) and non-commercial (see above).

## References

Radford, A., Kim, J. W., Xu, T., Brockman, G., McLeavey, C., & Sutskever, I. (2022). *Robust speech recognition via
large-scale weak supervision*. arXiv:2212.04356. https://arxiv.org/abs/2212.04356
