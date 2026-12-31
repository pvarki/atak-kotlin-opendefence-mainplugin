# OpenDefence Main plugin (ODMain)

ODMain is an ATAK plugin: a battlegroup's map tools for its soldiers, one APK per ATAK line, every line in
`gradle/atak-lines.txt`, all from `main`. `docs/` says what it does and `contract/` is its interface. Keep this file
small.

## Commands

- Setup: a JDK 17 to 24, and `local.properties` with `sdk.dir`, `sdk.path` and the four `takDebugKey*` settings
  (README). Settings come from any Gradle property source or `local.properties`, never a committed `gradle.properties`
  (the commit hook refuses `takrepo.*`, `sdk.path*` and `takdev.plugin` there; TPP's build host writes its own). A
  checkout that builds every ATAK line names each SDK as `sdk.path.<major.minor>`, and sets no `sdk.path`.
- Test without the SDK: `./gradlew -PsdkFree=true check` (coverage floor: `:core` 75% instructions and branches,
  fail-closed).
- Full local gate: `./gradlew check :app:assembleCivDebug :app:assembleCivRelease` builds the line `atakVersion` in
  `gradle.properties` names. Another line from the same checkout: add `-PatakVersion=<major.minor>.0`, and
  `-Psdk.path=<that SDK>` unless `local.properties` names it as `sdk.path.<major.minor>`. Run every line's gate
  before a PR.
- ATAK lines: `gradle/atak-lines.txt` lists them; `./gradlew -PsdkFree=true checkAtakLines`, also part of `check`,
  checks their trust lines and sweep records. Adding or retiring a line: MAINTAINING.md, ATAK lines.
- Deny scan (J1), also part of `check`: `./gradlew scanClasses` (`:core` alone with `-PsdkFree=true`). Rules in
  `gradle/class-scan-rules.txt`, pinned rules also in `gradle/class-scan-pinned.txt`, findings in
  `<module>/build/reports/class-scan/`. `scanProbes`, also part of `check`, guards the scanner itself: each probe's
  refusals must match `core/src/probe/expected.txt`, and every pinned rule needs a probe.
- Surface lock (J1), also part of `check`: `./gradlew checkClassSurface`. After a reviewed change,
  `./gradlew writeClassSurface` rewrites `gradle/class-surface-*.txt`; review the diff.
- Lint and format: `prek run --all-files`; `./gradlew ktlintFormat`.
- Manual check, in every PR: a change a user sees updates the user manual's text and screenshots in the same PR, and
  the built PDF (CI's `manual-preview`) is checked against `docs/user_manual/STYLE.md`: layout, page breaks and
  screenshot sizes. A PR that changes nothing a user sees says "No manual change".
- Version bump, once per PR, last: `bump-my-version bump patch|minor|major`.
- Hooks, once per clone, with prek installed per user (`uv tool install prek`):
  `prek install --hook-type pre-commit --hook-type commit-msg`.
- Dependency change: empty `<components>` in `gradle/verification-metadata.xml` (Gradle never prunes, and the
  build refuses a missing file). From an empty `GRADLE_USER_HOME`, run
  `./gradlew --write-verification-metadata sha256 --rerun-tasks -PsdkFree=true check`, then each line's full gate
  the same way with `--write-locks` added: the APK's lock refuses a library it does not list, so the lock is written
  in that run, or the run stops there with the metadata half written (`--write-locks` also writes a root
  `settings-gradle.lockfile`, which git ignores). Add the other OSes' `aapt2-<version>-{linux,osx,windows}.jar`
  sha256 by hand, after checking its sha1 against Google Maven's. Review the diff, and `app/gradle.lockfile`: it is
  what the APK ships, and the vulnerability scan reads it.
- TPP (TAK.gov's Third-Party Pipeline) zips: CI attaches `OpenDefenceMain-<version>-atak<line>.zip` per ATAK line,
  each with the user manual, the newest line's manual as `OpenDefenceMain-<version>-usermanual.pdf`, and an SBOM to
  each release (`gradle/atak-lines.txt`), under the root folder `OpenDefenceMain/` that names the signed APK. TPP builds the line that the zip's `gradle.properties` names. The release stays a pre-release until
  `signed_build.yml` has checked each line's TPP-signed APK (MAINTAINING.md, Release).
- Vulnerabilities: `vulnerabilities.yml`, daily. A finding in `app/gradle.lockfile` fails it; accept one only in
  `osv-scanner.toml`, with `ignoreUntil` and a reason (MAINTAINING.md, Vulnerabilities).
- TPP preflight: pull requests from this repository's own branches (not forks, not Dependabot) replay TPP's build
  (`tpp_preflight.yml`; MAINTAINING.md, TPP preflight). Anyone who can push a branch here can read the ATAK SDK through
  it: write access is only for people who may hold it.
- Shared CI: `signed_build.yml` and `vulnerabilities.yml` only call python-tpp-preflight's reusable workflows,
  pinned by full sha. Change what they do there (that repository's `docs/ci.md`).

- Agent sandbox: add `--gradle-user-home .gradle-home --no-daemon` to Gradle runs.

## Architecture & boundaries

- Layers: core `core/` (plain Kotlin, no Android or ATAK types: the rules, codecs and layouts); edge `app/` (the ATAK
  plugin; ATAK's `main.jar` is compileOnly); composition `MainPlugin`, the single root, entered only through
  `app/src/main/assets/plugin.xml`. Debug builds alone add `EchoPlugin`, a test provider for the hand-off and the
  thumb bar, through `app/src/civDebug/assets/plugin.xml`; that file replaces the one in `app/src/main/`, so change
  the two together.
- Allowed directions: `:app` → `:core` only.
- Logic lives in `:core`, under the coverage floor; `:app` only wires ATAK to it and has no tests.
- Contracts: the SDK's current pattern, `IPlugin` with `IHostUIService`, `Pane` and `ToolbarItem`. Never
  `AbstractPlugin`, `DropDownMapComponent` or `DropDownReceiver`: the SDK keeps them for migration only.
- Do not copy: the ATAK SDK samples (SDK licence section 6) or the GPL-3.0 atak-civ examples.
- Tripwire: `git grep -nE '^import (androidx?|dalvik|com\.atak|com\.atakmap|gov\.tak)\.' -- core/ ':!core/src/probe'`
  prints nothing. `core/src/probe` is the exception: its probes import Android types on purpose, and never ship.
- TAK server calls: `server/TakServerCalls` alone, through its one scan exception: constant paths, the bound
  ssl server, writes only in `publish`, in the order `:core`'s `SetupPublish` keeps and tests. The setup comes only
  from TAK's `odmain-setup` tool profile, never from ATAK's preferences; template files fill an admin's draft only.
- ODMain never reads another plugin's files or databases: not Data Sync's `tools/datasync/` or
  `Databases/datasync2.sqlite`, nor any other plugin's directory. No scan rule can enforce this, so review does.
- Fire procedures stay out: ODMain is published openly, and NATO's fire-support procedures (AArtyP-01, STANAG 2934)
  are restricted. Asking for fires on a mark, with a priority and the effect wanted, is ODMain's own request
  (`contract/README.md`, Request fires); everything that answers it, from a call for fire to a fire mission, belongs
  to a provider plugin through the hand-off (`contract/IN-ATAK.md`), and the `no-fires-terms` hook refuses those
  procedures' terms in `core/`, `app/` and `contract/`.

## Crown jewels

The assets whose compromise would do the most harm, and what guards each.

- J1, ATAK's process (TAK credentials, certificates, positions): plugin code runs there. Guarded by the deny scan (the
  hard stop) and the surface lock (reviewed) of everything that gets dexed, review, no runtime dependencies, the
  compileOnly stdlib, `no-java-sources` and the ATAK-ships guard. The `:app` scan and lock need the ATAK SDK, so only
  the full local gate runs them; CI's `sdk-free` job checks `:core` alone (MAINTAINING.md). A change to
  `gradle/class-scan-rules.txt`, `gradle/class-scan-pinned.txt`, `core/src/probe/expected.txt`,
  `gradle/class-scan-exceptions-*.txt`, `gradle/class-surface-core.txt` or `gradle/class-surface-app.txt` needs
  review.
- J2, release and signing: release builds are unsigned and TPP signs them; the debug key loads only in developer
  ATAK; each TPP zip comes from `git archive` of a tag on reviewed `main`, with only `atakVersion` set per line,
  and `v*` tags cannot move; a release stays a pre-release until `signed_build.yml` has checked every line's APK
  against TPP's pinned certificate, the package, the version and the line.
- J3, the build supply chain: wrapper sha256, strict dependency verification, the sha256 pins of each ATAK line's
  takdev (the SDK's Gradle plugin) and main.jar (another patch release of the line builds locally with a warning), osv-scanner by sha256, the APK's dependency lock, exact versions, the
  `gradle-*` and `no-groovy-scripts` fences (pre-commit hooks in `.pre-commit-config.yaml`) and actions pinned by SHA.
- J4, SDK licence material: the `no-binaries` and `ci-sealed` fences, the ignored `espresso/` (the SDK's test files
  that takdev applies from the project folder), and the SDKs only in the internal packages
  `ghcr.io/pvarki/atak-civ-sdk-<line>`, which every member of the organisation can pull, read by the preflight job
  (MAINTAINING.md, TPP preflight); every file here is written fresh.
- J5, the setup's integrity: what an admin publishes to TAK's `odmain-setup` tool profile reaches every phone of the
  operation. Guarded by TAK's isAdmin before every write, `:core`'s `SetupPublish` (check before write, one same-id
  repair, deletes only from a parsed files list), `server/TakServerCalls` alone with its constant paths, and the setup
  parser, which refuses the whole setup on any unknown key or malformed value.
- J6, the in-ATAK API boundary (`contract/IN-ATAK.md`): any app on the device can put a message on ATAK's bus. Guarded
  by the bus tokens, checked before any limit, fixed caps and rates, decoders that read only the listed String extras
  and never throw, and the contract fixtures in `:core`'s tests.

## Gotchas

- The ATAK SDK may not be redistributed: never in git, CI caches, artifacts or zips.
- One build per ATAK line (major.minor), from one source tree. `gradle.properties` names 5.8, the line developers
  build by default, and `-PatakVersion` builds another (Commands, MAINTAINING.md). Code in `src/main` compiles and
  behaves on every line through the API their main.jars share: no reflection, no version checks.
- Every supported line builds from `main`: CI bakes each line's TPP zip from the same tag. Code that only one line
  needs goes in `app/src/atak<major.minor>/kotlin`, which only that line compiles; run the full gate per line.
  The surface lock is one file per module, so line-only code that reaches other APIs needs per-line locks first.
- A new line follows the checklist in MAINTAINING.md, ATAK lines: its row in `gradle/atak-lines.txt` (its SDK
  release, the sha256 of that SDK's `main.jar` and `atak-gradle-takdev.jar`, and takdev's version), its `com.atakmap`
  trust lines in `gradle/verification-metadata.xml` and its main.jar's sweep record, which `checkAtakLines` checks. The
  lines share the catalog's `kotlinStdlib`, the ATAK-ships list in the root `build.gradle.kts`, the first part of
  `proguard-rules.pro`, `minSdk` and both surface locks: check each against the new SDK's `docs/dependencies.txt` and
  `proguard-release-keep.txt`. Shared library versions follow the oldest line: `kotlinStdlib` and every compileOnly
  version are no newer than any line ships (5.6 to 5.9 ship kotlin-stdlib 2.2.0 or newer). A line that needs other
  values cannot share `main`. Add it to the README support table and ATAK badge, and sweep its main.jar into the deny
  rules (Kotlin rules).
- takdev reads `sdk.path` from `local.properties` before `-P` or anything the build sets, and takes `main.jar` from an
  ATAK source tree or the SDK two folders up before any `sdk.path`. So the build resolves one SDK folder and takes
  takdev from it. It refuses `takdev.plugin`, and a `local.properties` `sdk.path` or a checkout layout that would give
  takdev another SDK. The SDKs ship the same development key.
- Code in ATAK's process never bundles a library ATAK ships; declare it compileOnly. A module that runs in the
  plugin's own process is the one exception, and it needs an allowlist that review approves.
- takdev blocks Gradle 9 and AGP 9, and the configuration cache. Gradle stays on 8.14.x patches, which run on JDK 17
  to 24 only: JDK 25 fails with a bare version number.
- Gradle never verifies `files()`, `fileTree()` or `apply(from)`; the fences refuse them, apart from takdev's
  hash-checked jar.
- `gradlew` and `gradle/wrapper/gradle-wrapper.jar` are Gradle's, under Apache-2.0: keep the licence header in
  `gradlew`; the jar carries its own copy of the licence.
- takdev 3.6.0 and 3.7.0, which the lines' SDKs ship, add `installRequiredNdk`, which starts the Android SDK's
  sdkmanager on CI; the build turns it off. ODMain has no native code.
- Use `object :`, never SAM lambdas, in ATAK callbacks. Never add `proguard-android-optimize.txt`.
- Never use `android.R.style.Theme_Holo` in code: it is deprecated and fails the build. Use `R.style.PluginTheme`.
- The plugin description is one line. Versions come from `gradle.properties`, never takdev's git-based ones,
  because TPP builds have no `.git`.
- takdev's lint runs in release builds only, and its repackage check never fires for this layout.
- `:core` is bounded to the JDK 17 API, but no lint checks Android's API level there: review `:core` changes
  against the plugin's minSdk.
- Never set `takrepo.requireMavenLocal` or `requireMavenLocal`; the build refuses both.
- TPP builds in devkit mode (`takrepo.force`, `.url`, `.user`, `.password` and `.snapshot`, written into
  gradle.properties): takdev and the SDK (`com.atakmap.app.civ.common:api` and `:javadoc`, and `:coreRules`, `:mapping`
  and `:apk` from `com.atakmap.app.civ.release` in TPP's production builds, `.sdk` for debug, `.odk` otherwise, and
  `com.atakmap.app.civ.release:keystore`, which takdev's `civReleaseKeystore` configuration names and only TPP's SBOM
  step resolves) come from artifacts.tak.gov, and from that repo only: takdev at `gradle/atak-lines.txt`'s version, the
  SDK at the newest patch release of `atakVersion` there, as in the SDK's samples (that repo need not have the local
  SDK's exact release). Only US government personnel can reach that repo, so their hashes cannot be recorded:
  `verification-metadata.xml` trusts takdev's version and the line's SDK patch releases (README, TPP and dependency
  verification). The fence refuses any other trust: it accepts takdev at a three-part version, `atak-connected-test` at
  a four-part one, and the SDK's artifacts only at one line's escaped patch releases with an optional `.` or `-` suffix.
  It does not check that a version is the line's, so `checkAtakLines` and review check each trust line against
  `gradle/atak-lines.txt`. An init script routes every repository through TAK's mirror first, which serves the Gradle
  Plugin Portal's copies: `also-trust` holds their exact sha256 where the bytes differ from Central's or Google's.
- TPP runs Fortify over the zip's sources. The deny scanner's probes, deliberately unsafe code that never ships, and
  their `expected.txt` stay out of the zip through `.gitattributes`, so `check` fails in an unpacked zip (`scanProbes`
  has nothing to scan): run it from the repo.
- A rule on a class that `:core` cannot compile against gets its probe through a stand-in under the real name in
  `core/src/probe/kotlin/` (under `com/atakmap/`, `android/`, `androidx/`, `libcore/` and so on): it declares members
  and calls nothing, and `expected.txt` lists it as `outside`. Each call is one probe object in
  `fi/opendefence/atak/main/probe/`, with the rules it must break listed in `expected.txt`. Nothing there is ATAK's
  or Android's, and none of it reaches `:core`'s main classes or `:app`.
- Debug (SDK-key) builds go on test devices only. A signer change needs an uninstall.
- Dispatch the PR workflow from a branch: on `main` it fails `no-commit-to-branch`.
- A Dependabot PR needs a version-bump commit before it can merge.
- Clock times: `1405` for a time on the phone's local today, or where a day heading or an axis names the day (Received's
  rows, Timelines' marks); else the date-time group `301405BNOV2026`: the phone's local time and its zone letter,
  English months in Finnish too, UTC and `Z` where no letter names the offset. A span within one day gives its start in
  full and its end as HHMM, `301410BNOV2026–1430`; across midnight both ends in full, `282310BDEC2026–291105BDEC2026`.
  Sent, stored and exported text gives the full group, a span as above. Never `14:05`. `:core`'s `Dtg.kt` writes both;
  durations stay durations.
- Logging: logcat through JUL (`PluginLog` in `:core`), with the AUDIT level for security events.
  Never log keys, credentials, positions or message content.
- What ATAK and TPP do unexpectedly at run time (preference dialogs, Clear Content, signers, class loading) is in
  [ATAK-NOTES.md](ATAK-NOTES.md); add to it what a plugin learns.
- Prettier formats Markdown tables to their widest cell, so one long row re-pads the whole table and prek fails on
  the reformat. Keep table cells short, or run `prek run --all-files` and commit what it writes.
- Deliberate deviations from the pvarki standards: no Dockerfile (the ATAK SDK cannot go in an image; the
  SDK-free build is pinned by the wrapper and dependency verification); and config-ci-library's `general-check`
  still runs its own actions by tag and `validate-bumpversion@main`, and its `release-notes` runs
  `docker/login-action` by tag. Both are config-ci-library's to fix; this repo does not work around them.
- Commit subjects of 50 characters or fewer are checked in review; the commit-msg hook checks the type only.

## Kotlin rules

- ktlint's official style through `.editorconfig`. Android Lint and `allWarningsAsErrors` are gates, with no
  baselines.
- JUnit 4, kotlin-test and hand-written fakes; no mocking framework.
- Every dependency is approved in review.
- Sources are Kotlin and build scripts `.kts` only.
- The deny scan is J1's hard stop over the entry points `gradle/class-scan-rules.txt` enumerates in the JDK, Android,
  Kotlin and ATAK: reflection, class loading, another app's code, native code, deserialization, process execution
  and raw system calls, ATAK's heap, custom trust, process-wide hooks, web content, and the ATAK credential,
  certificate, key, token and stored-password APIs it names. It reads the compiled classes of `:core` and of every
  `:app` variant. It also refuses invokedynamic, which the root compiler flags keep Kotlin from emitting, and any
  class outside the plugin's own package: the plugin bundles no library, and a class under another name stands in for
  one of the platform's or ATAK's, whose own copy runs on a device (ATAK's class loader asks its parent first), so no
  list of names could be complete. No exception lifts either. A class rule also matches subtypes; a `subtype` rule
  refuses only a class that extends or implements the type; a method or field rule also matches a reference through a
  subtype, resolved from the scanned classes, the compile classpath and the build's JDK (the SDK-free `:core` scan has
  no android.jar; `:app` rescans `:core` with it). A reference breaks every rule that matches it, and an exception
  lifts only its own rule: a pinned rule behind a lifted one still refuses. ATAK's `main.jar` itself is not scanned,
  so an ATAK API the rules do not name passes: review covers the rest. A rule change needs security review. A plugin
  that needs one rule lifted for one class lists it in `gradle/class-scan-exceptions-<module>.txt` with its reason: a
  security relaxation, reviewed like a rule change. Pinned rules (`ClassScanRules.pinned`, and
  `gradle/class-scan-pinned.txt` for the names the `gradle-no-exec` fence keeps out of a `.kts` file) cannot be
  lifted, and an unused exception fails. `kotlin-forbidden-apis` is advisory early feedback on the usual spellings in
  source.
- The surface lock is J1's reviewed guard: `gradle/class-surface-core.txt` (`:core`, checked by the SDK-free job)
  and `gradle/class-surface-app.txt` (`:app` civRelease) list every external class, field and method the
  classes reference, without descriptors. `check` fails on an added or a stale line and prints both. Known
  ceiling: a field or method a plugin class inherits, used through a plugin-typed receiver (`this` included), has
  the plugin class as its owner and is left out of the lock; review sees only the supertype's class line.
- Every ATAK line checks against one rules file and one pair of surface locks, and a line needs its main.jar swept into
  the rules: the sweep records in the header of `gradle/class-scan-rules.txt` name each main.jar and the date of the
  review, and `checkAtakLines` refuses a line without one. 5.8's own names, such as `TakHttpClient2` and
  `com/atakmap/comms/authflow/`, say so in the rules file's comments and headings. Code that compiles on 5.6 still
  reaches 5.8's encrypted preferences: on 5.8, `AtakPreferences.get`, which both lines share, decrypts any `encrypted::`
  key, and no rule names it. The `KeyStore` rule only stops a plugin decrypting them itself, so review checks that no
  `encrypted::` key is read. A name that only 5.8 has fails the 5.6 local gate and the 5.6 release build, and a lock
  line that only a 5.8 build writes shows in review. CI's `sdk-free` job compiles `:core` alone and the TPP preflight
  builds `:app` without the scan or the lock, and the lock has no descriptors, so a 5.8-only overload of a member both
  lines have adds no lock line; the deny scan matches by name and still holds there.

## Related repos

- pvarki/config-ci-library: the pre-commit config, `general-check`, `tag-release` and `release-notes`.
- pvarki/markdown-pvarki-best_practises: the coding standards; copy from its releases only.
