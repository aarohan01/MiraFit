# MiraFit

MiraFit is a personal, offline-first Android diary for food, recipes, nutrition, and health readings. It is written in Kotlin with Jetpack Compose and stores its local data using Room.

## Open and run

Install Android Studio with JDK 17 or newer and Android SDK 35. Open this directory as the Android Studio project and let Gradle sync. Run the **debug** variant on an Android 14+ emulator. Debug installs as **MiraFit Debug** (`dev.mirafit.debug`) alongside the standard MiraFit app and has its own diary.

From this directory on Windows:

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug
```

On macOS or Linux:

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Android Studio sets the SDK directory when it opens the project. From a terminal outside Android Studio, set `ANDROID_HOME` to your Android SDK or put its path in a local `local.properties`.

## Where to edit

| To change | Start here |
| --- | --- |
| Diary, meal list, and daily summary | [Dashboard.kt](app/src/main/java/dev/mirafit/Dashboard.kt) |
| Reports, weight, and date ranges | [Reports.kt](app/src/main/java/dev/mirafit/Reports.kt), [ReportChart.kt](app/src/main/java/dev/mirafit/ReportChart.kt) |
| Kitchen and recipe editing | [Recipes.kt](app/src/main/java/dev/mirafit/Recipes.kt), [RecipeEditor.kt](app/src/main/java/dev/mirafit/RecipeEditor.kt) |
| Portions, unit conversion, and wheels | [Portions.kt](app/src/main/java/dev/mirafit/Portions.kt) |
| Health permissions, Diary tiles, and import | [HealthConnection.kt](app/src/main/java/dev/mirafit/HealthConnection.kt), [DiaryHealth.kt](app/src/main/java/dev/mirafit/DiaryHealth.kt), [Health.kt](app/src/main/java/dev/mirafit/Health.kt) |
| Saved data, validation, and migration | [Model.kt](app/src/main/java/dev/mirafit/Model.kt), [Storage.kt](app/src/main/java/dev/mirafit/Storage.kt) |
| Themes and Settings | [Colors.kt](app/src/main/java/dev/mirafit/Colors.kt), [Settings.kt](app/src/main/java/dev/mirafit/Settings.kt) |
| Tests | [Android tests](app/src/test/java/dev/mirafit), [Testing guide](docs/TESTING.md) |

## Project docs

- [Plan](PLAN.md) records priorities, design choices, release status, and phone checks.
- [Architecture](docs/ARCHITECTURE.md) describes how data and screens fit together.
- [Build and release](docs/BUILD-AND-RELEASE.md) covers Git, APK variants, signing, and upgrades.
- [User guide](docs/USER-GUIDE.md) covers recipes, portions, search, and label scanning.
- [Integrations](docs/INTEGRATIONS.md) covers Health Connect, backups, and Mira.
- [Changelog](CHANGELOG.md) records changes by release.

MiraFit 0.6.14 logs recipes in grams, converts weights and volumes by itself, lets you choose an icon or photo for every food, moves an open Diary to the new day at midnight, keeps a copy of the diary before a backup replaces it, and tidies Reports and Health. Its signed APK is built from `main` on Rohan's PC. The signed releases before it are 0.6.13 and 0.6.12, also on Rohan's PC, and before that 0.6.11. Extract [MiraFit-0.6.11.zip](https://chatgpt.com/library?file_id=libfile_312c7a6300548191a9df989c8e52d0ab&account_id=personal) and open the signed APK to update the standard MiraFit installation. See the [project roadmap](https://chatgpt.com/library?file_id=libfile_8cde51cf9bbc81919c92bc17e154c262&account_id=personal) for previous releases and design decisions.
