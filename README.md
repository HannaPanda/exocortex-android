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

## Connect to your server

The app needs an eXocortex deployment with app sign-in (backend issue #434).

1. Open the app. Enter the address of your server, for example `exocortex.example.org`. The app accepts HTTPS only.
2. Tap **Im Browser anmelden**. The sign-in page of your server opens in the browser.
3. Sign in there and confirm the app. The browser returns to the app.
4. Tap **Verbindung prüfen**. The app lists your workspaces.
5. Optional: send a test question. The answer comes from your server's assistant.

Each sign-in appears in the web app under Settings, Connections, "Angemeldete Apps". Sign the phone out there, or with **Abmelden** in the app.

Security:

- The app stores tokens encrypted with a key in Android Keystore. The key works only while the phone is unlocked.
- Backup and device transfer exclude all app data.
- The app logs no tokens and no conversation content.
- Release builds trust only system certificate authorities. Debug builds also trust user-installed CAs, for tests against a local server.

API details: [docs/api-contract.md](docs/api-contract.md).

## Code layout

| Package | Content |
| --- | --- |
| `net` | HTTP client, server address check, error model |
| `auth` | PKCE, sign-in, token storage, refresh |
| `api` | REST endpoints and models |
| `ui` | Screens and view models |
| `assist` | Assistant role, voice interaction session (spike #1) |

Unit tests run against a mock server with the contract fixtures in `app/src/test/resources/contract/v1/`.

## Use as assistant

1. Open Settings, Apps, Default apps, Digital assistant app.
2. Select **eXocortex**.
3. Samsung: Settings, Advanced features, Side button, Press and hold: Digital assistant.
4. Long-press the side button.

Spike results: [docs/spike-01-assistant-role.md](docs/spike-01-assistant-role.md).
