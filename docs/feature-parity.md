# Android / Windows feature contract

The user requires future functional changes to be implemented and verified on both targets in the same iteration. UI layouts may follow each platform's input conventions; the features and data semantics must agree.

Explicit user exception (2026-12-11): automatic boot/startup release checking and APK downloading applies only to Android / Fire TV. Windows retains manual release downloads; matching version metadata and the shared playback functionality remain maintained together. Boot work is best effort under OS scheduling and force-stop restrictions; opening the Android app schedules a supplemental check. Installation always requires system approval.

| Feature | Shared behavior / release acceptance |
| --- | --- |
| Sources | Huya live rooms, room loops, paged historical video catalogue, direct official room/video links; no Douyu/Bilibili |
| Quality | Backend names and order, distinct same-rate gears, current-quality CDN/protocol switching, no1080p cap, decoder capability respected |
| Playback | Auto/manual quality, bounded source recovery, token refresh, pause/seek intent preserved, diagnostics and actionable retry |
| Seek controls | Seekable VOD/loops: tap5s, hold after450ms repeats every250ms without OS-repeat duplication; each repeat grows to10/20/30s after2/5/10s held. New gestures reset speed; release/focus loss/dialog/lifecycle stop cancels. Keep pause intent and show target/total plus gesture delta; LIVE remains unseekable. |
| Seek audio | Temporarily mute player audio while seeking; after release restore once settled after250ms grace, bounded5s fallback. Preserve initial volume/mute and explicit user mute changes; cancel/source change/error/teardown restores. Never alter OS volume. |
| Messages | Long player/pay/error text wraps within the viewport and scrolls when necessary; action buttons remain reachable. Windows home failures wrap too. |
| Transient status | Loading/buffering/recovery uses a compact status indicator, never the large error panel or an idle-chrome wake. READY clears temporary status; actionable failures retain full details. |
| Room availability | Confirmed OFF stops automatic reconnect/CDN/adaptive switches. Active room-pay flags take precedence over masked OFF; both targets show viewing-pass guidance and a paid home badge. Paid authorization, purchasing and official trial playback are unsupported; generic HTTP403 is not classified as a paywall. |
| History | Standalone VOD resume persists across app restarts; near-end records clear; room loops use current server position |
| Idle controls | Five seconds without interaction clears ordinary playback chrome in windowed/fullscreen playback; input wakes it; errors and dialogs remain usable |
| Account | Official Huya APP QR login, real profile nickname, cancellation/expiry/re-login/logout; encrypted local session, no bundled credentials |
| Following | Automatic pull after login and periodic foreground refresh, visible manual bidirectional sync, add while logged in pushes follow |
| Deletion | Local-only removal remains hidden after future pulls; account unfollow is an explicit confirmed action; private local pins stay local |
| Synchronization | Durable account-scoped versioned intents, bounded retry, server readback before success, no stale-result commit, no resurrection of phone-unfollowed linked local copies |
| Home | Cover matrix with status/title, account name and sync status, room entry, keyboard/remote/card management and paging/scalable scrolling |
| Danmaku | Off for each newly opened player; density sparse/rich, area top/bottom/full, persisted display settings, bounded noncolliding text, no chat sending |
| Danmaku lifecycle | Connect only while enabled, close sockets/tasks on exit/background, stop/clear display during pause/buffer, receive errors independent of video |
| Shared limitation | Standalone historical videos currently lack a verified historical danmaku source. Show an explicit unavailable message; never insert present live-room chat into old recordings |
| Delivery | APK + Windows x64 EXE portable ZIP + common matching source + validation, one root version definition |

`scripts/verify-both.ps1` runs the Android and Windows automated gates together. Native decode/overlay/fullscreen and real account operations also require the corresponding integration probes or user acceptance; test doubles alone must not be reported as hardware/account verification.
