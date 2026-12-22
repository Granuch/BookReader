# Building, tests and releases

## Build it yourself

JDK 17 and the Android SDK (platform 37.1, build-tools 36.0.0)

```sh
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Install it on a connected phone with:

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Signed release

`./gradlew assembleRelease` signs the APK when the project root has a `keystore.properties` file with one line, `signing=<path>`. The path leads to a properties file outside the project with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Without it the release APK is left unsigned. Neither file belongs in Git.

## Checks

CI runs the same command on every push and pull request:

```sh
./gradlew assembleDebug lintDebug testDebugUnitTest
```

The tests in `app/src/androidTest` need a device or an emulator and do not run in CI:

```sh
./gradlew connectedDebugAndroidTest
```

## Making a release

1. In a pull request, set the version in `version.properties` and turn "Unreleased" in `CHANGELOG.md` into that version with the date.
2. After the merge, put a tag with the same version on `master`, for example `v0.1.0`. A version like `0.2.0-beta.1` becomes a pre-release and takes its text from "Unreleased".
3. The workflow `release.yml` builds the APK, waits for an approval before it signs, and leaves a draft release.
4. Install the APK from the draft. If it is good, publish the draft. A bad release is never replaced: fix it and release the next version.

## Checking an APK

To make sure that an APK was built from this code on GitHub:

```sh
gh attestation verify tomesmith-<version>.apk --repo Granuch/Tomesmith
```

The SHA-256 of the signing certificate begins with `032b8c29`.
