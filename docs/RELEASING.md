# Releasing

Releases run from local scripts. No GitHub Actions publish a release. Tags are `x.y.z` without `v`.
One universal release APK (armeabi-v7a + arm64-v8a) and one debug APK. No per-ABI APKs.

## Release

Write the changes under `## Unreleased` in `CHANGELOG.md` and commit. Check out `master` with a clean tree.

```bash
make release VERSION=x.y.z
# device check of the APK in target/release-x.y.z/
make release-publish VERSION=x.y.z
```

`make release` (`scripts/release.sh x.y.z --prepare`):

- When `versionName` differs, commits `Release x.y.z`: `versionName`, `versionCode` (`major*10000 + minor*100 + patch`), the `CHANGELOG.md` heading with the date, the version and APK link in `remote/public/index.html`. `x.y.z` must be greater than the last tag.
- Runs `./gradlew clean testDebugUnitTest assembleRelease assembleDebug` through `build-slot`. A rerun after a failed build uses the existing commit.
- Verifies the release APK certificate with `apksigner` against the `keystore.properties` alias.
- Writes `target/release-x.y.z/`: both APKs, `SHA256SUMS`, `NOTES.md`, `COMMIT`.

`make release-publish` (`--publish`) needs `HEAD` at the commit of the stage. It pushes `master`, tags, creates the GitHub release with both APKs and `SHA256SUMS`, deploys the site and checks that the live page shows `x.y.z`.
Each step skips itself when done: run it again to finish an interrupted publish.

## Site without a release

```bash
make site
```

`scripts/site.sh` deploys `remote/` with wrangler. It needs a clean `remote/` and a published GitHub release for the version on the page.

## Local files (gitignored)

- `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) and `secrets.properties`.
- `deploy.properties`, from `deploy.properties.example`. The Cloudflare key and e-mail come from the 1Password item at deploy time (fields `credential`, `notesPlain`).
