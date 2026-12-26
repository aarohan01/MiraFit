# MiraFit 0.6.4

Recipe search starts above the footer and moves to the top while typing. The amount and unit have independent scroll wheels, and USDA foods can be used directly in recipes and the Diary. The Health screen shows connection status, permission and the latest available readings. See [Testing](TESTING.md) and the [UI review](UI-REVIEW.md).

See [Build and release](BUILD-AND-RELEASE.md) and the [User guide](USER-GUIDE.md). The Room database on this phone is authoritative. Personal signing, the Mira inbox and Google authorization are independent.

## Backups

Under Settings → Backup, use a dedicated folder with persistent read and write access. The folder can be on your device or supported by a document provider. A local folder alone cannot protect against loss of the phone. If Drive is only available in the single-file picker, save an additional encrypted backup there manually or configure Drive below.

The app schedules an encrypted copy about 90 seconds after changes settle. WorkManager also checks twice daily and Android may defer execution. An unchanged diary is skipped unless you choose Back up now. There is no automatic backup until a diary change has been saved. Verify the timestamp under Automatic meal backups. A successful read-back allows older files created by this configuration to be rotated. It retains the latest snapshot for each of 14 backup days and 6 backup months, with overlap. Manual copies stay separate. Turning the feature off keeps files and clears the saved local configuration. Re-enabling starts a new retention history. Save old recovery passwords with their dates.

Meal files use the existing MF01 format with PBKDF2 and AES-GCM. Automatic backups wrap the recovery passphrase with Android Keystore. The passphrase cannot be recovered from this package. A meal file covers recipes, food versions, food photos, entries, goals, categories, favorites, completion, applied request IDs, and the health readings saved in MiraFit. It names the version code that wrote it in `savedBy`. Device appearance, authorization and local sync settings stay separate. Health files use MFH1. Export health only saves encrypted local readings and Check health file previews the count of missing days. Existing days win on import. JSON and CSV meal exports are readable plaintext. Keep them private.

## Optional Google setup

The folder option and private Mira inbox work independently of Google developer registration. Automatic backups to Google Drive and the private Sheet need it: Google gives access only to an app whose package and signature it knows. Until then it refuses after you pick your account, and MiraFit says that Google doesn't know the app. The setup is done once, in a Google Cloud project you control:

