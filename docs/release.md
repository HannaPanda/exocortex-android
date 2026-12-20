# Build, release and install

Three GitHub Actions workflows build the app. None of them needs a private server, account or credential, except the release signing key.

| Workflow | Trigger | Result |
| --- | --- | --- |
| `ci.yml` | Every pull request, every push to `main` | Lint, unit tests, debug APK as a download |
| `release.yml` | Tag `vMAJOR.MINOR.PATCH` on `main` | Signed release APK on the GitHub release page |
| `dependency-submission.yml` | Push to `main` | Dependency graph for Dependabot alerts |

## Supported SDK

| Item | Value |
| --- | --- |
| Minimum Android version | Android 12 (API 31) |
| Target SDK | 37 |
| Compile SDK | 37.2 |
| JDK for building | 21 |
| Tested device | Android 17, One UI 9.0 |

## Install a debug APK from CI

1. Open the CI run of the pull request or commit.
2. Download the artifact `exocortex-debug-<commit>`. It is a zip file with `app-debug.apk`.
3. Unzip it and install it: `adb install -r app-debug.apk`.

The debug app has the ID `io.github.hannapanda.exocortex.debug`. It installs next to a release build.

Each machine signs debug builds with its own debug key. A CI debug APK therefore cannot replace a debug APK that you built locally, and the reverse is also true. Android then reports `INSTALL_FAILED_UPDATE_INCOMPATIBLE`. To switch, uninstall first. This deletes the app data of the debug app:

```sh
adb uninstall io.github.hannapanda.exocortex.debug
```

## Set up release signing (once)

The release key defines the identity of the app. Android installs an update only if it has the same application ID and the same signing key. If the key is lost, no update is possible and every user must uninstall.

1. Create the key on a trusted machine. Do not create it in the repository folder.

   ```sh
   keytool -genkeypair -keystore exocortex-release.jks -alias exocortex \
     -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=eXocortex Android"
   ```

2. Store the keystore and both passwords in a password manager. Keep a second offline copy.
3. In the repository settings, create the environment `release`. Under deployment branches and tags, allow only tags that match `v*`.
4. Add these four secrets to the environment `release`:

   | Secret | Value |
   | --- | --- |
   | `EXO_RELEASE_KEYSTORE_BASE64` | The keystore file as base64 |
   | `EXO_RELEASE_STORE_PASSWORD` | Keystore password |
   | `EXO_RELEASE_KEY_ALIAS` | `exocortex` |
   | `EXO_RELEASE_KEY_PASSWORD` | Key password |

   Base64 on Linux: `base64 -w0 exocortex-release.jks`. Base64 in PowerShell: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("exocortex-release.jks"))`.

Rules for the key:

- Never commit the keystore. `.gitignore` blocks `*.jks`, `*.keystore` and `keystore.properties`.
- The workflow writes the keystore to a temporary file with mode 600 and deletes it after the build. It never prints a secret.
- Pull requests and forks never receive the secrets. Only tag pushes to this repository start the release workflow.

## Create a release

1. Merge all changes to `main`.
2. Tag the commit on `main` and push the tag:

   ```sh
   git tag v0.2.0
   git push origin v0.2.0
   ```

3. The workflow checks the tag format, checks that the commit is on `main`, runs lint and unit tests, and builds the signed APK.
4. The release page then has `exocortex-<version>.apk`, `SHA256SUMS` and `signing-certificate.txt`.

The workflow derives the Android `versionCode` from the tag: `MAJOR * 1000000 + MINOR * 1000 + PATCH`. Each new tag must therefore be higher than the previous one. Minor and patch must be at most 999.

If the signing secrets are missing, the workflow stops with an error and publishes nothing.

## Verify a release APK

1. Compare the checksum: `sha256sum -c SHA256SUMS`.
2. Compare the signing certificate. The SHA-256 digest must be the same for every release:

   ```sh
   apksigner verify --print-certs exocortex-0.2.0.apk
   ```

3. Verify the build provenance. It proves that this repository's workflow built the file:

   ```sh
   gh attestation verify exocortex-0.2.0.apk -R HannaPanda/exocortex-android
   ```

## Install and upgrade

- First install: `adb install exocortex-0.2.0.apk`, or open the APK on the device and allow the install.
- Upgrade: install the newer APK the same way. Android keeps the app data and the assistant selection.
- Android refuses an upgrade with a different signing key or a lower `versionCode`.

## Roll back

Android does not install an older `versionCode` over a newer one.

1. Preferred: roll forward. Revert the faulty change on `main` and tag a new patch version.
2. Only if that is not possible: uninstall the app and install the older APK. This deletes all app data. You must log in again and select the app as digital assistant again.

## Dependency scanning

- Dependabot opens weekly update pull requests for Gradle dependencies and GitHub Actions (`.github/dependabot.yml`).
- The dependency submission workflow sends the resolved Gradle dependencies to GitHub. Dependabot alerts then also cover transitive dependencies.
- All workflows pin actions to a full commit SHA. Dependabot updates these pins.

## Build metadata

Each release records:

- The Git commit. The release notes name it, and the APK contains it in `META-INF/version-control-info.textproto`.
- The SHA-256 checksum of the APK.
- The SHA-256 digest of the signing certificate.
- A signed SLSA build provenance attestation.

The release build runs without a Gradle cache and without the configuration cache. A bit-for-bit reproducible build is not verified yet.
