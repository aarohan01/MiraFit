# Integrations

MiraFit works without any of these. The Room database on the phone is the diary, and everything here only reads from it, keeps copies of it, or suggests changes to it. See the [User guide](USER-GUIDE.md) for how the pages work, and [Build and release](BUILD-AND-RELEASE.md) for signing.

## Backups

Under **Settings → Backup**, automatic backups go to Google Drive or to a folder that MiraFit may read and write. The folder can be on the phone or belong to another app that offers one. A folder on the phone doesn't help when the phone is lost, and MiraFit says so. If Drive can only be reached through Android's file picker, use **Save a backup file** there now and then, or set up Drive as described below.

- **When.** About 90 seconds after the last change, and twice a day through WorkManager. Android may delay both. A diary that hasn't changed is skipped unless you tap **Back up now**.
- **What is kept.** The latest copy of each of the last 14 days with a backup, and of 6 months. Older automatic copies are only removed after a new one was read back. Copies saved by hand are never removed.
- **Turning it off** keeps the files, forgets the place, and gives back the access to the folder. So does moving to another place. Turning it on again starts a new history.
- **Files.** Backups use the MF02 format: AES-GCM with a key from PBKDF2-HMAC-SHA256 and 600,000 rounds. Recovery copies (MFR2) and health files (MFH2) are made in the same way. Up to 0.6.17 the formats were MF01, MFR1, and MFH1 with 210,000 rounds, and they still open. `FileKind` in `Backup.kt` lists them all. The passphrase for automatic backups is protected by Android Keystore. MiraFit can't recover a passphrase.
- **What is in them.** Recipes, foods and their earlier versions, food photos, entries, goals, meal names, favorites, Trash, the days left out of averages, fasts, applied request IDs, and the health readings saved in MiraFit. `savedBy` names the version code that wrote the file. Themes, corners, motion, and the Google and folder settings stay on the phone.
- **Checked twice.** Every backup is opened once before it is saved and read back afterwards. Restoring one from a newer version warns when parts of it would be lost.
- **Copies on this phone** are private files of the app: a second copy, renewed at most once an hour, and every diary that a restore or repair replaced, for 30 days.
- **Health files** are saved and loaded on the Health Connect page and hold only readings. Days that are already on the phone win.
- **Export for a spreadsheet** (CSV) and **Export all data** (JSON) are readable by anyone who gets the file. Both leave out health readings, Trash, and the weight goal. `Diary.forExport` decides what the second one holds.

## Optional Google setup

Backups to a folder and the Mira inbox work without Google. Automatic backups to Google Drive and the private Sheet need it: Google gives access only to an app whose package and signature it knows. Until then it refuses after you pick your account, and MiraFit says that Google doesn't know the app. The setup is done once, in a Google Cloud project you control:

