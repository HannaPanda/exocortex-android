# Spike #1: Assistant role and side-button invocation

Status: done, decision: go with path A

## Goal

Find out if eXocortex can replace the default digital assistant on the target device
without root, accessibility service or overlay permission. See issue #1.

## Test device

| Field | Value |
| --- | --- |
| Model | Samsung Galaxy S25 Ultra (SM-S938B) |
| Android | 17 (SDK 37) |
| One UI | 9.0 |
| Default assistant before test | Google (GSA VoiceInteractionService) |

## Build baseline

| Field | Value |
| --- | --- |
| minSdk | 31 |
| targetSdk | 37 |
| compileSdk | 37.2 (Compose 1.13 requires at least 37.1) |
| AGP / Gradle | 9.5.3 / 9.9.4 |
| Kotlin | 2.5.0 (AGP built-in Kotlin) |
| JDK | 21 |
| Permissions | none |

## Two entry paths in the spike app

- **Path A:** `VoiceInteractionService` + `VoiceInteractionSessionService`. The system shows
  a native session window over the current app. Requires a `recognitionService` entry; the
  app has a stub that always returns an error.
- **Path B:** activity with `android.intent.action.ASSIST`. The system starts a translucent
  activity.

The switch on the main screen disables the path A components to test path B alone.

## Evidence log

The app writes technical metadata to an internal log and to logcat (tag `ExoSpike`):
entry point, show flags, lock state, names of argument keys, and whether assist data,
structure, content and screenshot are present. It does not record input, screen text
or screenshots.

Read it from the PC:

```sh
adb logcat -s ExoSpike:I
```

## Test matrix

| # | Test | Path A | Path B |
| --- | --- | --- | --- |
| 1 | Role is offered in default apps settings | yes, listed under "Sonstige" | not tested cleanly |
| 2 | `createRequestRoleIntent(ROLE_ASSISTANT)` result | RESULT_CANCELED after ~60 ms, no dialog | same (app-level) |
| 3 | Side button long press from home screen | yes | |
| 4 | Side button long press from another app | yes, panel opens | nothing opens, see finding 11 |
| 5 | Dismiss returns to previous app | yes | |
| 6 | Keyboard input works in the panel | yes | |
| 7 | Cold start (app process killed) | system restarts VIS within 0.5 s, panel opens | |
| 8 | After reboot | yes, `onReady()` before first unlock press | |
| 9 | Locked device | **panel opens over keyguard** (`locked=true`) | |
| 10 | Role revoked (switch back to Google) | yes, side button opens Google again | |
| 11 | Assist data / screenshot available (flags only) | not sent (no SHOW_WITH_ASSIST) | |

## Findings

### 2026-12-20, path A

1. The assistant role is **not requestable** by the app. `RequestRoleActivity` closes
   after about 60 ms without UI and returns `RESULT_CANCELED`. The user must pick the
   app in Settings: Default apps, Digital assistant app. The app can open that screen
   with `Settings.ACTION_VOICE_INPUT_SETTINGS`.
2. The app qualifies for the role with `VoiceInteractionService` + session service +
   stub recognition service. One UI lists it under "Sonstige", below "Empfohlen von Galaxy".
3. After selection the role holder and `voice_interaction_service` both point to the app.
   `onReady()` is called right after selection.
4. Side button long press opens the native session over another app.
   - `showFlags = SHOW_SOURCE_ASSIST_GESTURE`
   - args: `invocation_type = 6` (AOSP value for power button long press),
     `invocation_time_ms`, `invocation_phone_state`, `ASSIST_DISPLAY_ID`, `SHOW_SESSION_ID`
   - `session.new` to `session.show`: about 16 ms (warm process).
5. No assist data, structure or screenshot arrived. `SHOW_WITH_ASSIST` was not set.
   Assumption: the system setting for screen context is off for a newly selected
   assistant. Belongs to issue #5.
6. Keyboard input works in the session window with `SOFT_INPUT_ADJUST_RESIZE`.
   Tapping outside the panel calls `hide()` and returns to the previous app.
7. **The session window opens over the lock screen** without unlocking
   (`isKeyguardLocked = true`). Consequence for all later slices: when locked, the app
   must not show backend data or run actions. It must ask the user to unlock first
   (`KeyguardManager.requestDismissKeyguard` or equivalent). Issues #5 and #6 already
   require "locked device fails closed".
8. The session object survives `hide()`. A second press calls `onShow()` again on the same
   instance. A new session is created only in a new process. UI state must be reset in
   `onShow()` if each invocation should start empty.
9. `am force-stop` does not keep the app down: the system rebinds the
   `VoiceInteractionService` within about 0.5 s. After reboot `onReady()` runs before
   the first unlock. A true cold start of the panel is therefore rare.
10. No root, no accessibility service, no overlay permission, no runtime permission.

### 2026-12-20, path B and role revocation

11. Path B was tested by disabling the voice interaction components at runtime. The side
    button then does nothing. Cause from the system log:
    - One UI still resolves the digital assistant to the app (`run digital assistant`).
    - SystemUI calls `startAssistActivity` with `ACTION_ASSIST`, but the target component
      is still the disabled `ExoVoiceInteractionService` from the `assistant` setting.
    - `ActivityTaskManager` rejects the start with result `-92` (`START_CLASS_NOT_FOUND`).

    The runtime switch does not make the system re-resolve the assistant. The result says
    nothing about a build that only has the `ACTION_ASSIST` activity. Such a build would
    need its own install and a new selection in Settings.
12. Selecting Google again in Settings works at once. The next side button press opens
    Google. `onShutdown()` of our service is not guaranteed to be called.
13. One UI logs every side button invocation with the assistant package name
    (`EID_INVOKE_DIGITAL_ASSISTANT`, `InvocationType=Side button`, `LockState`).

## Decision

**Go.** Path A (`VoiceInteractionService` + native `VoiceInteractionSession`) meets every
acceptance criterion of issue #1 on the target device:

- selectable as default digital assistant,
- opens with side button long press over any app, from the home screen and after reboot,
- minimal UI without backend,
- no root, accessibility service, overlay or runtime permission.

Path B (`ACTION_ASSIST` activity) is not needed. A clean test of path B is not planned.
The runtime switch between the paths is removed in slice 2.

### Requirements for later slices

| Topic | Requirement | Issue |
| --- | --- | --- |
| Onboarding | The app cannot request the role. It must explain the steps and open `ACTION_VOICE_INPUT_SETTINGS`. | #2 / #3 |
| Lock screen | The session opens over the keyguard. When locked, show no backend data and run no actions. Ask the user to unlock. | #3, #5, #6 |
| Session reuse | The session instance survives `hide()`. Reset or restore UI state in `onShow()` on purpose. | #3 |
| Recognition service | The stub stays until voice input (#4) replaces it. | #4 |
| Screen context | No assist data arrives by default. Requesting it is part of #5. | #5 |

### SDK baseline

minSdk 31, targetSdk 37, compileSdk 37.2. Tested only on Android 17 / One UI 9.0.
