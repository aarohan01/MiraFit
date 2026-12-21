# MiraFit

MiraFit is a personal, offline-first Android diary for food, recipes, nutrition, and health readings. It is written in Kotlin with Jetpack Compose and stores its local data using Room.

## Open and run

Install Android Studio with JDK 17 or newer and Android SDK 35. Open this directory as the Android Studio project and let Gradle sync. Run the **debug** variant on an Android 14+ emulator. The emulator is a good first target because a locally generated debug key may differ from the key on an existing MiraFit installation.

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

MiraFit 0.6.5 adds graphical Reports, weight entry and configurable Diary health tiles. Extract [MiraFit-0.6.5.zip](https://chatgpt.com/library?file_id=libfile_eb096be3e81081918a39410d603de5f1&account_id=personal), then open the signed APK inside to update the standard installation. The first Git baseline was MiraFit 0.6.4. The [0.6.4 release ZIP](https://chatgpt.com/library?file_id=libfile_f1ab2927cf048191b38fdc507b323ab4&account_id=personal) includes the signed in-place upgrade. The previous [project roadmap](https://chatgpt.com/library?file_id=libfile_8cde51cf9bbc81919c92bc17e154c262&account_id=personal) contains release history and earlier design decisions.
