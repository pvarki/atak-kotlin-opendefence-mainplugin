# Maintaining ODMain

Releases, versions and the repository settings. [README.md](README.md#build-and-run) covers the build, and
[AGENTS.md](AGENTS.md#commands) lists every command.

## ATAK lines

ODMain ships one APK per ATAK line (major.minor), from one source tree: the three newest lines TAK.gov publishes.
`gradle/atak-lines.txt` is the one list of them, oldest first, with each line's reviewed SDK release and the sha256 of
its `main.jar` and takdev jar, so no other setting differs. The build reads its pins from there, CI bakes one TPP zip
per line in the tag's list (`push_to_main.yml`), and `checkAtakLines`, part of `check` and the sdk-free job, fails while
a line lacks its trust lines or its sweep record, or a retired line leaves either behind. TPP builds the line that
`atakVersion` in `gradle.properties` names, so each zip differs only by `atakVersion`. 5.8 is the line
`gradle.properties` names, the one a checkout builds by default. A local build against another patch release of the
line warns and names that SDK's hashes; another line's SDK or another takdev version fails.

Every supported line builds from `main`, and every change runs the full gate on each line
([AGENTS.md](AGENTS.md#commands)). Code that only one line needs goes in `app/src/atak<major.minor>/kotlin`
([AGENTS.md](AGENTS.md#gotchas)).

When TAK.gov publishes a new line, add it and retire the oldest in one pull request, with a minor version bump.

Add a line, with its SDK zip unpacked:

1. A row in `gradle/atak-lines.txt`: the SDK release, `sha256sum <SDK>/main.jar`, the takdev version
   (`takdevVersion` in `unzip -p <SDK>/atak-gradle-takdev.jar META-INF/MANIFEST.MF`; the samples name only `3.+`) and
   `sha256sum <SDK>/atak-gradle-takdev.jar`.
2. Its trust lines in `gradle/verification-metadata.xml`, copied from the newest line's block with the line's
   numbers: `atak-connected-test` at the SDK release, the SDK's artifacts at the line's patch releases, and takdev
   when the version is new. `checkAtakLines` names what is missing.
3. Sweep its `main.jar` into `gradle/class-scan-rules.txt` ([AGENTS.md](AGENTS.md#kotlin-rules)), and record it in
   that file's header: `# Swept: ATAK <line>, main.jar <SDK release>, security review pending.` Replace "security
   review pending" with who reviewed it and when once someone has; until then the release is blocked (step 1 of
   [Release](#release)).
4. `kotlinStdlib` and every compileOnly version stay at or below what the oldest line ships (its SDK's
   `docs/dependencies.txt`).
5. `app/src/atak<line>/kotlin/fi/opendefence/atak/main/marker/SymbolVersion.kt`, the line's `SYMBOL_VERSION`: the
   version digits ODMain hands that line's ATAK, `11` on every line, so one wire form draws everywhere. Read the new
   SDK's `ATAKUtilities.getDefaultSymbologyProvider` (which providers it registers) and
   `MilStd2525dSymbolTableBase.getSymbol` (which version it takes), and check that the line resolves `11`; a line that
   does not needs a decision first. A code of a version the line's tables do not take draws blank on a strict line, and
   nothing at build time catches it. Check a placed mark on that line's emulator, and put the evidence in the commit
   body ([ATAK-NOTES.md](ATAK-NOTES.md), "A symbol code needs its table's own version digits"). Every line moves to `10`
   together, when TAK ships an APP-6D provider on 5.6.
6. `sdk.path.<line>` in `local.properties`, then `./gradlew -PatakVersion=<line>.0 writeClassSurface` and review the
   diff, and the full gate on every line.
7. A row in the README support table, and the line in the manual's and ODMain's own texts where they name lines.

Retire the oldest line:

1. Its row in `gradle/atak-lines.txt`, its trust lines (`checkAtakLines` names them), its sweep record, and its row in
   the README support table.
2. `app/src/atak<line>/kotlin`, if any, goes too.
3. The deny rules and `kotlinStdlib` may follow the new oldest line; the surface lock may shrink
   (`writeClassSurface`).

## Release

The APK checks need the Android SDK's `cmdline-tools;latest` (apkanalyzer).

1. Check that nothing in `gradle/class-scan-*.txt` says "security review pending", neither a heading nor a line's
   sweep record: each one blocks the release until it names who reviewed it and when
   ([AGENTS.md](AGENTS.md#crown-jewels)).
2. Before the release PR merges, run `tpp-sbom-trust` and then `tpp-check` (python-atak-tpp-preflight 0.6.0 or
   later) on this checkout, in the preflight checkout:

   ```sh
   uv run tpp-sbom-trust <this checkout>
   uv run tpp-check <this checkout>
   ```

   After the build, TPP runs a second Gradle build for the SBOM and the dependency-check report, which looks up the
   CycloneDX launcher's classpath and every dependency's POM. `tpp-sbom-trust` adds the files that
   `gradle/verification-metadata.xml` does not yet list, each with its sha256, for every line in
   `gradle/atak-lines.txt`, and checks that the step then verifies (`ATAK <line>: TPP's SBOM step verifies`).
   Without it TPP still builds and signs the APK, but its SBOM and dependency-check steps fail. Commit the metadata
   change in the release PR; `tpp-check` must then find no missing trust lines.

3. Merge to `main`, with the version bumped ([Versioning](#versioning)). CI tags `v<version>`, writes the release
   notes and attaches one TPP submission per ATAK line in the tag's `gradle/atak-lines.txt`,
   `OpenDefenceMain-<version>-atak<line>.zip`: `git archive` of the tag
   under one root folder, `OpenDefenceMain/`, with `atakVersion` set to the line, without the deny scanner's probes
   (`.gitattributes`), plus `POINT_OF_CONTACT.txt` (contact@opendefence.fi). It also attaches
   `OpenDefenceMain-<version>-sbom.cdx.json`, a CycloneDX list of the libraries the APK ships (`app/gradle.lockfile`),
   and marks the release a pre-release: it has no signed APK yet. If the run warns that the version was already
   released, stop: the tag was not made by CI. The push that creates `main` is never released.
4. A maintainer with a TAK.gov account downloads each zip from the `v<version>` release and adds the user manual to
   it with `tpp-manual` from python-atak-tpp-preflight (0.4.0 or later):

   ```sh
   uv run tpp-manual --sdk <newest line's SDK folder> OpenDefenceMain-<version>-atak*.zip
   ```

   It builds the PDF from each zip's own `docs/user_manual/` with the SDK's manual template, which may not be
   redistributed, and adds it as `app/src/main/assets/usermanual.pdf`; the submitted zips differ from the release's
   by that one file ([docs/user_manual/README.md](docs/user_manual/README.md)). Keep the newest line's PDF also as a
   file of its own beside the zips, `OpenDefenceMain-<version>-usermanual.pdf`, so a release's manual can be found
   without opening a zip; the lines share their features. Before submitting, `tpp-check` (0.5.0 or later) on the
   checkout lists any POM trust line TPP would miss and the lines its Fortify scan reports as passwords.

   The maintainer then submits each zip to the Third-Party Pipeline, which builds it in devkit mode
   ([AGENTS.md](AGENTS.md#gotchas)) and signs it. TPP names the APK after the root folder. It returns
   `app-civ-release-unsigned.apk`, signed despite its name (signer
   `CN=TAK Product Center ATAK Untrusted Plugin Release, OU=Product Center, O=TAK`, certificate SHA-256
   `f24a38057275fcecf67be975ab803d12f75dc23581bef69cba9eb03a15bb8c17`), with `app-civ-release.aab` and
   `civRelease-app-mapping.txt`.

5. `tpp-result` (0.5.0 or later) reads TPP's downloads: each line's build, the APK's signer, Fortify's findings and
   dependency-check's CVEs. Attach each line's APK to the same release as `OpenDefenceMain-<version>-atak<line>.apk`,
   then run the Signed build workflow for the tag. `tpp-upload` (python-atak-tpp-preflight) does both from TPP's
   downloads, naming each APK from its manifest. The workflow accepts only that name: a TAK.gov-style name such as
   `ATAK-Plugin-<Name>-<version>-<commit>-<line>-civ-release.apk` is refused, so keep that name everywhere. By hand:

   ```sh
   gh release upload v<version> OpenDefenceMain-<version>-atak*.apk
   gh workflow run signed_build.yml -f tag=v<version>
   ```

   It checks each APK against the tag and removes one that fails. Once every line's APK has passed, it
   publishes the release (python-atak-tpp-preflight's `docs/ci.md`, Signed build). Testers take the APKs from
   the latest release.

6. Optional, before submitting: unpack a copy of each, add `local.properties` with that line's SDK as `sdk.path`, and
   build `./gradlew assembleCivRelease` on JDK 17. Check each APK: one exported component and only the
   `android.permission.VIBRATE` permission (`apkanalyzer manifest print`), no `kotlin` package
   (`apkanalyzer dex packages --defined-only`).

Debug builds carry the SDK development key and load only in developer ATAK. Never put one on an operational
device. TPP's signed APKs load only in Play or TAK.gov ATAK, so test a release there.

## Vulnerabilities

`vulnerabilities.yml` runs python-atak-tpp-preflight's shared scan daily, on pull requests that change dependencies, and
by hand (that repository's `docs/ci.md`). A known vulnerability in what the APK ships, `app/gradle.lockfile`, fails the
run. Update the library, or accept the advisory in `osv-scanner.toml` with an end date and a reason; either way it is a
pull request, so a release.

## TPP preflight

Each pull request from a branch of this repository replays TPP's build of every ATAK line (`tpp_preflight.yml`), with
python-atak-tpp-preflight's action (that repository's `docs/ci.md`). The job reads each line's ATAK SDK from an
internal package, `ghcr.io/pvarki/atak-civ-sdk-<line>`, which every member of the organisation can pull, so everyone
who can push a branch here can read the SDK: organisation membership and write access are only for people who may hold
it. Dependabot's pull requests are skipped: run the workflow by hand on that branch, after
reading the change. A fork's pull request would run its own copy of the workflow, so "Run workflows from fork pull
requests" stays off (Settings, Actions, General). The check is not required.

## Versioning

`X.Y.Z+YYMMDD` in `.bumpversion.toml`, written into `gradle.properties` by `bump-my-version` (per user,
`uv tool install bump-my-version`). The Android versionCode puts the ATAK baseline first (ATAK 5.6 with 1.2.3 gives
`506010203`, ATAK 5.8 `508010203`), so moving to a newer ATAK always upgrades. Both lines carry the same version.

## Rulesets (set by hand; templates do not copy them)

- `main`: a PR with one approval and last-push approval, linear history, rebase as the only allowed merge method
  (turn off squash merging in the repo settings), no force-push, deletion or bypass, and these required checks:
  `general-check / Run Pre-Commit Checks using Prek`, `general-check / Validate .bumpversion.toml` and
  `sdk-free`.
- `refs/tags/v*`: block updates and deletions, with no bypass. Creation stays open, so the release job can tag.
