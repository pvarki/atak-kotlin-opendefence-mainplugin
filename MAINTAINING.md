# Maintaining ODMain

Releases, versions and the repository settings. [README.md](README.md#build-and-run) covers the build, and
[AGENTS.md](AGENTS.md#commands) lists every command.

## ATAK lines

ODMain ships one APK per ATAK line (major.minor), from one source tree. TPP builds the line that `atakVersion` in
`gradle.properties` names.

| Line | Branch     | `atakVersion` | Release tag          |
| ---- | ---------- | ------------- | -------------------- |
| 5.6  | `main`     | `5.6.0`       | `v<version>`         |
| 5.8  | `atak-5.8` | `5.8.0`       | `v<version>-atak5.8` |

5.6 is the main line because Google Play ships it. `atak-5.8` differs from `main` in `atakVersion=5.8.0` alone and
never gets a change of its own: every change lands on `main` first. A maintainer with admin rights on the repository
creates `atak-5.8` once, from `main`, with the commit that sets `atakVersion=5.8.0`. The line table in
`app/build.gradle.kts` pins each line's SDK release, its `main.jar` and its takdev, so no other setting differs.

A line's first release tag waits for a reviewed sweep of its main.jar into the deny rules
([AGENTS.md](AGENTS.md#kotlin-rules)). Both lines' sweeps are in, and 5.8's is reviewed, so `atak-5.8` is tagged as
[Release](#release) says.

## Release

The APK checks need the Android SDK's `cmdline-tools;latest` (apkanalyzer).

1. Check that no heading in `gradle/class-scan-*.txt` says "security review pending": each one blocks the release
   until it names who reviewed it and when ([AGENTS.md](AGENTS.md#crown-jewels)).
2. Merge to `main`, with the version bumped ([Versioning](#versioning)). CI tags `v<version>`, writes the release
   notes and attaches one TPP submission per ATAK line in `LINES` (`push_to_main.yml`),
   `OpenDefenceMain-<version>-atak5.6.zip` and `OpenDefenceMain-<version>-atak5.8.zip`: `git archive` of the tag
   under one root folder, `OpenDefenceMain/`, with `atakVersion` set to the line, plus `POINT_OF_CONTACT.txt`
   (contact@opendefence.fi). If the run warns that the version was already released, stop: the tag was not made by
   CI. The push that creates `main` is never released.
3. Open a pull request from `main` into `atak-5.8` and merge it with a merge commit. Run
   `git fetch origin atak-5.8 --tags` and check that `git diff v<version> origin/atak-5.8` shows only the
   `atakVersion` line, then tag `origin/atak-5.8` as `v<version>-atak5.8` and push the tag. CI attaches
   `OpenDefenceMain-<version>-atak5.8.zip`, the 5.8 TPP submission made the same way from that tag, to the
   `v<version>` release. It refuses a tag that is not on `atak-5.8`, or whose `gradle.properties` names another
   version or another ATAK line.
4. A maintainer with a TAK.gov account downloads each zip from the `v<version>` release and submits it to the
   Third-Party Pipeline, which builds it in devkit mode ([AGENTS.md](AGENTS.md#gotchas)) and signs it. TPP names the
   APK after the root folder.
5. Optional, before submitting: unpack a copy of each, add `local.properties` with that line's SDK as `sdk.path`, and
   build `./gradlew assembleCivRelease` on JDK 17. Check each APK: one exported component and only the
   `android.permission.VIBRATE` permission (`apkanalyzer manifest print`), no `kotlin` package
   (`apkanalyzer dex packages --defined-only`).

Debug builds carry the SDK development key and load only in developer ATAK. Never put one on an operational
device.

## Versioning

`X.Y.Z+YYMMDD` in `.bumpversion.toml`, written into `gradle.properties` by `bump-my-version` (per user,
`uv tool install bump-my-version`). The Android versionCode puts the ATAK baseline first (ATAK 5.6 with 1.2.3 gives
`506010203`, ATAK 5.8 `508010203`), so moving to a newer ATAK always upgrades. Both lines carry the same version.

## Rulesets (set by hand; templates do not copy them)

- `main`: a PR with one approval and last-push approval, linear history, rebase as the only allowed merge method
  (turn off squash merging in the repo settings), no force-push, deletion or bypass, and these required checks:
  `general-check / Run Pre-Commit Checks using Prek`, `general-check / Validate .bumpversion.toml` and
  `sdk-free`.
- `atak-5.8`: as `main`, but without linear history and with merge commits as the only allowed merge method,
  because it takes `main` by merging. The repo settings allow merge commits for it.
- `refs/tags/v*`: block updates and deletions, with no bypass. Creation stays open, so the release job can tag.
