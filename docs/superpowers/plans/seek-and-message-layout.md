# Seek controls and readable player messages

User requests viewer-card entitlement playback feasibility, short/held seeking, seek-position feedback, and readable long prompts on TV/desktop. Prior authorization delegates routine design decisions and paired changes.

Current root causes: Media3 seek increment15s; directional events can reach the default timebar with percentage-based increments. Desktop key-press repeat is unbounded and ignores release. Android message panel couples wrap-content with fixed620dp text constraint; desktop messages use single-line labels.

Implement shared 5s gesture step, 450ms hold threshold, 250ms repeat interval without catch-up bursts. Short press moves once; held repeats continue independently of OS repeat; release, focus loss, dialogs and lifecycle stop cancel the gesture. Preserve pause intent, clamp duration bounds and suppress LIVE seeking. Show target/total and cumulative gesture delta, update while held and dismiss after a short grace period. Keep toolbar/dialog focus navigation usable.

Make player/status/error content wrap to current viewport and scroll when long, with retry/close controls visible. Test TV small/normal resolutions, large text and desktop resizing; inspect rendered artifacts.

Paid playback: current QR login provides account/following session only; no supported viewer-pass playback entitlement/license interface has been identified in public official documentation. Do not remove paid-room gating merely on login, transfer an unverified entitlement or inspect/bypass protected playback. Record the current integration boundary; implement only a documented official authorization path if one is available.

TDD gesture timing/clamps/feedback, platform event routing and long-message layout. Serialize Gradle runs because the shared cache lock cannot support concurrent sandbox builds. Paired tests/lint/build, native local seeking/position/pause/message verification, same signing identity and versioned deliverables before release.

Final verification: Android Debug/Release each232 tests, Windows169 tests, zero failures/errors and zero lint errors; both distribution builds passed. Android native rendering verified640x360 and1920x1080 message bounds/wrapping/retry. Generated120-second PCM media with actual VLC verified5s tap, duplicate suppression, held repeat, release/focus/popup/pause cancellation, pause intent, feedback target/total/actual delta and expiry, plus initial Canvas focus. Narrow/wide desktop prompt renders inspected. Final packaged Windows1.0.4 launcher decoded a free live control (506 video frames, error=false). Fire TV hardware, installation and real paid entitlement playback were not tested. Streaming/account protocols were unchanged.

Review corrections: Media3 targets use current position rather than feedback-grace state; Windows arrow routing preserves focused controls and captures only held releases. Viewport-dependent Android panel dimensions are set before child measurement. Controller pause cancels held seeking; LIVE arrows wake controls without seeking. Read-only re-review found no remaining Critical/Important defect before final gates.
