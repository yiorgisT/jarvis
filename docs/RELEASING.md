# Releasing and maintaining the yiorgisT/jarvis fork

This guide covers the one-time signing setup, every release after it, and taking in updates from
[judejulius/jarvis](https://github.com/judejulius/jarvis) without losing the fork's own changes.

## 1. One-time: create the release signing key

Android installs an update only if it has the **same application ID** (`com.jarvis.assistant`) and is signed with the
**same certificate** as the installed app. So create the key once, keep it forever, and never create a new one.

Do this **on your own computer**, not in a cloud session or CI. You need a JDK (`keytool`; Android Studio includes one).

```bash
keytool -genkeypair -v \
  -keystore jarvis-release.jks -storetype PKCS12 \
  -alias jarvis -keyalg RSA -keysize 4096 -validity 36500 \
  -dname "CN=Jarvis (yiorgisT fork)"
```

- `keytool` asks for a password. Use a long random one from a password manager. With PKCS12 the key password is the
  same as the keystore password.
- The validity of 36,500 days (100 years) means the certificate never expires while the app is in use.

**Back it up now.** Store `jarvis-release.jks`, the alias (`jarvis`) and the password in your password manager, and keep
a second copy offline (for example an encrypted USB drive). If the keystore or password is lost, no future APK can update
the installed app: everyone would have to uninstall it, losing its data.

Never put the keystore in the repository, in an issue, in chat, or in a build artifact. `*.jks` and `*.keystore` are
git-ignored.

## 2. One-time: store it as GitHub secrets

Print the certificate fingerprint (the release workflow checks every APK against it):

```bash
keytool -list -v -keystore jarvis-release.jks -alias jarvis | grep 'SHA256:' | sed 's/.*SHA256: //; s/://g'
```

Base64-encode the keystore for the secret:

| System | Command |
|---|---|
| Linux | `base64 -w0 jarvis-release.jks > jarvis-release.jks.b64` |
| macOS | `base64 -i jarvis-release.jks -o jarvis-release.jks.b64` |
| Windows PowerShell | `[Convert]::ToBase64String([IO.File]::ReadAllBytes("jarvis-release.jks")) \| Set-Content -NoNewline jarvis-release.jks.b64` |

In GitHub open **yiorgisT/jarvis → Settings → Secrets and variables → Actions**:

| Kind | Name | Value |
|---|---|---|
| Secret | `KEYSTORE_BASE64` | the contents of `jarvis-release.jks.b64` |
| Secret | `KEYSTORE_PASSWORD` | the keystore password |
| Secret | `KEY_ALIAS` | `jarvis` |
| Secret | `KEY_PASSWORD` | the same password (PKCS12) |
| Variable (Variables tab) | `RELEASE_SIGNER_SHA256` | the 64 hexadecimal digits printed above |

Or with the GitHub CLI on your computer: `gh secret set KEYSTORE_BASE64 -R yiorgisT/jarvis < jarvis-release.jks.b64`,
`gh secret set KEYSTORE_PASSWORD -R yiorgisT/jarvis` (it prompts), and so on, and
`gh variable set RELEASE_SIGNER_SHA256 -R yiorgisT/jarvis --body <digits>`.

Then delete `jarvis-release.jks.b64`. Secrets can be replaced later but never read back, so your backup is the only copy
you can retrieve.

Also check that Actions is enabled for the fork: **Actions** tab → *I understand my workflows, go ahead and enable them*.

## 3. Every release

1. Work is merged into `master` and CI is green.
2. In `gradle.properties` raise `jarvis.versionName` (`major.minor.patch`; minor and patch below 1000). The versionCode
   follows automatically: `0.2.0` → 2000, `0.2.1` → 2001, `1.0.0` → 1000000.
3. In `CHANGELOG.md` move the entries from **Fork — Unreleased** into a new `## [<version>] - <YYYY-MM-DD>` section.
4. Commit (`Release <version>`), push to `master`, wait for CI.
5. Start the release, either way:
   - **From GitHub (no local git needed):** *Actions → Release → Run workflow*, branch `master`, *Run workflow*.
     The workflow creates the tag `v<version>` on the commit it built.
   - **From your computer:** `git tag v<version> && git push origin v<version>`.

   (Claude Code cloud sessions can't push tags, so ask Claude to prepare the release commit and then use the button.)
6. The **Release** workflow publishes `https://github.com/yiorgisT/jarvis/releases/tag/v<version>` with:
   `Jarvis-Android.apk` (universal), `Jarvis-v<version>.apk` (universal), one APK per ABI and `SHA256SUMS.txt`.
   Release assets stay until you delete them. The newest universal APK is always at
   <https://github.com/yiorgisT/jarvis/releases/latest/download/Jarvis-Android.apk>.

The workflow refuses to publish if: a secret or the fingerprint variable is missing; the tag is not `v<versionName>`;
the changelog has no section for it; the tag is not newer than the previous release; the on-device runtime failed to
build for any ABI; tests or lint fail; or any APK has a different signer, application ID or versionCode, is debuggable or
is misaligned. Fix the cause, delete the tag (`git push origin :refs/tags/v<version>` and `git tag -d v<version>`) and
tag again. A tag whose release was already published should not be reused; release the next patch version instead.

**Installing:** a phone that has a debug build (signed with a debug key) or the upstream author's release (a different
key) installed must uninstall it once before installing this fork's first release. After that every release updates
in place.

## 4. Branches and upstream updates

| Branch | Purpose |
|---|---|
| `master` | The fork's releasable line. All releases are tagged here. No force pushes. |
| `feature/<name>`, `fix/<name>` | Your changes. Open a pull request into `master`; CI must pass. |
| `sync/upstream-<YYYYMMDD>` | Upstream updates being merged. Pull request into `master`. |

Remotes in a local clone: `origin` = `https://github.com/yiorgisT/jarvis`, `upstream` = `https://github.com/judejulius/jarvis`
(`git remote add upstream https://github.com/judejulius/jarvis`).

To take in upstream changes:

```bash
scripts/sync-upstream.sh          # creates sync/upstream-<date> from master and merges upstream/master into it
# resolve any conflicts, keeping the fork's changes (see below), then:
./gradlew assembleDebug testDebugUnitTest lintDebug
git push -u origin sync/upstream-<date>      # open a pull request into master
```

Merging (not rebasing) keeps upstream's history intact, so later syncs only bring what is new. Avoid GitHub's
**Sync fork** button: it merges straight into `master` without CI.

Where conflicts usually happen and what to keep:
- `.github/workflows/*.yml`: keep the fork's versions (SDK/NDK pinning, `Jarvis-Android.apk`, release checks), and add
  any new upstream steps.
- `app/build.gradle.kts`: keep the fork's version lines (`jarvisVersionName`/`jarvisVersionCode`); take upstream's
  dependency and feature changes.
- `CHANGELOG.md`: keep both. The fork's sections stay at the top; upstream's `[Unreleased]` section stays below them.
- `CONTRIBUTING.md`, `README.md`: keep both; the fork changed only the release steps and a one-line fork notice.

Record each sync in `CHANGELOG.md` under **Fork — Unreleased** ("Merged upstream judejulius/jarvis up to `<sha>`").
