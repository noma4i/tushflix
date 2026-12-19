# Releasing

Releases run from a local script. No GitHub Actions publish a release. Tags are `x.y.z` without `v`.
One universal release APK (armeabi-v7a + arm64-v8a) and one debug APK. No per-ABI APKs.

## Before the release

1. Set `versionName` to `x.y.z` and `versionCode` to `major*10000 + minor*100 + patch` in `build.gradle.kts`. Example: 1.0.0 = 10000.
2. Add `## x.y.z - YYYY-MM-DD` to `CHANGELOG.md` with `### Added`, `### Changed` or `### Fixed` lists.
3. Commit both with the message `Release x.y.z`. The range since the previous tag holds exactly one such commit.
4. Check out `master` with a clean tree.

## Prepare

```bash
make release VERSION=x.y.z
```

`scripts/release.sh x.y.z --prepare` checks the version, the clean tree, the `master` branch, the `CHANGELOG.md` heading and the `Release x.y.z` commit.
It runs `./gradlew clean testDebugUnitTest assembleRelease assembleDebug` through `build-slot`.
It verifies the release APK certificate with `apksigner` against the `keystore.properties` alias certificate.
It writes `target/release-x.y.z/` with `tushflix-x.y.z.apk`, `tushflix-x.y.z-debug.apk`, `SHA256SUMS` and `NOTES.md` (the `CHANGELOG.md` section).

## Publish

```bash
make release-publish VERSION=x.y.z
```

`scripts/release.sh x.y.z --publish` needs the prepared stage and checks `SHA256SUMS`.
It creates the annotated tag `x.y.z` (`Tushflix x.y.z`), pushes the tag and runs `gh release create` with both APKs and `SHA256SUMS`.

## Local files

`keystore.properties` (keys `storeFile`, `storePassword`, `keyAlias`, `keyPassword`) and `secrets.properties` stay local and gitignored.
