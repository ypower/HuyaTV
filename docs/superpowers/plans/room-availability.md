# Room availability and recovery

User reports ended live rooms still rotate CDNs, and paid rooms are not recognized. Paid-room evidence will be supplied around 21:00; do not invent payment flags or classify all HTTP403 responses as payment requirements.

Confirmed causes: recoveries can reopen cached/alternate sources without checking room metadata; background renewal discards an explicit OFF result as a network-like failure; queued native callbacks can restart recovery after a terminal error.

First fix: represent confirmed OFF as a typed terminal room exception, expose a lightweight profile-only availability check, check it before automatic live CDN/cached reconnect, stop playback/danmaku and invalidate pending actions on confirmed unavailable status on both targets. Preserve network-failure recovery, pause intent, manual retry and legitimate live-to-loop transitions.

TDD shared OFF/unknown/loop parsing and profile-only checks; Android actual recovery/background callback tests; Windows native event injection. Run paired tests/lint/build. Do not publish a combined paid-room fix without the user's real paid-room response. Keep released 1.0.2 available while validating this branch.

## Phase 1 result

- Confirmed OFF now stops both players, clears pending recovery and holds the ended prompt. Unknown status/network failures remain distinct and do not imply payment or offline status.
- Cached recovery, CDN changes and automatic adaptation all use the availability gate. Background renewal handles typed terminal results instead of logging them only. Explicit retry can restore playback; stale callbacks cannot clear the terminal prompt.
- Shared tests observed two failures before the shared fix; Android real OFF renewal failed before the activity fix. Windows local VLC cached-recovery and actual adaptive-tick probes both failed with zero profile requests before the corresponding fixes, then passed.
- Final scripts/verify-both.ps1: Android 218 tests, Windows 157 tests, no failures/errors, Android lint no errors, debug APK and desktop installDist built. Local VLC probes used a generated WAV and scripted profile responses, not real-room or Fire TV acceptance.
- No version bump, release publication or main-branch change. Paid-room classification awaits the user's official-client evidence around 21:00; do not claim it fixed yet.

## Phase 2 evidence and design

User supplied active paid rooms 154825 and 30608702; official client offers 180-second preview then requires a viewing pass. Direct anonymous profile responses for both contain liveStatus=OFF, realLiveStatus=ON, data.isRoomPay=true, liveData.isRoomPay=1 and liveData.roomPay.isRoomPay=1. Free controls: 485503 ON/ON/false, 29385237 REPLAY/REPLAY/false.

Paid classification must precede masked OFF. Use the computed top-level payment flag when present, then observed legacy nested fields; both explicit statuses OFF still mean offline. Initial room loading and automatic recovery return ACCESS_REQUIRED before obtaining media or credentials. Shared presentation marks paid rooms; Windows stores PAID and both home views display 付费直播. No trial timer, purchasing, authorization or protected-stream support is added.

Observed RED: both real-room fixtures classified OFFLINE, home showed 未开播, and nested active payment flags were ignored. Live production repository probe after fix recognizes both ACCESS_REQUIRED using one profile request and zero media/credential requests, while free control remains LIVE. Raw captures stay outside the repository; test resources retain only anonymized state fields.

Final phase-2 gates: Android Debug/Release each 224 tests, Windows 162 tests, no failures/errors and no lint errors. Native local fixtures pass paid/cached and paid/adaptive as well as both OFF modes. A real free live room ran 330 seconds with every post-startup one-second media-time sample advancing, no decoder reset, one retained-connection credential renewal and one lost video frame. Packaged Windows 1.0.3 launcher decoded the live control. Fire TV hardware and paid authorization/trial playback were not tested or implemented.
