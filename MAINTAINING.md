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
([AGENTS.md](AGENTS.md#kotlin-rules)). The rules are swept against 5.6 only, so `atak-5.8` gets no tag yet.

## Release

The APK checks need the Android SDK's `cmdline-tools;latest` (apkanalyzer).

1. Check that no heading in `gradle/class-scan-*.txt` says "security review pending": each one blocks the release
   until it names who reviewed it and when ([AGENTS.md](AGENTS.md#crown-jewels)).
2. Merge to `main`, with the version bumped ([Versioning](#versioning)). CI tags `v<version>`, writes the release
   notes and attaches `OpenDefenceMain-<version>.zip`, the 5.6 TPP submission: `git archive` of the tag under one
   root folder, `OpenDefenceMain/`, plus `POINT_OF_CONTACT.txt` (contact@opendefence.fi). If the run warns that the
   version was already released, stop: the tag was not made by CI. The push that creates `main` is never released.
3. Open a pull request from `main` into `atak-5.8` and merge it with a merge commit. Run
   `git fetch origin atak-5.8 --tags` and check that `git diff v<version> origin/atak-5.8` shows only the
   `atakVersion` line, then tag `origin/atak-5.8` as `v<version>-atak5.8` and push the tag, once 5.8's sweep is
   reviewed ([ATAK lines](#atak-lines)). CI attaches `OpenDefenceMain-<version>-atak5.8.zip`, the 5.8 TPP
   submission made the same way from that tag, to the `v<version>` release. It refuses a tag that is not on
   `atak-5.8`, or whose `gradle.properties` names another version or another ATAK line.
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
  `sdk-free`. Require code-owner review once CODEOWNERS exists.
- `atak-5.8`: as `main`, but without linear history and with merge commits as the only allowed merge method,
  because it takes `main` by merging. The repo settings allow merge commits for it.
- `refs/tags/v*`: block updates and deletions, with no bypass. Creation stays open, so the release job can tag.

## Left out on purpose, and when to add it

| Left out                                             | Add when                                                                                       |
| ---------------------------------------------------- | ---------------------------------------------------------------------------------------------- |
| `gradlew.bat`                                        | Never: CRLF conflicts with `forbid-crlf`; Windows works through WSL2                           |
| build-logic, convention plugins                      | Four or more modules                                                                           |
| detekt, Spotless, Kover, JUnit 5, MockK, Robolectric | Only with a proof that it can fail                                                             |
| androidx.test, Espresso in ATAK                      | Android logic that unit tests cannot reach                                                     |
| Compose, more styles                                 | A move to Compose, or a second theme                                                           |
| Native code, mil or gov flavors, App Bundle files    | The first native library, a mil or gov order, AAB distribution                                 |
| A plugin CI job with the SDK                         | CI can fetch the ATAK SDK without redistributing it; a skipped job is a check that cannot fail |
| CI cache, SBOM, PGP verification                     | CI time hurts, or TPP or a customer asks                                                       |
| CODEOWNERS                                           | The maintainers are named by GitHub handle; then require code-owner review                     |
| A styles repository                                  | Two shipped plugins share real UI code beyond one theme                                        |
