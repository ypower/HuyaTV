# Android boot update design and implementation

User requests APK-only automatic checking/downloading after television boot. Prior authorization delegates implementation details. Windows keeps its existing behavior; this platform-specific exception is documented.

## Behavior

- On BOOT_COMPLETED or MY_PACKAGE_REPLACED, schedule a network-constrained persisted JobScheduler job. App startup schedules a supplemental check; successful startup checks are throttled for six hours, boot and manual checks bypass that throttle.
- Query only the public ypower/HuyaTV latest stable GitHub release. Reject prereleases, drafts, older/equal versions, unexpected APK names/URLs, missing SHA-256 digests and oversized files.
- Production probe encountered anonymous GitHub API quota exhaustion. Prefer the latest release's public update.json asset, with the API as fallback. Publish the manifest using scripts/write-update-manifest.ps1 alongside every stable APK.
- Download through Android DownloadManager to app-owned external files. Persist download identity and release metadata, avoid duplicate downloads, recover across process death/reboot, retry interrupted/failed work.
- Verify downloaded bytes, APK package, strictly newer versionCode, versionName and the installed signing identity before exposing installation.
- Home screen has a manual update/status button. Only a foreground MainActivity offers an installation prompt. Never launch an installer at boot, from a download receiver or over PlayerActivity. Android/Fire OS installation approval remains required; return from source-permission settings resumes the user-requested install.
- Only expose the verified APK through a read-only FileProvider with temporary URI permission. Keep prior user data and signing key.

## Tasks and verification

1. TDD update metadata/version selection and Android boot scheduling / download state / artifact validation.
2. Implement update repository, scheduler/service/receivers, verified installer and home status/prompt lifecycle.
3. Verify malformed releases, downgrades, hashes/signatures/package mismatch, duplicate jobs/downloads, network failure and persisted pending updates. Test receiver/main integration without real account/network side effects.
4. Update feature parity/README. Root version 1.0.2/code9, build paired targets and release APK with original certificate; Windows version metadata stays aligned with no updater behavior added.
5. Review and package APK, matching source and Windows portable. Test release metadata against public v1.0.1 without downloading/installing a nonexistent newer release; do not claim Fire TV hardware/real installer acceptance without a device.
