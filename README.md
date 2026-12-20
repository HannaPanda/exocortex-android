# eXocortex for Android

Native Android client that replaces the default digital assistant with eXocortex.
Status: spike stage. See the issues for the roadmap.

## Requirements

- JDK 21 (`JAVA_HOME`)
- Android SDK with platform 37.2 and build-tools 37 (`ANDROID_HOME`)
- Device with Android 12 (API 31) or newer. Tested on Android 17 / One UI 9.0.

## Build and install

```sh
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Use as assistant

1. Open Settings, Apps, Default apps, Digital assistant app.
2. Select **eXocortex**.
3. Samsung: Settings, Advanced features, Side button, Press and hold: Digital assistant.
4. Long-press the side button.

Spike results: [docs/spike-01-assistant-role.md](docs/spike-01-assistant-role.md).
