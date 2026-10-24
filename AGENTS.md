# OpenDefence Main plugin (ODMain)

ODMain is an ATAK 5.6 plugin: the infantry battlegroup's map tools, one APK. `docs/` says what it does and
`contract/` is its interface. Keep this file small.

TODO(owner): the pvarki agent standard block arrives with harness 1.0.0. Nothing is copied from the unreleased
harness branch.

## Commands

- Setup: a JDK 17 to 24, and `local.properties` with `sdk.dir`, `sdk.path` and the four `takDebugKey*` settings
  (README). Settings come from `-P` or `local.properties` only, never the committed `gradle.properties`.
- Test without the SDK: `./gradlew -PsdkFree=true check` (coverage floor: `:core` 75% instructions and branches,
  fail-closed).
- Full local gate: `./gradlew check :app:assembleCivDebug :app:assembleCivRelease`.
- Deny scan (J1), also part of `check`: `./gradlew scanClasses` (`:core` alone with `-PsdkFree=true`). Rules in
  `gradle/class-scan-rules.txt`, findings in `<module>/build/reports/class-scan/`. `scanProbes`, also part of
  `check`, guards the scanner itself: scanProbes keeps the probe set refused; scanClasses refuses it anywhere it ships.
- Surface lock (J1), also part of `check`: `./gradlew checkClassSurface`. After a reviewed change,
  `./gradlew writeClassSurface` rewrites `gradle/class-surface-*.txt`; review the diff.
- Lint and format: `prek run --all-files`; `./gradlew ktlintFormat`.
- Version bump, once per PR, last: `bump-my-version bump patch|minor|major`.
- Hooks, once per clone, with prek installed per user (`uv tool install prek`):
  `prek install --hook-type pre-commit --hook-type commit-msg`.
- Dependency change: empty `<components>` in `gradle/verification-metadata.xml` (Gradle never prunes, and the
  build refuses a missing file). From an empty `GRADLE_USER_HOME`, run
  `./gradlew --write-verification-metadata sha256 --rerun-tasks -PsdkFree=true check`, then the full gate the
  same way. Add the other OS's `aapt2-<version>-{linux,osx}.jar` sha256 by hand, after checking its sha1 against
  Google Maven's. Review the diff.
- TPP zip, only from a tag on reviewed `main`:

  ```sh
  git fetch origin main --tags && git merge-base --is-ancestor v<version> origin/main && git archive --format=zip --prefix=<repo>/ -o <scratch>/<repo>-<version>.zip v<version>
  ```

- Agent sandbox: add `--gradle-user-home .gradle-home --no-daemon` to Gradle runs.

## Architecture & boundaries

