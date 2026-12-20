# eXocortex for Android

[![CI](https://github.com/HannaPanda/exocortex-android/actions/workflows/ci.yml/badge.svg)](https://github.com/HannaPanda/exocortex-android/actions/workflows/ci.yml)

Native Android client that replaces the default digital assistant with eXocortex.
Status: early development. See the issues for the roadmap.

## Supported devices

- Android 12 (API 31) or newer.
- Target SDK 37. Tested on Android 17 / One UI 9.0.

## Install

Release APKs: see the [releases page](https://github.com/HannaPanda/exocortex-android/releases).
Debug APKs: every CI run has one as a download.
Details, verification, upgrades and rollback: [docs/release.md](docs/release.md).

## Build

Requirements:

- JDK 21 (`JAVA_HOME`)
- Android SDK with platform 37.2 and build-tools 37 (`ANDROID_HOME`)

```sh
./gradlew lint testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The debug app has the ID `io.github.hannapanda.exocortex.debug` and installs next to a release build.

## Use as assistant

1. Open Settings, Apps, Default apps, Digital assistant app.
2. Select **eXocortex**.
3. Samsung: Settings, Advanced features, Side button, Press and hold: Digital assistant.
4. Long-press the side button.

Spike results: [docs/spike-01-assistant-role.md](docs/spike-01-assistant-role.md).
