# OpenDefence Main

ODMain is an ATAK plugin that makes ATAK fast for infantry, and the host that the other OpenDefence plugins plug
into.

> **Status:** in development. Nothing here is released yet, and API version 1 may still change.

## The problem

ATAK (Android Team Awareness Kit) is the Android map app that TAK users share positions and marks on. Its tools are
built for every possible user, so placing one enemy observation takes many taps through generic menus. With gloves,
under stress, that is too slow.

## What ODMain does

ODMain is a total conversion: it replaces the stock ATAK tools an infantry unit uses with a few tools that do the
common things in two or three taps.

- **Mark:** pick an APP-6 symbol from a palette, tap the map.
- **Send:** share each mark where it belongs, to a feed, a role or another plugin, from one Send to… menu.
- **Read:** see what arrived in one Inbox, the closest first.

Everything ODMain sends is standard CoT (Cursor on Target) with APP-6D symbol codes. Plain ATAK, WinTAK and iTAK
users, allies included, see the right symbol without ODMain.

## How it fits together

ODMain runs inside ATAK on the phone. It talks to the other OpenDefence plugins over ATAK's in-process bus, and to
the TAK Server through ATAK.

```mermaid
flowchart LR
  subgraph atak["ATAK's process, on the phone"]
    core["ATAK<br/>map, CoT, Data Sync"]
    odmain["ODMain<br/>palettes, Send to…, Inbox"]
    bus(["AtakBroadcast<br/>ATAK's in-process bus"])
    family["Family plugins<br/>ODMatrix, ODVoice, …"]
  end
  deploy["Deploy App<br/>enrolment, admins"]
  tak["TAK Server<br/>groups, feeds,<br/>admin setup"]
  others["Other TAK clients<br/>ATAK, WinTAK, iTAK"]

  odmain <--> core
  odmain <-->|offers and hand-offs| bus
  bus <--> family
  core <-->|CoT| tak
  deploy -->|certificate| core
  tak <-->|CoT| others
```

## ODMain as a host

OpenDefence builds one plugin per backend: chat and calls are ODMatrix, voice is ODVoice. ODMain holds every feature
that needs no backend of its own. The other plugins, the **family**, can plug into ODMain instead of adding their own
buttons. ODMatrix is built this way (unreleased):

1. A family plugin **offers** an action, such as "To Element".
2. ODMain shows the offer where the user already is: as a row in **Send to…**, or as a **HAND TO** entry for a mark, in
   Send to… and on the Inbox's card.
3. The user taps it, and ODMain **hands over** the item as the user saw it. Everything after that is the plugin's:
   its screen, its send, its backend.

```mermaid
sequenceDiagram
  actor User
  participant ODMain
  participant Plugin as Family plugin
  Plugin->>ODMain: PING
  ODMain-->>Plugin: version and nonce
  Plugin->>ODMain: OFFER "To Element"
  User->>ODMain: Send to… › To Element
  ODMain->>Plugin: HANDOFF, the item as seen
  Plugin-->>ODMain: open
  Note over Plugin: the plugin's own screen and send
  Plugin-->>ODMain: sent
```

Hosting does not mean loading code. Each plugin is its own APK, and ATAK loads each in its own class loader. They
share no classes and talk only over the bus. ODMain never runs a plugin's code, never parses, stores, relays or sends a
plugin's data, and sends no CoT for a hand-off.

Each side works alone. A family plugin that gets no answer from ODMain within 500 ms keeps its own buttons, and ODMain
works with no family plugin installed.

## Next

- [Features](docs/01-features.md): what ODMain does today, and what is planned.
- [Integration guide](docs/02-integration-guide.md): add your plugin to Send to… in five steps.
- [API reference](docs/03-api-reference.md): every message and extra of the in-ATAK API, version 1.

## Words used here

| Word           | Meaning                                                                               |
| -------------- | ------------------------------------------------------------------------------------- |
| ATAK           | The Android TAK client. ODMain targets ATAK 5.6.                                      |
| CoT            | Cursor on Target, the XML event every TAK client sends and draws.                     |
| APP-6D         | NATO's military symbol standard. ODMain puts its 20-digit codes in every mark.        |
| TAK Server     | The server that routes CoT between clients, by group.                                 |
| Data Sync feed | A TAK Server mission that keeps items for those who were offline when they were sent. |
| Deploy App     | OpenDefence's enrolment service: it issues certificates and decides who is an admin.  |
| Family plugin  | Another OpenDefence ATAK plugin, such as ODMatrix, that can plug into ODMain.         |
| Provider       | A family plugin that offers an action in ODMain.                                      |
| AtakBroadcast  | ATAK's broadcast bus inside its own process. Plugins in ATAK talk over it.            |

## Build and run

`:core` is plain Kotlin and builds without the ATAK SDK. `:app` is the plugin itself and needs the SDK. The short
path is below; [AGENTS.md](AGENTS.md#commands) lists every command.

### Prerequisites

- A JDK 17 to 24: Gradle 8.14 does not run on JDK 25. Android Studio's bundled JDK 21 works; CI uses Temurin 17.
- The Android SDK with `platforms;android-36` and `build-tools;35.0.0`. The build never downloads SDK packages.
- The ATAK CIV 5.6.0.18 SDK from TAK.gov. It may not be redistributed, so it is never in this repo.
- `local.properties` (gitignored), with the SDK's own development key for debug builds:

  ```properties
  sdk.dir=<Android SDK>
  sdk.path=<ATAK SDK folder>
  takDebugKeyFile=<ATAK SDK folder>/android_keystore
  takDebugKeyFilePassword=<signingConfigs.debug in the SDK's samples/helloworld/app/build.gradle>
  takDebugKeyAlias=<the same place>
  takDebugKeyPassword=<the same place>
  ```

  Do not copy the SDK guide's `local.properties`. Its `takrepo.*` settings switch takdev to devkit mode, which
  fails dependency verification until its hashes are recorded, and its `takdev.plugin` must name the jar, not a
  folder.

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
