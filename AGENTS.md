# Project requirements

- The user requires Android APK and Windows x64 to receive the same functional changes. Maintain both targets in this repository in each feature change; do not defer the Windows UI or ship a stale portable binary while claiming parity.
- Reuse platform-neutral Kotlin protocol, quality, adaptation, recovery and danmaku logic wherever practical. Native Android/Swing controls and Media3/VLC backends may differ while preserving user behavior.
- Treat `docs/feature-parity.md` as the release checklist. Explicit source/platform limitations must be documented for both targets, including unavailable historical-video danmaku.
- Versions come from the root `version.properties`. Update Android and Windows builds and their matching source archive together. Keep package/signing identity and migrate existing user data without discarding favorites, sessions or resume history.
- For feature work, run the Android tests/lint/APK build and Windows tests/distribution build using `scripts/verify-both.ps1`, then validate the packaged x64 launcher and relevant native playback/UI behavior. Platform-specific fixes need only the checks that address the changed behavior, plus shared tests if common code changes.
- Never persist account cookies in plaintext. Use Android Keystore or Windows DPAPI. Keep real credentials out of source, logs, probes and deliverables. Fake-account tests are not a substitute for real account write verification; state that boundary accurately.
- Deliver both APK and complete Windows portable ZIP with runtime/VLC, matching source, and validation results. Preserve previously delivered versions. Use the conversation's authorized outputs directory.