- Layers: core `core/` (plain Kotlin, no Android or ATAK types: the rules, codecs and layouts); edge `app/` (the ATAK
  plugin; ATAK's `main.jar` is compileOnly); composition `MainPlugin`, the single root, entered only through
  `app/src/main/assets/plugin.xml`. Debug builds alone add `EchoPlugin`, the hand-off test provider, through
  `app/src/civDebug/assets/plugin.xml`; that file replaces main's, so change the two together.
- Allowed directions: `:app` → `:core` only.
- Logic lives in `:core`, under the coverage floor; `:app` only wires ATAK to it and has no tests.
- Contracts: the SDK's current pattern, `IPlugin` with `IHostUIService`, `Pane` and `ToolbarItem`. Never
  `AbstractPlugin`, `DropDownMapComponent` or `DropDownReceiver`: the SDK keeps them for migration only.
- Do not copy: the ATAK SDK samples (SDK licence section 6), the GPL-3.0 atak-civ examples, or XVoice build files.
- Tripwire: `git grep -nE '^import (androidx?|dalvik|com\.atak|com\.atakmap|gov\.tak)\.' -- core/` prints nothing.
- TAK server calls: `server/TakServerCalls` alone, through its one scan exception: constant paths, the bound
  ssl server, writes only in `publish`, in the order `:core`'s `SetupPublish` keeps and tests. The setup comes only
  from TAK's `odmain-setup` tool profile, never from ATAK's preferences; template files fill an admin's draft only.
- ODMain never reads another plugin's files or databases: not Data Sync's `tools/datasync/` or
  `Databases/datasync2.sqlite`, nor any other plugin's directory. No scan rule can enforce this, so review does.
- Fires stay out: a provider plugin owns fire procedures through the hand-off (`contract/IN-ATAK.md`), and the
  `no-fires-terms` hook refuses their terms in `core/`, `app/` and `contract/`.

## Crown jewels

TODO(owner): confirm with `pvarki-crown-jewels`, J5 and J6 included.

TODO(owner): the security review of `gradle/class-scan-exceptions-app.txt`, TakServerCalls' lift of
`com/atakmap/comms/http/`, is due before the first push or tag; then its heading names who reviewed it and when.

- J1, ATAK's process (TAK credentials, certificates, positions): plugin code runs there. Guarded by the deny scan (the
  hard stop) and the surface lock (reviewed) of everything that gets dexed, review, no runtime dependencies, the
  compileOnly stdlib, `no-java-sources` and the ATAK-ships guard. The `:app` scan and lock need the ATAK SDK, so only
  the full local gate runs them; CI's `sdk-free` job checks `:core` alone (MAINTAINING.md). CODEOWNERS, at harness
  adoption, owns `gradle/class-scan-rules.txt`, `gradle/class-scan-exceptions-*.txt`, `gradle/class-surface-core.txt`
  and `gradle/class-surface-app.txt`.
- J2, release and signing: release builds are unsigned and TPP signs them; the debug key loads only in developer
  ATAK; the TPP zip comes from `git archive` of a tag on reviewed `main`, and `v*` tags cannot move.
- J3, the build supply chain: wrapper sha256, strict dependency verification, the takdev sha256 pin, exact
  versions, the `gradle-*` and `no-groovy-scripts` fences and actions pinned by SHA.
- J4, SDK licence material: the `no-binaries` and `ci-sealed` fences and the ignored `espresso/`; every file here
  is written fresh.
- J5, the setup's integrity: what an admin publishes to TAK's `odmain-setup` tool profile reaches every phone of the
  operation. Guarded by TAK's isAdmin before every write, `:core`'s `SetupPublish` (check before write, one same-id
  repair, deletes only from a parsed files list), `server/TakServerCalls` alone with its constant paths, and the setup
  parser, which refuses the whole setup on any unknown key or malformed value.
- J6, the in-ATAK API boundary (`contract/IN-ATAK.md`): any app on the device can put a message on ATAK's bus. Guarded
  by the bus tokens, checked before any limit, fixed caps and rates, decoders that read only the listed String extras
  and never throw, and the contract fixtures in `:core`'s tests.

## Gotchas

- The ATAK SDK may not be redistributed: never in git, CI caches, artifacts or zips.
- One build per ATAK major.minor. `atakVersion`, the catalog's `kotlinStdlib`, the ATAK-ships list in the root
  `build.gradle.kts` and takdev's version and sha256 pin in `app/build.gradle.kts` move together, from the new
  SDK's `docs/dependencies.txt` and its `atak-gradle-takdev.jar`. Re-check the first part of
  `proguard-rules.pro`, `minSdk` and the README support table against the new SDK.
- Code in ATAK's process never bundles a library ATAK ships; declare it compileOnly. A module that runs in the
  plugin's own process is the one exception, and it needs an owner-approved allowlist.
- takdev 3.5.3 blocks Gradle 9 and AGP 9, and the configuration cache. Gradle stays on 8.14.x patches, which run
  on JDK 17 to 24 only: JDK 25 fails with a bare version number.
- Gradle never verifies `files()`, `fileTree()` or `apply(from)`; the fences refuse them, apart from takdev's
  hash-checked jar.
