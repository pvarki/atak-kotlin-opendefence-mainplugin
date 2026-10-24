# Maintaining ODMain

Releases, versions and the repository settings. [README.md](README.md#build-and-run) covers the build, and
[AGENTS.md](AGENTS.md#commands) lists every command.

## Release

The APK checks need the Android SDK's `cmdline-tools;latest` (apkanalyzer).

1. Merge to `main`. CI tags `v<version>` and writes the release notes. If the run warns that the version was
   already released, stop: the tag was not made by CI.
2. Archive the tag, never the working tree, and only a tag on reviewed `main`:
   `git fetch origin main --tags && git merge-base --is-ancestor v<version> origin/main && git archive --format=zip --prefix=<repo>/ -o <scratch>/<repo>-<version>.zip v<version>`
3. Unpack it, add `local.properties`, and build `./gradlew assembleCivRelease`. Check the APK: one exported
   component and only the `android.permission.VIBRATE` permission (`apkanalyzer manifest print`), no `kotlin`
   package (`apkanalyzer dex packages --defined-only`).
4. Add the point-of-contact address to the zip only. The named TAK.gov account holder submits it to the
   Third-Party Pipeline, which builds and signs the release.

Debug builds carry the SDK development key and load only in developer ATAK. Never put one on an operational
device.

## Versioning

`X.Y.Z+YYMMDD` in `.bumpversion.toml`, written into `gradle.properties` by `bump-my-version` (per user,
`uv tool install bump-my-version`). The Android versionCode puts the ATAK baseline first (ATAK 5.6 with 1.2.3 gives
`506010203`), so moving to a newer ATAK always upgrades.

## Rulesets (set by hand; templates do not copy them)

- `main`: a PR with one approval and last-push approval, linear history, rebase merging only (turn off squash
  and merge commits in the repo settings), no force-push, deletion or bypass, and these required checks:
  `general-check / Run Pre-Commit Checks using Prek`, `general-check / Validate .bumpversion.toml` and
  `sdk-free`. Require code-owner review once CODEOWNERS exists.
- `refs/tags/v*`: block updates and deletions, with no bypass. Creation stays open, so the release job can tag.

## Cut on purpose, and when to add it

| Cut                                                  | Add when                                                             |
| ---------------------------------------------------- | -------------------------------------------------------------------- |
| `gradlew.bat`                                        | Never: CRLF conflicts with `forbid-crlf`; Windows works through WSL2 |
| build-logic, convention plugins                      | Four or more modules                                                 |
| detekt, Spotless, Kover, JUnit 5, MockK, Robolectric | Not in the template; a plugin adds one only with a proof it can fail |
| androidx.test, Espresso in ATAK                      | Android logic that unit tests cannot reach                           |
| Compose, more styles or widgets                      | The first custom widget, or a decision on Compose                    |
| Native code, mil or gov flavors, App Bundle files    | The first native library, a mil or gov order, AAB distribution       |
| A plugin CI job with the SDK                         | The SDK-in-CI decision; a skipped job is a check that cannot fail    |
| CI cache, SBOM, PGP verification                     | CI time hurts, or TPP or a customer asks                             |
| CODEOWNERS                                           | Harness adoption, with real names; then require code-owner review    |
| A styles repository                                  | Two shipped plugins share real UI code beyond one theme              |
