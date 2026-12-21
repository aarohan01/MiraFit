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

## Build variants and signing

| Variant | Use |
| --- | --- |
| Debug | Developer build for an emulator or a separate test device. Uses the local debug key. |
| Personal | The standard distributed MiraFit package, `dev.mirafit.colorcheck`. Updating an installed copy requires its existing signing certificate. |
| Release | Unsigned APK for the separately managed `dev.mirafit` installation. Sign with that installation's existing private key. |

Use `assemblePersonal` for a standard distributable only when the matching signer is available. Compare package ID, version code, and signer fingerprint to the installed release before handing off an in-place update. For the separate Windows signer, build `assembleRelease`, copy `app/build/outputs/apk/release/app-release-unsigned.apk` next to `tools/windows/Sign-MiraFit.cmd` as `MiraFit-unsigned.apk`, then run the command and use the existing signing identity. Store the signing key and passphrase in your private backup.

Increment `versionCode` and `versionName` in `app/build.gradle` for a release. Test upgrade and restore on synthetic data, check APK alignment and signing, record known device gaps in the plan, and tag the verified source. Package every delivered APK in a ZIP archive and verify the extracted APK matches the original signed file. Store the ZIP and test evidence with release artifacts. Keep keys, backups, generated files and health exports out of commits.