1. Create a [project](https://console.cloud.google.com/projectcreate) with the Google account that keeps the backups.
2. In the [API library](https://console.cloud.google.com/apis/library), enable the Google Drive API, and the Google Sheets API for the private Sheet.
3. In [Google Auth Platform](https://console.cloud.google.com/auth/branding), fill in the name of the app and your email, and choose External as the audience. Under Audience, choose **Publish app**. An app that stays in Testing works only for the test users you add, and Google ends its access after 7 days. The drive.file scope that MiraFit uses needs no review by Google.
4. Under [Clients](https://console.cloud.google.com/auth/clients), create one client of the type Android for each app you use:

| App | Package name | SHA-1 of the signature |
| --- | --- | --- |
| MiraFit | dev.mirafit.colorcheck | CE:A4:86:A5:EA:2B:47:FB:62:65:0C:F6:82:F5:1F:58:C0:D4:56:77 |
| MiraFit Debug | dev.mirafit.debug | 23:7A:75:1C:F8:1B:73:3A:A3:7A:CB:DB:7E:AE:3F:9B:8D:48:45:4A |

An app signed with another key needs the SHA-1 of that key. Nothing has to be put into the app, so an installed version works as soon as Google knows it. Don't embed a client secret in the APK.

In Settings → Backup, choose **Turn on automatic backups** and **Back up to Google Drive**, and approve access. Look for MiraFit .mfit files in My Drive and compare the time under Backup. If Google wants to be asked again later, **Try again** does so. **Settings → Mira requests → Sync with Google Sheets** is separate and starts only when you tap it. It sends readable meal tables to a private Sheet named MiraFit - Meal sync and reads the requests in its Inbox tab. Check each request before you add it, and sync again afterwards.

[Google Android authorization](https://developers.google.com/identity/authorization/android) · [Drive access](https://developers.google.com/workspace/drive/api/guides/api-specific-auth) · [Android signing](https://developer.android.com/studio/publish/app-signing)

## Watch and health

MiraFit reads Android's Health Connect. The app of the watch or scale must write its data there, directly or through another app. Check each kind of reading in Health Connect first. MiraFit needs no account of the watch.

- The heart in the Diary opens the Health Connect page. It shows access, the last sync, and the newest reading of each kind, and refreshes while it is open. **Sync now** reads the last 30 days again.
- **Connect and import** asks for all access at once and saves every missing day before today. Values that are already saved or typed stay.
- Weight is the average of a day. Steps, active energy, and total energy are separate sums, and the total already includes active energy. A reading that is missing during a refresh doesn't remove the earlier value.
- MiraFit reads only while it is open. The exception is the home screen widgets, which can read steps, sleep, burned calories, and weight about every half hour once READ_HEALTH_DATA_IN_BACKGROUND is allowed in the settings of a widget. What they last showed stays in a private file outside backups.

## Mira

Mira is an assistant in ChatGPT that prepares changes for the diary. It works through a private meal inbox, the hosted worker in `inbox/`, which offers a web page and an MCP endpoint at `/mcp` for the signed-in account. **Settings → Mira requests → Open the Mira inbox** leads to it.

1. Save the diary with **Settings → Backup → Export all data** and upload `mirafit.json` to the inbox. Mira reads this copy. It has no access to the phone. Sharing is optional.
2. Ask Mira for a change. The MCP tools put it into the inbox as a request. A correction or removal has to include the old entry, so a change in between is noticed. The phone refuses one without it.
3. On the phone, use **Open a request file** or **Paste a request**, check the details, and tap **Add to my diary**. A request that was already added is recognized by its ID and can't be added twice.
4. Upload a new export after adding a change, above all before a new recipe is used in another meal. Requests that were added disappear from the inbox.

A request is never proof of a saved meal. **Delete inbox data** on the web page removes the uploaded copy and all requests. Health readings and encrypted backups stay out of the inbox.

Without the inbox, run the local adapter: install `mcp/requirements.txt` in a Python environment and start `mcp/server.py` as an MCP stdio server with `MIRAFIT_EXPORT` set to the full path of an export. It returns requests to paste or save as a file and never writes to the phone. `integrations/chatgpt/SKILL.md` holds the instructions for the assistant and covers the inbox, the Google Sheet, and the local adapter.

To check changes, run `python mcp/test_server.py` and, with Node 24, `node inbox/check.mjs`. Both use made-up data. The repository holds no credentials for the hosted inbox. A change under `inbox/` reaches the page only after it is deployed there.

## Barcodes and Open Food Facts

[ML Kit barcode scanning](https://developers.google.com/ml-kit/vision/barcode-scanning/android) is bundled with the app and reads the pictures of [CameraX](https://developer.android.com/media/camera/camerax). It needs the camera permission. [Open Food Facts](https://openfoodfacts.github.io/openfoodfacts-server/api/) answers questions about a barcode without an account. It allows 15 a minute from one address and asks every app to name itself. MiraFit sends its name, without a contact or a version. Its data are under the Open Database License, which asks for its name and a link wherever they are shown. The page of a found product has both.

## Label recognition

[ML Kit text recognition for Android](https://developers.google.com/ml-kit/vision/text-recognition/v2/android) supplies the bundled Latin model. The photo of a label comes from the same [CameraX](https://developer.android.com/media/camera/camerax) camera that looks for barcodes, in the full size of the camera. `LabelReader.kt` reads all of it once. `LabelArea.kt` then finds the table by its words, and the reader cuts it out of the full photo, straightens it, and reads it again. The reading with more values that fit together counts. The [ML Kit document scanner](https://developers.google.com/ml-kit/vision/doc-scanner/android) is the other way, and the one for the front of a package. It takes the photo with a camera of its own and hands back a cropped, straightened picture. Google Play services downloads the scanner on first use, it runs on the phone, and it needs no camera permission. `Label.kt` falls back to the camera app without it. Android opens the camera app only if MiraFit may use the camera, since MiraFit now has that permission in its manifest. `LabelText.kt` straightens the recognized lines into rows, repairs common misreadings, reads the serving amount and nutrients for each column, and compares them with the calories.
