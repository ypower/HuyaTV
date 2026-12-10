# Windows x64 APK Parity Implementation Plan

> **For agentic workers:** Use superpowers:executing-plans or dispatch independent account/player tasks with superpowers:dispatching-parallel-agents. User has explicitly delegated design and requested immediate implementation.

**Goal:** Bring Windows x64 to the existing APK feature set and make updating both targets a standing project requirement.

**Architecture:** Keep Kotlin/JVM Swing and bundled VLC for Windows. Reuse Android-independent Kotlin protocol, quality, recovery and danmaku code. Isolate platform persistence/UI adapters; account operations have durable account-scoped queues and readback confirmation. Windows overlays must draw over native video in windowed and fullscreen modes.

**Tech Stack:** Kotlin 2.3, JDK17, Swing, VLCJ/VLC3 x64, OkHttp, JNA, existing Android Gradle/Media3 project.

**Spec:** User requests all APK functionality on x64 and simultaneous updates going forward. APK test5 is the behavioral reference; its standalone historical-video danmaku limitation also applies to Windows.

## Global constraints

- Preserve existing Windows local favorites; default each newly opened player to danmaku off.
- Real nickname, automatic following pull after QR login, manual bidirectional sync, durable retries, account isolation, local-only delete/hide, explicit account unfollow and private local pin.
- Backend quality labels/order, same-rate gears, no1080p cap; live/loop/VOD, VOD resume, 5s idle chrome hide, errors/retry, diagnostics, source recovery.
- No user credentials in deliverables; Windows session encrypted with OS protection. No real account follow writes during probes without a concrete authorized test.
- Ship portable EXE with runtime/VLC and complete matching source in outputs; retain old versions.

## Review focus

- Stale login/sync requests after dialog cancel, account switch or app close must not commit.
- Phone unfollow must not be resurrected by a manual merge; local deletion must survive remote snapshots and aliases.
- VLC native video must not cover Swing danmaku or input controls; overlay bounds follow fullscreen, move and resize.
- Pausing/seeking/resuming VOD and changing quality/line must preserve intent and position; errors remain actionable when chrome hides.
- Login, media and socket failures must remain independent and bounded.

## Account and collection

- [x] Add failing desktop tests for account persistence/merge/hide/queue isolation/auto-sync.
- [x] Implement DesktopAccountController(stateDir, local, changed), QR dialog and encrypted vault. Public API: signedIn/nickname/status/busy; visibleRooms(), followState(id), add(room,onlyLocal), deleteLocal(room), unfollow(room), synchronize(mergeLocal), start(), resume(), showAccount(window), restoreHidden(), close().
- [x] Reuse shared account protocol and common favorite rules where practical; cover network errors and stale generations with fake account service tests.
- [x] Run desktop account tests, review integration, avoid real-account mutations.

## Playback and danmaku

- [x] Add failing tests for backend quality/line identity, resume history, idle chrome, default-off danmaku and settings.
- [x] Update NativePlayer plus focused support files: settings dialog, heavyweight-safe overlay, lifecycle cleanup, diagnostics, VOD resume, source/auth recovery and adaptive behavior parity.
- [x] Keep NativePlayer constructor compatible with Main.kt; introduce optional stateDir parameter and report public API changes to root.
- [x] Test live/loop/VOD native decoding, overlay visibility and cleanup; verify pause/seek/fullscreen and quality/source changes.

## Integration and delivery

- [x] Wire account actions, nickname, auto/manual sync, local delete/private/unfollow menus and collapsible home input into Main.kt.
- [x] Record permanent APK/x64 parity requirement in AGENTS.md, update README and feature matrix; add joint verification/release script.
- [x] Run all Windows and Android tests/lint/build; render actual desktop UI and verify packaged launcher/components/x64 machine type.
- [x] Package Windows test6, corresponding APK and matching source; hash/archive verification and precise validation report.
