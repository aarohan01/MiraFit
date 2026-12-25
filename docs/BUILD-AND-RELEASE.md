# Build and release

## Edit from your computer

Once the private GitHub repository is connected, clone it, open its root in Android Studio, and create a branch for a change.

```bash
git clone https://github.com/aarohan01/MiraFit.git
cd MiraFit
git switch -c feature/example
```

Build the debug variant and test it on an emulator. Check the diff, commit the change, push your branch, and open a pull request. Keep `main` as the stable line and use version tags to mark releases. If the repository is published under a different owner or name, use its Clone URL in the first command.

## Verification

Run `./gradlew testDebugUnitTest lintDebug assembleDebug`, or use `.\gradlew.bat` on Windows. Reports are under `app/build/reports/`. The [testing guide](TESTING.md) includes real-device checks. Run `python mcp/test_server.py` after installing `mcp/requirements.txt` for local MCP changes, and run `node inbox/check.mjs` for inbox changes.

Use preview APKs for layout and visual review. Verify functional changes separately using the production app path and the relevant real-device or integration checks.

## Build variants and signing

| Variant | Use |
| --- | --- |
| Debug | Installs as MiraFit Debug (`dev.mirafit.debug`) and uses a local debug key. Use synthetic data for dangerous operations such as restore tests. |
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

Previews are counted for each version. Before building one, raise `previewNumber` in `app/build.gradle`. When `versionName` has changed since the last preview, set `previewOf` to the new version and `previewNumber` to 1. Until then the old number is left out. Only the Debug variant carries it, as in `0.6.15-preview.1`, and Settings → Version shows it as "0.6.15 · Preview 1".

Increment `versionCode` and `versionName` in `app/build.gradle` for a release. Test upgrade and restore on synthetic data, check APK alignment and signing, record known device gaps in the plan, and tag the verified source. Package every delivered APK in a ZIP archive and verify the extracted APK matches the original signed file. Store the ZIP and test evidence with release artifacts. Keep keys, backups, generated files and health exports out of commits.
