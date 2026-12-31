# OpenDefence Main

[![Release](https://github.com/pvarki/atak-kotlin-opendefence-mainplugin/actions/workflows/push_to_main.yml/badge.svg)](https://github.com/pvarki/atak-kotlin-opendefence-mainplugin/actions/workflows/push_to_main.yml)
[![Vulnerabilities](https://github.com/pvarki/atak-kotlin-opendefence-mainplugin/actions/workflows/vulnerabilities.yml/badge.svg)](https://github.com/pvarki/atak-kotlin-opendefence-mainplugin/actions/workflows/vulnerabilities.yml)
[![Version 1.5.6+261231](https://img.shields.io/badge/version-1.5.6+261231-0969da?labelColor=24292e)](https://github.com/pvarki/atak-kotlin-opendefence-mainplugin/releases)
[![ATAK 5.6 to 5.9](https://img.shields.io/badge/ATAK-5.6%20to%205.9-5b6b2e?labelColor=24292e)](#support)
[![TAK.gov TPP signed releases](https://img.shields.io/badge/TAK.gov%20TPP-signed%20releases-2da44e?labelColor=24292e)](https://github.com/pvarki/atak-kotlin-opendefence-mainplugin/releases/latest)
[![Licence MPL 2.0](https://img.shields.io/badge/licence-MPL%202.0-6e7781?labelColor=24292e)](LICENSE)

ODMain is an ATAK plugin that makes ATAK fast for soldiers, and the host that the other OpenDefence plugins plug
into.

<img src="docs/images/odmain-markers.png" alt="ODMain's Markers popup over the ATAK map, ready to place a Friendly unit named Alpha 1." width="360">

### Features

ODMain adds a few tools beside ATAK's own. They do the common things in a few taps, with gloves on:

- Markers: one popup places a unit, position, route or area for the Friendly, Neutral, Unknown or Enemy side, with its
  APP-6D symbol, on a tap of the map or at an MGRS grid reference
- Drones marked by what you see and hear: airframe, engine, what it carries and its range
- Send to…: a Data Sync feed, your unit's usual target, an ATAK role or another OpenDefence plugin
- Requests: ask another OpenDefence plugin, such as UAVOps, to act on a mark or an area
- Inbox: new arrivals first, then enemy marks by distance or newest first, with banners and a buzz for a close enemy
- Timelines: each feed as a lane along one time axis
- Your unit, picked from the ORBAT (order of battle), which sets the area the Inbox watches and the feeds to follow
- Admin setup: an admin publishes the ORBAT, favourite symbols, usual targets and feeds to the whole operation
- A thumb bar in the map's corner, where other OpenDefence plugins add their buttons

### Availability

ODMain is built for the OpenDefence platform. A user enrolled through its Deploy App has a client certificate for the
platform's TAK Server, and Deploy App decides who is an admin. ODMain uses the TAK connection ATAK already has and
needs no account of its own.

An admin publishes the operation's setup from ODMain's menu to TAK Server, and every phone fetches it. Until one is
published, phones use a built-in setup. ODMain works with no other OpenDefence plugin installed.

OpenDefence is the main target, but the server calls are TAK Server's own: whether the user is an admin, the Data Sync
feeds, and a tool profile that holds the setup.

### Built upon

- ATAK: the SDK's current plugin pattern (`IPlugin`, `IHostUIService`, `Pane`, `ToolbarItem`), one build per ATAK line.
- Kotlin, with no library of its own in the APK: ATAK ships the Kotlin standard library.
- Data Sync: the ATAK plugin that holds the feeds ODMain sends to.
- CoT for every item it sends and APP-6D for every symbol.

## Documentation

What problem it solves, what it does, how it fits with ATAK, TAK Server and the family plugins, and the words used
here: [Overview](docs/00-overview.md), which the developer docs open with.

- [Features](docs/01-features.md): what ODMain does.
- [Integration guide](docs/02-integration-guide.md): add your plugin to Send to… in five steps.
- [API reference](docs/03-api-reference.md): every message and extra of the in-ATAK API, version 1.
- [ATAK-NOTES.md](ATAK-NOTES.md) lists what ATAK and TAK.gov's Third-Party Pipeline do that a plugin has to work
  around.

## Build and run

`:core` is plain Kotlin and builds without the ATAK SDK. `:app` is the plugin itself and needs the SDK. The short
path is below; [AGENTS.md](AGENTS.md#commands) lists every command.

### Prerequisites

- A JDK 17 to 24: Gradle 8.14 does not run on JDK 25. Android Studio's bundled JDK 21 works; CI uses Temurin 17.
- The Android SDK with `platforms;android-36` and `build-tools;35.0.0`. AGP installs a missing one from Google, as on
  TPP's build hosts; only Maven dependencies are hash-verified.
- The ATAK CIV (civilian) SDK from TAK.gov for each ATAK line you build, the reviewed release `gradle/atak-lines.txt`
  names; every line builds from `main` ([MAINTAINING.md](MAINTAINING.md#atak-lines)). It may not be redistributed, so it
  is never in this repo.
- `local.properties` (gitignored), with the SDK's own development key for debug builds:

  ```properties
  sdk.dir=<Android SDK>
  sdk.path=<ATAK SDK folder>
  takDebugKeyFile=<ATAK SDK folder>/android_keystore
  takDebugKeyFilePassword=<signingConfigs.debug in the SDK's samples/helloworld/app/build.gradle>
  takDebugKeyAlias=<the same place>
  takDebugKeyPassword=<the same place>
  ```

  To build every line from one checkout, replace `sdk.path` with one `sdk.path.<line>=<that line's SDK folder>` per
  line (`sdk.path.5.6=…`): takdev reads a plain `sdk.path` before anything else, so it would build every line against
  that SDK, and the build refuses that. The SDKs ship the same development key.

  A build uses one SDK folder for takdev and `main.jar`, and fails unless that folder holds an SDK of the line. The
  line table, `gradle/atak-lines.txt`, names the reviewed release: another patch release of the line builds with a
  warning that names its hashes, so check that such an SDK is TAK.gov's. With no `sdk.path` set, a checkout in an SDK's `samples/` folder uses
  that SDK. A checkout inside another SDK or an ATAK source tree fails, because takdev would take that `main.jar`.

  Do not copy the SDK guide's `local.properties`. Its `takrepo.*` settings switch takdev, the SDK's Gradle plugin, to
  devkit mode, TPP's build from artifacts.tak.gov ([TPP and dependency verification](#tpp-and-dependency-verification)),
  and the build refuses its `takdev.plugin`: takdev comes from the SDK folder.

### Build and test

- Without the SDK: `./gradlew -PsdkFree=true check` builds and tests `:core`, with its coverage floor, and runs the
  checks that need no SDK. CI runs the same.
- With the SDK, the full gate: `./gradlew check :app:assembleCivDebug :app:assembleCivRelease`. It builds the line
  that `atakVersion` in `gradle.properties` names: 5.8.
- The 5.6 line from the same checkout, with `sdk.path.5.6` in `local.properties` or `-Psdk.path=<5.6 SDK folder>`:
  `./gradlew -PatakVersion=5.6.0 check :app:assembleCivDebug :app:assembleCivRelease`. Run the gate on every line
  before a pull request.

### Run on a test device

Install the developer ATAK of the line you built (`atak.apk` in that SDK's folder), then the debug build, and
restart ATAK. A plugin loads only in the ATAK line it was built for:

```sh
adb install -r app/build/outputs/apk/civ/debug/app-civ-debug.apk
```

Debug builds carry the SDK's development key and load only in developer ATAK: put them on test devices only, never
on an operational one. Release builds are unsigned; TAK.gov's Third-Party Pipeline (TPP) builds and signs them
([MAINTAINING.md](MAINTAINING.md)). TPP's signed APKs load only in Play or TAK.gov ATAK, so test a release there.

### TPP and dependency verification

TPP fetches takdev and the SDK from artifacts.tak.gov, which only US government personnel can reach, so their hashes
cannot be recorded. `gradle/verification-metadata.xml` trusts exactly those coordinates instead: takdev at each line's
pinned version (3.6.0 for 5.6 to 5.8, 3.7.0 for 5.9), and the SDK at the line's patch releases (such as `5.6.0.<n>`),
because takdev takes the newest patch release of `atakVersion` there, as in the SDK's samples. The build takes
`com.atakmap` from the TAK repo only. Everything else stays hash-verified. A new takdev for a line needs its own trust
lines, which move with the line table, `gradle/atak-lines.txt`. The `gradle-verification-strict` hook refuses any other
trust: it accepts takdev at a three-part version, `atak-connected-test` at a four-part one, and `api`, `javadoc`, `apk`,
`coreRules` and `mapping` only at one line's escaped patch releases with an optional `.` or `-` suffix, such as
`5\.8\.0\.[0-9]+([.-].*)?`. It does not check that a version is the line's: `checkAtakLines` and review check each
trust line against the line table.

### Hooks

Once per clone, with prek installed per user (`uv tool install prek`):
`prek install --hook-type pre-commit --hook-type commit-msg`.

## Licence

OpenDefence Main is licensed under the Mozilla Public License 2.0 ([LICENSE](LICENSE)).

## Support

| ATAK        | minSdk | Built and checked against     |
| ----------- | ------ | ----------------------------- |
| 5.6.0 (CIV) | 21     | the 5.6.0.26 SDK (`main.jar`) |
| 5.7.0 (CIV) | 21     | the 5.7.0.17 SDK (`main.jar`) |
| 5.8.0 (CIV) | 21     | the 5.8.0.10 SDK (`main.jar`) |
| 5.9.0 (CIV) | 21     | the 5.9.0.3 SDK (`main.jar`)  |

Origin: template v1.6.0+261213 (2f5febc)

<sub>Map in the screenshot © National Land Survey of Finland (MML), [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).</sub>
