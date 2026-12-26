# Building from source

## Requirements
- JDK 17 or newer (built with 21)
- Android SDK with platform 36; set `sdk.dir` in `local.properties` or `ANDROID_HOME`

## Commands
```sh
./gradlew test                  # all unit tests
./gradlew :app:assembleDebug    # debug APK
./gradlew :app:lintRelease      # lint
./gradlew :app:assembleRelease  # shrunk release APK
```

The release APK is unsigned unless these two files exist in `.android` in your home folder:
- `rfwalker-release.jks`, a key store
- `rfwalker-release.properties`, with `storePassword=` and `keyAlias=`

Your own builds have a different key from the published APK, so one cannot be installed over the other.

## Layout
| Module | Contents |
|---|---|
| `:core` | Plain Kotlin: units, band and channel maths, statistics, ranking, parsers, export writers. Most logic and tests are here |
| `:app` | Android: Compose screens, radio sources, recording service, database |

Each radio is a `RadioSource` with a real and a demo version. Screens and the recorder both hold a source, and it runs only
while something holds it. That is how demo mode works on an emulator, and why unused radios stay off.

`tools/` holds the scripts that build the vendor and Bluetooth name tables, and `check-export.py`.

Some code comments mention `docs/02-architecture.md` and similar files. Those are internal design notes that are not part of
this repository.

## Rules for changes
- Public Android SDK only.
- Never show an estimated value as measured. A missing value is "—".
- Calls newer than Android 11 need a version check. Lint fails the build without one.
- Units are in the names, such as `rsrpDbm` and `freqMhz`.