1. Create a [project](https://console.cloud.google.com/projectcreate) with the Google account that keeps the backups.
2. In the [API library](https://console.cloud.google.com/apis/library), enable the Google Drive API, and the Google Sheets API for the private Sheet.
3. In [Google Auth Platform](https://console.cloud.google.com/auth/branding), fill in the name of the app and your email, and choose External as the audience. Under Audience, choose **Publish app**. An app that stays in Testing works only for the test users you add, and Google ends its access after 7 days. The drive.file scope that MiraFit uses needs no review by Google.
4. Under [Clients](https://console.cloud.google.com/auth/clients), create one client of the type Android for each app you use:

| App | Package name | SHA-1 of the signature |
| --- | --- | --- |
| MiraFit | dev.mirafit.colorcheck | CE:A4:86:A5:EA:2B:47:FB:62:65:0C:F6:82:F5:1F:58:C0:D4:56:77 |
| MiraFit Debug | dev.mirafit.debug | 23:7A:75:1C:F8:1B:73:3A:A3:7A:CB:DB:7E:AE:3F:9B:8D:48:45:4A |

An app signed with another key needs the SHA-1 of that key. Nothing has to be put into the app, so an installed version works as soon as Google knows it. Don't embed a client secret in the APK.

In Settings → Backup, choose **Turn on automatic backups** and **Back up to Google Drive**, and approve access. Look for MiraFit .mfit files in My Drive and compare the time under Backup. If Google wants to be asked again later, **Try again** does so. Sync private Sheet is separate and manual. It sends readable meal tables to a private Sheet named MiraFit - Meal sync. Review incoming changes before applying them and sync again for acknowledgment.

[Google Android authorization](https://developers.google.com/identity/authorization/android) · [Drive access](https://developers.google.com/workspace/drive/api/guides/api-specific-auth) · [Android signing](https://developer.android.com/studio/publish/app-signing)

## Watch and health

MiraFit reads from Android Health Connect. Zepp must publish the relevant data there, directly or through a sharing route you already use. Check each metric in Health Connect first. No Zepp credentials are required by MiraFit. The heart opens the connection overview and Manage permissions. MiraFit checks the last 30 days for recent readings by metric while that screen is open. **Connect and import all data** asks for all access and saves every missing day before today without a review step. You can also preview the selected day or the seven days ending on it and review the import before saving. Daily weight is an average. Steps, active energy and total energy are independent aggregates. The total already includes active energy. Missing metrics retain earlier values during a refresh. Seven-day imports protect manual and mixed days. Review individual days to change those. If a metric is absent, enter it manually or leave it blank. Imports are user-initiated. The connection overview refreshes while the Health screen is open. The home screen widgets can read steps, sleep, burned calories, and weight while the app is closed, about every half hour, once READ_HEALTH_DATA_IN_BACKGROUND is allowed in the settings of a widget. The readings of today that they last showed stay in a private file outside backups.

## Mira

The private [meal inbox](https://mirafit-meals-inbox.chatnobodys.chatgpt.site) and its MCP endpoint at /mcp use the signed-in account. The inbox holds your latest shared meal snapshot and pending requests. Use Delete inbox data to remove them. Sharing is optional. The MCP tools read that snapshot and queue proposed actions. The phone accepts a request file or pasted JSON and shows the details before saving. Replaying the same ID is safe. Hosted corrections and removals include the old entry for conflict detection. Upload a new export after applying a change, especially before using a new recipe in another meal. For example, save tikka first, apply, refresh the snapshot, then use a tikka pack in gravy. A request is never proof of a saved meal.

If the connection is missing, open a new chat with MiraFit Inbox enabled or use the local adapter. In a Python environment install `mcp/requirements.txt` and run `mcp/server.py` as an MCP stdio server with MIRAFIT_EXPORT set to the absolute path of the chosen meal JSON. The local adapter returns requests to paste or save as JSON. It never writes to your phone. The copy of the Mira instructions in this archive covers both methods.

## Building and tests

Use JDK 17, Android SDK 35 and build tools 35.0.0. From this folder run the Gradle wrapper with testDebugUnitTest lintDebug assembleRelease. Use gradlew.bat on Windows. Copy app/build/outputs/apk/release/app-release-unsigned.apk into the Windows folder as MiraFit-unsigned.apk and run the signer. Increment versionCode for later releases. The personal Gradle variant is the Colors test track and uses the local debug certificate, so rebuilding that variant on another machine produces a different test key.

For the local MCP suite run python mcp/test_server.py after installing its requirements. Run node check.mjs in the hosted inbox source folder using Node 24. Its tests use simulated private storage. The included hosted project identifier points to the private inbox. No deployment credentials are included.


## Label recognition

[ML Kit text recognition for Android](https://developers.google.com/ml-kit/vision/text-recognition/v2/android) supplies the bundled Latin model. The [ML Kit document scanner](https://developers.google.com/ml-kit/vision/doc-scanner/android) takes the photo and hands back a cropped, straightened picture. Google Play services downloads the scanner on first use, it runs on the phone, and it needs no camera permission. Label.kt falls back to the camera app without it. LabelText.kt straightens the recognized lines into rows, repairs common misreadings, reads the serving amount and nutrients for each column, and compares them with the calories. Ingredient.kt handles spelling variants, display titles, catalog records and ranking. The active tab uses a filled 21 dp icon and a 17 × 2.5 dp rounded line in the existing theme accent. The tab exposes its selected state to accessibility services.
