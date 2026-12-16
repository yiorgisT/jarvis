# Greek voice interaction (fork addition)

Jarvis can be spoken to in Greek, including Greek sentences with English app names ("Άνοιξε το Instagram"), and
answers in Greek. English, Hindi and the "Hey Jarvis" wake word work as before.

## Turning it on

Settings → Assistant → *Speech language* → **Ελληνικά (Greek)**. A *Greek* card then appears in Settings with:

- **Greek voice**: whether Android's text-to-speech has a Greek voice, a button to install one (opens Android's voice
  data installer) and a test button. Jarvis picks the best installed Greek voice automatically (same language, installed,
  Greece before other countries, offline before network voices, then quality).
- **Offline Greek recognition (Whisper)**: optional download of the tiny, base or small model, and a switch to use it
  even when Google's recognizer is available.

Brightness commands need *Modify system settings* for Jarvis; the first brightness command opens that page.

## How a Greek command is processed

1. **Wake word**: unchanged ("Hey Jarvis", English keyword spotter). Say the wake word, then the Greek command.
2. **Recognition**:
   - default: Android's `SpeechRecognizer` with language `el-GR` (Google's recognizer; free, needs the Greek language
     pack or a connection, depending on the phone);
   - offline: Whisper (sherpa-onnx `OfflineRecognizer`, language `el`), used when it is installed and the user chose it,
     the phone is locked, Jarvis is in offline mode, or no recognizer is available. Whisper is not streaming: the
     command is recorded until the user pauses, then transcribed. Typical Whisper inventions on silence ("Υπότιτλοι…")
     are discarded.
3. **Fast commands** (`router/GreekCommands.kt`): the Greek sentence is rewritten into the English command the existing
   router understands, keeping the payload ("Άνοιξε το YouTube και ψάξε για μουσική" → "open youtube and search for
   μουσική"). Matching ignores case and accents, tolerates small recognition errors and Greek spelled as it sounds
   ("Τι όρα είναι" = "Τι ώρα είναι"), understands Greek number words, and splits multi-step commands on
   "και/μετά/έπειτα" only when a new command verb follows.
4. **Everything else goes to the AI model unchanged, in Greek**, with the instruction to answer in Modern Greek.
5. **Safety**: stop/cancel ("Σταμάτα", "Άκυρο", "Ακύρωσε την ενέργεια"), confirmations ("Ναι", "Όχι"), memory
   ("Θυμήσου ότι…", "Ξέχασε…", "Τι θυμάσαι για μένα;") and task controls ("Τι κάνεις;", "Συνέχισε στο παρασκήνιο") work
   in Greek. Buttons with Greek labels that send, call, pay, post or delete ("Αποστολή", "Κλήση", "Πληρωμή",
   "Διαγραφή"…) need the same spoken confirmation as English ones.
6. **Speech**: Jarvis's own sentences ("Opened Instagram.") are spoken in Greek; replies in Greek letters use Android's
   Greek voice or a cloud voice that speaks Greek (OpenAI, Gemini, ElevenLabs). Kokoro (English only) is skipped for
   Greek text.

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
- Therefore Google's `el-GR` recognizer remains the default, Whisper small is recommended when offline Greek is needed,
  and the parser is tolerant of the error patterns Whisper showed (sound-alike spellings, one-letter errors).

Regression tests: `GreekCommandsTest`, `GreekRepliesTest`, `GreekSpeechTest` (unit tests) and `GreekRealEngineTest`
(real sherpa-onnx engine with Whisper, feeding the seven required commands as audio from
`app/src/test/resources/greek-audio/` through the app's microphone loop; run with `-Preal`). With Whisper small,
"Άνοιξε το Instagram" and "Τι ώρα είναι" are recognised and routed correctly from the espeak-ng recordings; the other
five are not recognised from that robotic voice, which is why only those two are asserted.

## Known limitations

- **Bluetooth and Wi-Fi** cannot be switched by apps on Android 10+; "Άνοιξε το Bluetooth" opens the Bluetooth settings
  page (same as English).
- **Interrupting Jarvis in Greek**: while Jarvis speaks, the English offline recognizer listens for interruptions. In
  Greek mode, Greek words don't interrupt (they would be misheard as English); say the wake word or "stop".
- The Greek voice depends on the phone's text-to-speech engine. The "custom" and "fish" cloud voices are not used for
  Greek text.
- Real-phone behaviour (Google's recognizer on the device, installed voices, Whisper latency and memory on ARM) is not
  covered by unit tests and must be checked on a phone.

## References

Radford, A., Kim, J. W., Xu, T., Brockman, G., McLeavey, C., & Sutskever, I. (2022). *Robust speech recognition via
large-scale weak supervision*. arXiv:2212.04356. https://arxiv.org/abs/2212.04356
