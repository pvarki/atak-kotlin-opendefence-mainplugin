# OpenDefence Main

ODMain is an ATAK plugin that makes ATAK fast for soldiers, and the host that the other OpenDefence plugins plug
into.

> **Status:** in development. Nothing here is released yet, and API version 1 may still change.

What problem it solves, what it does, how it fits with ATAK, TAK Server and the family plugins, and the words used
here: [Overview](docs/00-overview.md), which the developer docs open with.

- [Features](docs/01-features.md): what ODMain does, and what is planned.
- [Integration guide](docs/02-integration-guide.md): add your plugin to Send to… in five steps.
- [API reference](docs/03-api-reference.md): every message and extra of the in-ATAK API, version 1.

## Build and run

`:core` is plain Kotlin and builds without the ATAK SDK. `:app` is the plugin itself and needs the SDK. The short
path is below; [AGENTS.md](AGENTS.md#commands) lists every command.

### Prerequisites

- A JDK 17 to 24: Gradle 8.14 does not run on JDK 25. Android Studio's bundled JDK 21 works; CI uses Temurin 17.
- The Android SDK with `platforms;android-36` and `build-tools;35.0.0`. The build never downloads SDK packages.
- The ATAK CIV (civilian) 5.6.0.18 SDK from TAK.gov. It may not be redistributed, so it is never in this repo.
- `local.properties` (gitignored), with the SDK's own development key for debug builds:

  ```properties
  sdk.dir=<Android SDK>
  sdk.path=<ATAK SDK folder>
  takDebugKeyFile=<ATAK SDK folder>/android_keystore
  takDebugKeyFilePassword=<signingConfigs.debug in the SDK's samples/helloworld/app/build.gradle>
  takDebugKeyAlias=<the same place>
  takDebugKeyPassword=<the same place>
  ```

  Do not copy the SDK guide's `local.properties`. Its `takrepo.*` settings switch takdev, the SDK's Gradle plugin, to
  devkit mode, which fails dependency verification until its hashes are recorded, and its `takdev.plugin` must name
  the jar, not a folder.

### Build and test

- Without the SDK: `./gradlew -PsdkFree=true check` builds and tests `:core`, with its coverage floor, and runs the
  checks that need no SDK. CI runs the same.
- With the SDK, the full gate: `./gradlew check :app:assembleCivDebug :app:assembleCivRelease`.

### Run on a test device

Install the SDK's developer ATAK (`atak.apk` in the SDK folder), then the debug build, and restart ATAK:

```sh
adb install -r app/build/outputs/apk/civ/debug/app-civ-debug.apk
```

Debug builds carry the SDK's development key and load only in developer ATAK: put them on test devices only, never
on an operational one. Release builds are unsigned; TAK.gov's Third-Party Pipeline (TPP) builds and signs them
([MAINTAINING.md](MAINTAINING.md)).

### Hooks

Once per clone, with prek installed per user (`uv tool install prek`):
`prek install --hook-type pre-commit --hook-type commit-msg`.

## Support

| ATAK        | minSdk | Verified | By  |
| ----------- | ------ | -------- | --- |
| 5.6.0 (CIV) | 21     | Not yet  | –   |

## Origin

Made from the OpenDefence ATAK plugin template,
[pvarki/atak-kotlin-opendefence-plugin-template](https://github.com/pvarki/atak-kotlin-opendefence-plugin-template),
per-class scan exceptions (`gradle/class-scan-exceptions-*.txt`) included. A commit that brings in a template change
names it in its body: `Port of template <sha>`.
