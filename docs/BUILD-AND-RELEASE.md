# Build and release

## Edit from your computer

Clone the repository, open its root in Android Studio, and create a branch for a change.

```bash
git clone https://github.com/aarohan01/MiraFit.git
cd MiraFit
git switch -c feature/example
```

For anything that is seen on a screen, use the shared parts in [Design parts](DESIGN.md) and add new ones there. Build the debug variant and test it on an emulator. Check the diff, commit the change, push your branch, and open a pull request. `main` holds only approved work and is the source of every release. Each change is merged as one commit. The repository is public, so keep names, addresses, readings, and real diaries out of code, tests, notes, and commits.

## Verification

Run `./gradlew testDebugUnitTest lintDebug assembleDebug`, or use `.\gradlew.bat` on Windows. Reports are under `app/build/reports/`. GitHub runs the same tasks for every pull request (`.github/workflows/android.yml`), side by side on five computers, plus the part of lint that belongs to a signed build (`lintVitalPersonal`). Exactly the same files are not checked twice, so `main` is only checked again when a merge changed something. A run that hangs is ended after 12 minutes and started once more. Two tests need Linux, so check there before a release. The [testing guide](TESTING.md) includes real-device checks. Run `python mcp/test_server.py` after installing `mcp/requirements.txt` for local MCP changes, and run `node inbox/check.mjs` for inbox changes.

Saved data must survive every update. `app/src/test/resources` holds diaries and backups that were written by released versions, such as `saved0616.json`, and tests that open them. Never write these files anew. For a release, add a pair that the version before it wrote, and check that it opens unchanged. A new field of `Diary` needs a default or must be nullable.

A pull request that raises `versionCode` is also tried on two virtual phones (`.github/workflows/try.yml`): the app is updated from the version on `main` with a filled diary, one phone saves a new backup and restores it, and the other has Android end the app while something is typed and restores the old backup. Any other script in `.github/try` can be started by hand on its branch.

Use preview APKs for layout and visual review. Verify functional changes separately using the production app path and the relevant real-device or integration checks.

## Build variants and signing

| Variant | Use |
| --- | --- |
| Debug | Installs as MiraFit Debug (`dev.mirafit.debug`). It uses the local debug key, or a preview key that stays the same, so that previews can update each other. Use synthetic data for dangerous operations such as restore tests. |
| Personal | The standard distributed MiraFit package, `dev.mirafit.colorcheck`. Updating an installed copy requires its existing signing certificate. |
| Release | Unsigned APK for the separately managed `dev.mirafit` installation. Sign with that installation's existing private key. |

For a standard update, set these environment variables locally using the existing MiraFit signing identity.

| Variable | Value |
| --- | --- |
| `MIRAFIT_SIGNING_STORE` | Path to the existing keystore outside the checkout |
| `MIRAFIT_SIGNING_STORE_PASSWORD` | Keystore password |
| `MIRAFIT_SIGNING_KEY_ALIAS` | Alias for the existing signing key |
| `MIRAFIT_SIGNING_KEY_PASSWORD` | Key password |

Run `./gradlew assemblePersonal`. The build requires an explicit signer and checks its certificate before packaging. Check the package ID, version code, and signer fingerprint of the resulting `app/build/outputs/apk/personal/app-personal.apk` against the previous distributed APK. Use `apksigner verify --print-certs` to inspect the public certificate. Back up the original keystore in private encrypted storage and keep the credentials in your password manager. Test that a recovered copy passes `./gradlew :app:verifyPersonalSigning`. Without the existing key, Android will reject an in-place update.

For the separate Windows signer, build `assembleRelease`, copy `app/build/outputs/apk/release/app-release-unsigned.apk` next to `tools/windows/Sign-MiraFit.cmd` as `MiraFit-unsigned.apk`, then run the command and use that installation’s existing signing identity.

Previews are counted for each version. Before building one, raise `previewNumber` in `app/build.gradle`. When `versionName` has changed since the last preview, set `previewOf` to the new version and `previewNumber` to 1. Until then the old number is left out. Only the Debug variant carries it, as in `0.6.16-preview.1`, and Settings → Version shows it as "0.6.16 · Preview 1".

The checks also build the preview of a pull request, signed with the preview key. It waits as a ZIP in a draft release named `previews`, which only owners of the repository see. To build one yourself, run `./gradlew assembleDebug -Pphone`. It leaves out the code of the scanners for x86 processors, which only emulators have, and makes the ZIP about a third smaller. The Personal and Release variants always leave it out, so they can't scan on an x86 emulator.

Increment `versionCode` and `versionName` in `app/build.gradle` for a release. Test upgrade and restore on synthetic data, check APK alignment and signing, record known device gaps in the plan, and tag the verified source. Package every delivered APK in a ZIP archive and verify the extracted APK matches the original signed file. Store the ZIP and test evidence with release artifacts. Keep keys, backups, generated files and health exports out of commits.
