# Releasing

CI builds one universal release APK (armeabi-v7a + arm64-v8a) and one debug APK. No per-ABI APKs.

1. Bump `versionCode` and `versionName` in `build.gradle.kts`.
2. Write `release-notes/v<version>.md` (Russian bullet list).
3. Commit.
4. Tag: `git tag v<version>` (must equal `v` + `versionName`, or the workflow fails).
5. Push the tag: `git push origin v<version>`.

`.github/workflows/release.yml` builds, tests, renders `.github/release-template.md` with `.github/scripts/render-release.sh`, and publishes the GitHub release with `tushflix-<version>.apk`, `tushflix-<version>-debug.apk` and `SHA256SUMS.txt`.
A manual run (workflow_dispatch with a `tag` input) does the same for an existing tag.

## Repository secrets

- `OAUTH_CLIENT_SECRET`
- `RELEASE_KEYSTORE_BASE64` (base64 of the keystore file)
- `RELEASE_KEYSTORE_PASSWORD` (store and key password)
- `RELEASE_KEY_ALIAS`
