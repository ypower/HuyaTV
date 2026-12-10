# Huya Fire TV Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Deliver a buildable Huya-only TV client and APK with resilient live/replay playback.
**Architecture:** JVM-testable parsing and selection policies feed a repository and a Media3 player. Native Activities provide remote-friendly room/replay navigation; the player distinguishes live, looping VOD and archived VOD.
**Tech Stack:** Kotlin2.3.0, AGP8.13.2, Gradle8.13, JDK17, Media3 1.11.1, OkHttp, Gson, JUnit4.
**Spec:** docs/superpowers/specs/2026-12-10-huya-firetv-design.md

## Global Constraints
- Package io.github.huyatv.firetv, minSdk24, compileSdk36, targetSdk34, buildTools36.0.0.
- Huya only. Default room29385237; Chinese native Views; no Google Play dependency.
- Normal speed, bounded buffers/memory and logs. Preserve VOD position across recovery; never seek live streams to a VOD timestamp.
- HTTPS and correct request headers. Publicly accessible playback only.
- User declined device connection for now: report Fire TV verification pending.

## Review Focus
- Malformed/offline/changed webpage data must show a useful error, not crash or silently use another room.
- A REPLAY room with no FLV streams must play its VOD/HLS and honor videoSyncTime.
- Repeated buffering must reduce quality or change endpoint with cooldown, not loop immediate reconnects at unchanged quality.
- Asynchronous network results after navigating away must not mutate the old Activity/player.
- Pausing, backgrounding, switching quality and resuming must retain the intended play state and VOD position.

### Task 1: Tested parser and adaptive playback policy
**Files:** app/src/main/java/io/github/huyatv/firetv/core/{Models,Inputs,HuyaParser,HuyaSigner,AdaptivePolicy}.kt; corresponding app/src/test files and sanitized fixtures; Gradle configuration.
**Interfaces:** RoomInfo(id,title,nickname,uid,state,initialPositionMs,streams); StreamVariant(id,url,label,bitrate,cdn,protocol); VideoInfo(id,title,cover,date); HuyaParser.parseProfile(roomId,json), parseLiveStreams(html,uid), parseVideo(html), parseVideos(html); AdaptivePolicy.chooseInitial/decide with explicit snapshots and switch timestamps.
- [ ] Write tests for invalid room input, profile REPLAY with no FLV, balanced JSON extraction, HLS/FLV endpoint parsing, video definitions, and throughput/rebuffer recovery cooldown.
- [ ] Run :app:testDebugUnitTest and observe missing behavior fail before implementation.
- [ ] Implement pure parsing and policies, pin independent expected values, include malformed and empty data.
- [ ] Run the full unit suite and commit a passing deliverable.

### Task 2: Repository and television navigation
**Files:** data/{HuyaRepository,RoomStore}.kt, MainActivity.kt, app manifest and resources.
**Interfaces:** HuyaRepository.loadRoom(input), loadVideos(roomId,page), loadVideo(videoId); blocking methods run on owned executor, bounded HTTP timeouts and response sizes; RoomStore persists IDs and VOD progress.
- [ ] Test real fixture-based room/video resolution and pagination/input boundaries before implementing branches.
- [ ] Implement room entry/favorites, live-or-loop entry, history replay pages and direct Huya video input, loading/error/retry states and Activity cancellation guards.
- [ ] Probe room29385237 and at least one currently live public room with the production repository; verify consecutive HLS segments.
- [ ] Run full unit suite and assembleDebug; commit.

### Task 3: Resilient player and diagnostics
**Files:** PlayerActivity.kt, playback/{PlaybackCoordinator,Diagnostics}.kt; tests for recovery and lifecycle state.
**Interfaces:** Player takes room/video identifiers and refreshes signed URLs via repository. RecoveryPolicy consumes selected source, endpoint failures, buffer/throughput/time; returns hold/switch/refresh with preserved desired play state and position.
- [ ] Write and observe failing recovery tests for low bandwidth, retry cooldown, exhausted endpoints, manual-mode behavior and VOD position/pause preservation.
- [ ] Implement Media3 playback with time/memory bounded buffering; HLS adaptive selection where available and explicit source switching otherwise; hardware decoder fallback, correct headers, retry and URL refresh; constant1x speed.
- [ ] Add remote controls, quality/endpoint menus, diagnostics, lifecycle release/recreate, VOD seeking and resume, room-loop sync and repeat.
- [ ] Run unit tests, lintDebug and assembleDebug. If emulator available, test install, launch, remote navigation, playback past multiple segments, background/resume and error recovery.
- [ ] Commit and obtain one fresh whole-project review; fix important findings with regression tests.

### Task 4: Package reproducible deliverables
**Files:** README.md, docs/validation.md, scripts/build.ps1 and outputs deliverables.
- [ ] Generate checked Gradle wrapper, record dependency versions, signing identity and reproducible build steps.
- [ ] Run fresh full suite/lint/build and APK manifest/signature checks; document actual evidence and limits.
- [ ] Export source without caches/build/local paths and APK to outputs; verify archive and APK SHA-256.
- [ ] Deliver concise install instructions and the pending Fire TV stability test.