- Use `object :`, never SAM lambdas, in ATAK callbacks. Never add `proguard-android-optimize.txt`.
- Never use `android.R.style.Theme_Holo` in code: it is deprecated and fails the build. Use `R.style.PluginTheme`.
- The plugin description is one line. Versions come from `gradle.properties`, never takdev's git-based ones,
  because TPP builds have no `.git`.
- takdev's lint runs in release builds only, and its repackage check never fires for this layout.
- `:core` is bounded to the JDK 17 API, but no lint checks Android's API level there: review `:core` changes
  against the plugin's minSdk.
- Never set `takrepo.requireMavenLocal` or `requireMavenLocal`; the build refuses both.
- ATAK rules get probes through stand-ins under main.jar's names in `core/src/probe/kotlin/com/atakmap/`; nothing
  there is ATAK's, and none of it reaches main or `:app`.
- Debug (SDK-key) builds go on test handsets only. A signer change needs an uninstall.
- Dispatch the PR workflow from a branch: on `main` it fails `no-commit-to-branch`.
- A Dependabot PR needs a version-bump commit before it can merge.
- Logging is settled: logcat through JUL (`PluginLog` in `:core`), with the AUDIT level for security events.
  Never log keys, credentials, positions or message content.
- Deliberate deviations from the pvarki standards: no Dockerfile (the ATAK SDK cannot go in an image; the
  SDK-free build is pinned by the wrapper and dependency verification); and config-ci-library's `general-check`
  still runs its own actions by tag and `validate-bumpversion@main`, and its `release-notes` runs
  `docker/login-action` by tag. Those two are fixed upstream, not here.
- Commit subjects of 50 characters or fewer are checked in review; the commit-msg hook checks the type only.

## Interim Kotlin rules (until the best-practices Kotlin guide lands)

- ktlint's official style through `.editorconfig`. Android Lint and `allWarningsAsErrors` are gates, with no
  baselines.
- JUnit 4, kotlin-test and hand-written fakes; no mocking framework.
- The owner approves every dependency.
- Sources are Kotlin and build scripts `.kts` only.
- The deny scan is J1's hard stop over the entry points `gradle/class-scan-rules.txt` enumerates in the JDK,
  Android, Kotlin and ATAK: reflection, class loading, process execution, custom trust, process-wide JVM hooks,
  web content and the ATAK credential, certificate, key and token stores it names. It reads the compiled classes
  of `:core` and of every `:app` variant, and also refuses invokedynamic, which the root compiler flags keep
  Kotlin from emitting. A class rule also matches subtypes, and a method or field rule also matches a reference
  through a subtype, resolved from the scanned classes, the compile classpath and the build's JDK (the SDK-free
  `:core` scan has no android.jar; `:app` rescans `:core` with it). ATAK's `main.jar` itself is not scanned, so
  an ATAK API the rules do not name passes: review covers the rest. A rule change needs security review. A plugin that
  needs one rule lifted for one class lists it in `gradle/class-scan-exceptions-<module>.txt` with its reason: a
  security relaxation, reviewed like a rule change. Pinned rules cannot be lifted, and an unused exception fails.
  `kotlin-forbidden-apis` is advisory early feedback on the usual spellings in source.
- The surface lock is J1's reviewed guard: `gradle/class-surface-core.txt` (`:core`, checked by the SDK-free job)
  and `gradle/class-surface-app.txt` (`:app` civRelease) list every external class, field and method the
  classes reference, without descriptors. `check` fails on an added or a stale line and prints both. Known
  ceiling: a field or method a plugin class inherits, used through a plugin-typed receiver (`this` included), has
  the plugin class as its owner and is left out of the lock; review sees only the supertype's class line.

## Related repos

- pvarki/config-ci-library: the pre-commit config, `general-check`, `tag-release` and `release-notes`.
- pvarki/markdown-pvarki-best_practises: the standards and the agent harness.
