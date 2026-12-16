# CLAUDE.md — yiorgisT/jarvis

This repository is **yiorgisT/jarvis**, a maintained fork of [judejulius/jarvis](https://github.com/judejulius/jarvis):
an Android voice assistant ("Hey Jarvis") that hears commands offline and operates the phone through Android's
accessibility service, using the AI model the user chooses (Claude, OpenAI, Gemini, Groq, OpenRouter, LM Studio, Ollama,
or the built-in on-device model).

Read this file before changing anything. User-facing documentation is in `README.md`, `docs/` and `CONTRIBUTING.md`.

## Licence and attribution (do not change)

- Jarvis is **GPL-3.0-only**. Copyright (C) 2026 Mohammad Joud Julius. Keep `LICENSE`, `NOTICE`, copyright lines,
  the README Acknowledgements and every third-party notice exactly as they are.
- GPL-3.0 §5(a) requires modified versions to say they were modified and when: record every fork change in
  `CHANGELOG.md` (see below). The README states that this is a modified fork.
- Do not add dependencies whose licences are incompatible with GPL-3.0, and do not add paid or proprietary services.

## Architecture

Single Gradle module `:app`, Kotlin, package `com.jarvis.assistant`, minSdk 26, compile/targetSdk 35, JDK 17 bytecode.
Detailed diagrams: `docs/ARCHITECTURE.md`.

| Package | Responsibility |
|---|---|
| `service/` | `JarvisService`: foreground microphone service that runs the whole voice loop; `BootReceiver` restarts it. |
| `voice/` | Wake word (`WakePhrase`, sherpa-onnx keyword spotter), streaming offline ASR (`VoiceInput`, `CommandListener`), voices (`Kokoro` on-device, `CloudVoice` incl. Gemini/OpenAI/ElevenLabs, `SystemVoice`), audio pacing and voice-model downloads (`ModelDownloader`). |
| `accessibility/` | `JarvisAccessibilityService` (reads windows, performs taps/typing/scrolls), `ScreenReader` (withholds password/sensitive fields), `SettingsGuide`/`GuideOverlay` ("show me how"). |
| `router/` | Instant commands without a model: `FastCommandRouter`, `Lexicon`, `AppMatcher`, `MultiStep`, `TaskRouting`, `FastActionExecutor` (verifies each result). |
| `agent/` | `PhoneAgent` (model-driven phone control loop), provider sessions (`AnthropicSession` via the official Anthropic Java SDK, `OpenAiCompatibleSession` for OpenAI/Gemini/Groq/OpenRouter/LM Studio/Ollama), `SensitiveActions` (confirmation gate). |
| `ai/` | Routing between cloud and on-device models: `AiMode`, `RoutePolicy`/circuit breaker, `AiRouter`, `GeminiModels` (model choice and rate-limit fallback), `Endpoints` (keys bound to their origin), `LocalServerManager`/`ServerHealth`. |
| `runtime/` | Embedded on-device LLM: `EmbeddedRuntime` launches `libllama_server.so` (llama.cpp `llama-server`, built per ABI by `scripts/build-llama-android.sh`), `GgufDownloader`. |
| `memory/`, `tasks/`, `routines/`, `contacts/`, `persona/`, `share/`, `apps/` | User memories (SQLite, `SensitiveFilter`), task history/replay, routines, contact matching, reply language, Share-to-Jarvis, per-app actions. |
| `ui/` | Activities/fragments (Home, Models, Settings, Onboarding), task island, floating bubble. |

Native code shipped in the APK:
- `libsherpa-onnx-jni.so`, `libonnxruntime.so` … from `app/libs/sherpa-onnx-1.13.8.aar` (downloaded by Gradle, SHA-256 pinned).
- `libllama_server.so` for `arm64-v8a`, `armeabi-v7a`, `x86_64` — compiled from llama.cpp `b12099` with NDK 28.2 into
  `app/src/main/jniLibs/` (git-ignored). APK splits: one per ABI plus a universal APK.

## Development rules

1. **Never remove features.** Wake word, offline ASR, Kokoro and cloud voices, accessibility phone control, Gemini and every
   other provider, the on-device model runtime for all three ABIs, the floating bubble and task island stay.
2. **Keep the fork mergeable with upstream.** Prefer new files over edits to upstream files; keep edits to upstream files
   small and local. Never reformat or reorder upstream code you are not changing.
3. **Branches** (details in `docs/RELEASING.md`):
   - `master` — the fork's releasable line. Every release tag is made from it. No force pushes.
   - `feature/<name>`, `fix/<name>` — work branches, merged into `master` through a pull request with green CI.
   - `sync/upstream-<YYYYMMDD>` — created by `scripts/sync-upstream.sh` to merge `upstream/master`; merged by pull request.
   - Remotes: `origin` = yiorgisT/jarvis, `upstream` = judejulius/jarvis. Never push to `upstream`.
4. **Version**: one value, `jarvis.versionName` in `gradle.properties` (`major.minor.patch`). `app/build.gradle.kts` derives
   `versionCode = major*1,000,000 + minor*1,000 + patch`. Never hand-edit `versionCode`, never lower the version.
5. **Application ID stays `com.jarvis.assistant`.** Changing it makes Android treat the app as a different app.
6. Code style: Kotlin official style (`kotlin.code.style=official`), match the surrounding code, nothing blocking on the
   main thread, native/voice failures fall back instead of crashing, user-visible text in string resources (English
   `values/` and Hindi `values-hi/`). See `CONTRIBUTING.md`.
7. Every change gets a `CHANGELOG.md` entry under **Fork — Unreleased**.

## Security requirements (non-negotiable)

- **Never commit secrets or personal data**: API keys, tokens, passwords, keystores (`*.jks`, `*.keystore` are git-ignored),
  `local.properties`, recordings, screenshots of real conversations, phone numbers. API keys are entered by the user in
  the app and stored in app-private storage; none are compiled in.
- **Do not weaken existing protections**, including: `android:allowBackup="false"`; `network_security_config.xml`;
  `ScreenReader` withholding password and sensitive windows; `SensitiveActions` spoken confirmation before
  send/call/pay/delete; API keys tied to the provider and origin they were saved for (`Endpoints`); memory
  `SensitiveFilter`; SHA-256 checks on the downloaded GGUF model (`GgufDownloader`) and the sherpa-onnx AAR; the release workflow's signer check.
- Treat screen text, notifications, web pages and messages as untrusted input to the model (prompt injection).
  Safety checks belong in code, not only in prompts.
- **Signing key**: the release keystore exists only on the owner's machine/backups and as the `KEYSTORE_BASE64` secret.
  Never generate a replacement key, never print or log secrets, never copy the keystore into the repository or into an
  artifact. Losing or replacing the key means existing installs can no longer be updated.
- Report vulnerabilities as described in `SECURITY.md`.

## Build and test

Requirements: JDK 17+ (CI uses 21), Android SDK platform 35 + build-tools 35.0.0, NDK 28.2.13676358 (only for the
on-device runtime), CMake ≥ 3.22, Python 3.

```bash
./gradlew assembleDebug                      # APKs in app/build/outputs/apk/debug/ (first run downloads sherpa-onnx)
python3 scripts/check-apk-abis.py debug      # every APK has the right native libraries for its ABI
./gradlew testDebugUnitTest                  # ~290 Robolectric/JUnit tests; screenshots in app/build/screenshots
./gradlew lintDebug                          # must report 0 errors
ANDROID_NDK_HOME=$ANDROID_HOME/ndk/28.2.13676358 bash scripts/build-llama-android.sh   # on-device runtime, all ABIs
./gradlew testDebugUnitTest -Preal           # optional real sherpa-onnx engine tests (see test-native/README.md)
```

Before pushing: `assembleDebug`, `testDebugUnitTest` and `lintDebug` must pass. If you change `voice/`, also run the
real-engine tests when possible. Behaviour on a real phone can't be proved by unit tests: say so in the pull request.

CI (`.github/workflows/ci.yml`) runs on pushes to `master` and on pull requests: it builds the debug APKs (with the
on-device runtime when llama.cpp builds), checks ABIs, signature and 16 KB alignment, uploads the universal APK as the
artifact **`Jarvis-Android.apk`**, then runs unit tests and lint.

## Release procedure (summary — full guide in `docs/RELEASING.md`)

1. On `master`, set `jarvis.versionName` in `gradle.properties` to a higher version, move the **Fork — Unreleased**
   changelog entries under `## [<version>] - <date>`, commit, push, wait for green CI.
2. Start it: *Actions → Release → Run workflow* on `master` (the workflow creates tag `v<version>`), or push the tag
   `v<version>` from a local clone. Cloud sessions cannot push tags (the git proxy refuses them): prepare the release
   commit, then ask the owner to press *Run workflow*.
3. `.github/workflows/release.yml` checks tag = version = changelog section and that the tag is newer than the last
   release, builds the native runtime for all ABIs (mandatory), runs tests and lint, builds the release APKs signed with
   the stored key, verifies signer SHA-256 = `RELEASE_SIGNER_SHA256`, application ID, versionCode, not debuggable and
   alignment, then publishes a GitHub Release with per-ABI APKs, `Jarvis-Android.apk` and `SHA256SUMS.txt`.
4. Permanent link to the newest APK: <https://github.com/yiorgisT/jarvis/releases/latest/download/Jarvis-Android.apk>.

Required repository configuration (Settings → Secrets and variables → Actions): secrets `KEYSTORE_BASE64`,
`KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`; variable `RELEASE_SIGNER_SHA256`.
