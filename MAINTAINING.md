# Maintaining ODMain

Releases, versions and the repository settings. [README.md](README.md#build-and-run) covers the build, and
[AGENTS.md](AGENTS.md#commands) lists every command.

## ATAK lines

ODMain ships one APK per ATAK line (major.minor), from one source tree. TPP builds the line that `atakVersion` in
`gradle.properties` names.

| Line | `atakVersion` |
| ---- | ------------- |
| 5.6  | `5.6.0`       |
| 5.8  | `5.8.0`       |

Every supported line builds from `main`, and every change runs the full gate on each line
([AGENTS.md](AGENTS.md#commands)). 5.6 is the line `gradle.properties` names, because Google Play ships it; CI sets
`atakVersion` for each other line's TPP zip ([Release](#release)). The line table in `app/build.gradle.kts` pins each
line's SDK release, its `main.jar` and its takdev, so no other setting differs.

A line joins `LINES` in `push_to_main.yml`, and so the release, only after a reviewed sweep of its main.jar into the
deny rules ([AGENTS.md](AGENTS.md#kotlin-rules)). Both lines' sweeps are in, and 5.8's is reviewed.

## Release

The APK checks need the Android SDK's `cmdline-tools;latest` (apkanalyzer).

1. Check that no heading in `gradle/class-scan-*.txt` says "security review pending": each one blocks the release
   until it names who reviewed it and when ([AGENTS.md](AGENTS.md#crown-jewels)).
2. Merge to `main`, with the version bumped ([Versioning](#versioning)). CI tags `v<version>`, writes the release
   notes and attaches one TPP submission per ATAK line in `LINES` (`push_to_main.yml`),
   `OpenDefenceMain-<version>-atak5.6.zip` and `OpenDefenceMain-<version>-atak5.8.zip`: `git archive` of the tag
   under one root folder, `OpenDefenceMain/`, with `atakVersion` set to the line, without the deny scanner's probes
   (`.gitattributes`), plus `POINT_OF_CONTACT.txt` (contact@opendefence.fi). It also attaches
   `OpenDefenceMain-<version>-sbom.cdx.json`, a CycloneDX list of the libraries the APK ships (`app/gradle.lockfile`),
   and marks the release a pre-release: it has no signed APK yet. If the run warns that the version was already
   released, stop: the tag was not made by CI. The push that creates `main` is never released.
3. A maintainer with a TAK.gov account downloads each zip from the `v<version>` release and submits it to the
   Third-Party Pipeline, which builds it in devkit mode ([AGENTS.md](AGENTS.md#gotchas)) and signs it. TPP names the
   APK after the root folder. It returns `app-civ-release-unsigned.apk`, signed despite its name (signer
   `CN=TAK Product Center ATAK Untrusted Plugin Release, OU=Product Center, O=TAK`, certificate SHA-256
   `f24a38057275fcecf67be975ab803d12f75dc23581bef69cba9eb03a15bb8c17`), with `app-civ-release.aab` and
   `civRelease-app-mapping.txt`.
4. Attach each line's APK to the same release as `OpenDefenceMain-<version>-atak<line>.apk`, then run the Signed build
   workflow for the tag. `tpp-upload` (python-atak-tpp-preflight) does both from TPP's downloads, naming each APK from
   its manifest. By hand:

   ```sh
   gh release upload v<version> OpenDefenceMain-<version>-atak5.6.apk OpenDefenceMain-<version>-atak5.8.apk
   gh workflow run signed_build.yml -f tag=v<version>
   ```

   It checks each APK against the tag: TPP's certificate as its only signer, the package, the version and the ATAK
   line, and no debug build. It removes an APK that fails. Once every line's APK has passed, it attaches `SHA256SUMS`
   and makes the release a full release, the latest one unless a newer version is already out. Until then the release
   stays a pre-release, and a run that ends short of publishing makes a full release a pre-release again. Testers take
   the APKs from the latest release.

5. Optional, before submitting: unpack a copy of each, add `local.properties` with that line's SDK as `sdk.path`, and
   build `./gradlew assembleCivRelease` on JDK 17. Check each APK: one exported component and only the
   `android.permission.VIBRATE` permission (`apkanalyzer manifest print`), no `kotlin` package
   (`apkanalyzer dex packages --defined-only`).

Debug builds carry the SDK development key and load only in developer ATAK. Never put one on an operational
device.

## Vulnerabilities

`.github/workflows/vulnerabilities.yml` runs daily, on pull requests that change dependencies, and by hand. It checks
two lists against OSV's database, which it downloads whole, so no package name leaves the run:

- What the APK ships, `app/gradle.lockfile`. A known vulnerability fails the run, and GitHub mails whoever last
  changed the workflow's schedule. Update the library, or accept the advisory in `osv-scanner.toml` with an end date
  and a reason; either way it is a pull request, so a release.
- What the build runs, `gradle/verification-metadata.xml`. AGP, lint and the compilers bring their own libraries, none
  of them in the APK. Their findings are listed in the run's summary and never fail it.

## TPP preflight

Each pull request from a branch of this repository replays TPP's build of every ATAK line (`tpp_preflight.yml`) on a
GitHub-hosted runner (`ubuntu-24.04`), with the python-atak-tpp-preflight action. The job reads each line's ATAK SDK
from the private package `ghcr.io/pvarki/atak-civ-sdk` with its own `GITHUB_TOKEN` (`packages: read`), and the action
checks every file against the hashes it keeps. The SDK is in that package only, never in git, caches, artifacts or zips.

So everyone who can push a branch here can read the SDK through this job, and the pull request's build code runs
beside it: write access is only for people who may hold the ATAK SDK. Dependabot's pull requests are skipped, whoever
pushes to them: run the workflow by hand on that branch, after reading the change. A fork's pull request would run its
own copy of the workflow, so "Run workflows from fork pull requests" stays off (Settings, Actions, General); to replay
one, push its head to a branch here after reading it. The check is not required.

The repository needs read access to the package (the package's Manage Actions access), and the action's repository must
be accessible from here. The package, the hashes and a new SDK release are in python-atak-tpp-preflight's `docs/ci.md`.
If a build runs out of memory on the standard runner (2 vCPU, 8 GB), `runs-on` moves to a 4-core larger runner.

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
