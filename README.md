# MiraFit

MiraFit is a personal, offline-first Android diary for food, recipes, nutrition, and health readings. It is written in Kotlin with Jetpack Compose and stores its data on the phone using Room. There is no account and no server of its own.

- **Diary** with meals, a week strip, and the steps, sleep, and burned calories of the day.
- **Kitchen** for ingredients with several units, recipes inside recipes, 7,793 USDA foods and 221 Indian dishes offline, and one scanner for barcodes and nutrition labels.
- **Goals** for calories, macros, steps, sleep, and weight. The calorie goal is a fixed number, or goes by the weight you want: what you burn minus a deficit.
- **Reports** for health, nutrition, and the way to the target weight.
- **Eight widgets** for the home screen.
- **Encrypted backups** to a folder or Google Drive, with copies on the phone and Trash for 30 days.
- **Health Connect** for readings from a watch or scale, and an optional inbox where an assistant can suggest meals.

## Open and run

Install Android Studio with JDK 17 and Android SDK 35. Open this directory as the Android Studio project and let Gradle sync. Run the **debug** variant on an Android 14+ emulator. Debug installs as **MiraFit Debug** (`dev.mirafit.debug`) alongside the standard MiraFit app and has its own diary.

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
| Pages, Back, Undo, and saving changes | [Tracker.kt](app/src/main/java/dev/mirafit/Tracker.kt), [TrackerPages.kt](app/src/main/java/dev/mirafit/TrackerPages.kt), [AppPlace.kt](app/src/main/java/dev/mirafit/AppPlace.kt), [DiaryKeeper.kt](app/src/main/java/dev/mirafit/DiaryKeeper.kt) |
| Diary, meal list, and daily summary | [Dashboard.kt](app/src/main/java/dev/mirafit/Dashboard.kt), [DiaryPages.kt](app/src/main/java/dev/mirafit/DiaryPages.kt), [Style.kt](app/src/main/java/dev/mirafit/Style.kt) |
| Reports and their graphs | [Reports.kt](app/src/main/java/dev/mirafit/Reports.kt), [ReportChart.kt](app/src/main/java/dev/mirafit/ReportChart.kt), [NutritionReport.kt](app/src/main/java/dev/mirafit/NutritionReport.kt) |
| Kitchen, recipes, and ingredients | [Recipes.kt](app/src/main/java/dev/mirafit/Recipes.kt), [RecipeEditor.kt](app/src/main/java/dev/mirafit/RecipeEditor.kt), [RecipeDrafts.kt](app/src/main/java/dev/mirafit/RecipeDrafts.kt), [Kitchen.kt](app/src/main/java/dev/mirafit/Kitchen.kt) |
| Food search | [Search.kt](app/src/main/java/dev/mirafit/Search.kt), [Ingredient.kt](app/src/main/java/dev/mirafit/Ingredient.kt), [Dishes.kt](app/src/main/java/dev/mirafit/Dishes.kt), [Picker.kt](app/src/main/java/dev/mirafit/Picker.kt) |
| Portions, units, and wheels | [Portions.kt](app/src/main/java/dev/mirafit/Portions.kt), [ServingUnits.kt](app/src/main/java/dev/mirafit/ServingUnits.kt), [UnitEditor.kt](app/src/main/java/dev/mirafit/UnitEditor.kt) |
| Package scanner and barcodes | [ScanPage.kt](app/src/main/java/dev/mirafit/ScanPage.kt), [PackageCamera.kt](app/src/main/java/dev/mirafit/PackageCamera.kt), [Barcode.kt](app/src/main/java/dev/mirafit/Barcode.kt), [Products.kt](app/src/main/java/dev/mirafit/Products.kt) |
| Label scanner | [Label.kt](app/src/main/java/dev/mirafit/Label.kt), [LabelText.kt](app/src/main/java/dev/mirafit/LabelText.kt) |
| Health permissions, Diary tiles, and import | [HealthConnection.kt](app/src/main/java/dev/mirafit/HealthConnection.kt), [DiaryHealth.kt](app/src/main/java/dev/mirafit/DiaryHealth.kt), [Health.kt](app/src/main/java/dev/mirafit/Health.kt) |
| Saved data and validation | [Model.kt](app/src/main/java/dev/mirafit/Model.kt), [Storage.kt](app/src/main/java/dev/mirafit/Storage.kt), [DiaryRepair.kt](app/src/main/java/dev/mirafit/DiaryRepair.kt) |
| Backups, copies, and Trash | [Backup.kt](app/src/main/java/dev/mirafit/Backup.kt), [Auto.kt](app/src/main/java/dev/mirafit/Auto.kt), [BackupPage.kt](app/src/main/java/dev/mirafit/BackupPage.kt), [DiaryCopies.kt](app/src/main/java/dev/mirafit/DiaryCopies.kt), [Trash.kt](app/src/main/java/dev/mirafit/Trash.kt) |
| Goals, days met, and the way to the target weight | [GoalPlan.kt](app/src/main/java/dev/mirafit/GoalPlan.kt), [Goals.kt](app/src/main/java/dev/mirafit/Goals.kt), [Progress.kt](app/src/main/java/dev/mirafit/Progress.kt), [WeightPath.kt](app/src/main/java/dev/mirafit/WeightPath.kt), [PlanCheck.kt](app/src/main/java/dev/mirafit/PlanCheck.kt) |
| Home screen widgets | [WidgetFacts.kt](app/src/main/java/dev/mirafit/WidgetFacts.kt), [WidgetLayouts.kt](app/src/main/java/dev/mirafit/WidgetLayouts.kt), [Widgets.kt](app/src/main/java/dev/mirafit/Widgets.kt) |
| Shared buttons, rows, cards, and signs | [Parts.kt](app/src/main/java/dev/mirafit/Parts.kt), [Controls.kt](app/src/main/java/dev/mirafit/Controls.kt), [Pieces.kt](app/src/main/java/dev/mirafit/Pieces.kt), [Design parts](docs/DESIGN.md) |
| Themes, corners, and Settings | [Colors.kt](app/src/main/java/dev/mirafit/Colors.kt), [Corners.kt](app/src/main/java/dev/mirafit/Corners.kt), [Settings.kt](app/src/main/java/dev/mirafit/Settings.kt), [SettingsParts.kt](app/src/main/java/dev/mirafit/SettingsParts.kt), [SettingsSearch.kt](app/src/main/java/dev/mirafit/SettingsSearch.kt) |
| Mira requests and the private Sheet | [Mira.kt](app/src/main/java/dev/mirafit/Mira.kt), [Requests.kt](app/src/main/java/dev/mirafit/Requests.kt) |
| Tests | [Android tests](app/src/test/java/dev/mirafit), [Testing guide](docs/TESTING.md) |

