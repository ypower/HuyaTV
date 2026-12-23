# Compact transient playback status, accelerated seeking and seek audio

User feedback on1.0.4: routine buffering uses the large error panel; held seeking stays5s; seek audio stutters. Paid entitlement is explicitly deferred.

Root causes: Android showMessage routes loading/buffering/recovery and fatal errors to one65%-viewport panel and wakes chrome; shared SeekGesture.repeat always uses STEP_MS. Android has no temporary seek volume guard; desktop mute is a user toggle only.

Keep5s taps and450ms hold delay/250ms repeat; raise each repeat step to10s after2s held,20s after5s and30s after10s, bounded/no catch-up, reset on new gesture/direction. Target/total feedback and pause intent stay intact.

Transient status becomes compact/nonfocusable and cannot wake idle controls; actionable failures retain readable bounded scrolling and retry. READY clears temporary status. Keep error severity explicit.

Temporarily mute only player audio during seek; preserve initial volume/user mute state, including explicit mute changes. After release, wait250ms and settled playback/seek acknowledgement before restoration, with5s fallback. Cancellation, pause, focus loss, source change, error and teardown restore immediately. Repeated gestures during grace retain the original state. Never change OS volume.

TDD shared acceleration boundaries/reset and no catch-up, Android compact/fatal/READY and audio lifecycle, desktop compact/error mode and mute guard. Serialize shared Gradle. Paired tests/lint/build, native generated-media controls/audio checks and final portable launcher check before versioned paired delivery. No stream signing/account/protocol changes.