## Project docs

- [Plan](PLAN.md) records priorities, design choices, release status, and phone checks.
- [Architecture](docs/ARCHITECTURE.md) describes how data and screens fit together.
- [Design parts](docs/DESIGN.md) lists the shared parts of the look and when to use which. Read it before changing a screen.
- [Build and release](docs/BUILD-AND-RELEASE.md) covers Git, APK variants, signing, and upgrades.
- [User guide](docs/USER-GUIDE.md) explains every page of the app.
- [Testing](docs/TESTING.md) lists the checks on a phone and what the automated tests cover.
- [Integrations](docs/INTEGRATIONS.md) covers Health Connect, backups, and Mira.
- [Changelog](CHANGELOG.md) records changes by release.
- [Design review](docs/UI-REVIEW.md) of 0.6.2 to 0.6.4 is kept as history.

## Current version

`main` holds MiraFit 0.7.16, in which a calorie goal by weight goes by MiraFit's own count of the burned calories by itself. 0.7.15 began to work out the active calories of all the steps for which your watch shares none. 0.7.14 no longer counted a walk twice when you choose the order of apps for steps. 0.7.13 began to count your burned calories itself, from your own details and the records of your watch, and to open without a jerk. 0.7.12 added the cups, pieces, and servings that the USDA weighed, kept several unfinished recipes and ingredients, and selected several foods with a long press. 0.7.11 began to work out resting calories by a formula of your choice, to show its own count of the burned calories beside Health Connect's, and to let you say which app a reading comes from. 0.7.10 began to scan a nutrition label with one camera, also when the table is only part of the picture. 0.7.9 began to let you delete the meals you added. 0.7.8 began to find every setting with a search, by word and by meaning. 0.7.7 began to show every ingredient for the same amounts, such as 100 g or 1 cup. 0.7.6 began to show every unit of a scanned label before it is saved, and set the brand apart from the name. 0.7.5 began to keep everything a nutrition label says, to find a food by other names, and to let you change an ingredient from inside a recipe. 0.7.4 showed when something you typed is saved, brought seven text sizes, and a ring as its icon. 0.7.3 brought a color for every meal, vibration that means the same everywhere, and the page before in view while you swipe back. In 0.7.2, everything that moves began to follow the same rules. 0.7.1 made every theme clearer and added six new ones, two of them in the colors of the wallpaper. 0.7.0 fixed what a full review of 0.6.18 found. The [changelog](CHANGELOG.md) has the details. Signed APKs are built from `main` with the owner's key and aren't published in this repository.

## License

Copyright © 2026 aarohan01. All rights reserved. You can read the code here, but not use, copy, change, or share it without written permission. See [LICENSE](LICENSE). The font, the icons, the food data, and the Windows signing tool come from others and keep their own terms, which are listed there.
