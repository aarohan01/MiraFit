# Architecture

## Android app

`MainActivity.kt` owns screen navigation and the current Diary state. Compose screens pass changes back to that state owner. `Storage.kt` uses Room to store a versioned snapshot of the diary. `Model.kt` defines foods, portions, diary entries and health readings, validates references, and preserves nutrient snapshots when meals are logged.

The USDA foods in `app/src/main/assets/usda.tsv` and the Indian dishes in `dishes.tsv` work offline. `catalog.py` and `dishes.py` make them from the downloads of their sources. Never type a value into them. `Dishes.kt` reads the dishes, with the portions of their table and other words that find them. `Ingredient.kt` handles lookup and matching. `Search.kt` groups personal and catalog foods. A catalog food used in a recipe or log keeps its stable reference and nutrition. Explicitly saving a catalog food adds it to the Kitchen list. `Portions.kt` owns unit conversion, and `RecipeEditor.kt` keeps drafts and stages added ingredients. `Pictures.kt` holds the built-in icons and the small food photos, which are private files named by the food's `icon`. `ServingUnits.kt` holds the units of an ingredient with their nutrition, without any screen. `ServingForms` keeps what is typed for each unit, which ones are saved, and which numbers are worked out from the first. `UnitEditor.kt` draws them as a list where the open unit is filled in, and `FoodEditor` in `Kitchen.kt` is the page around it. `Trash.kt` keeps deleted entries and foods for 30 days in `Diary.trash`, so they are part of every backup. A deleted food stays in `Diary.foods` marked as deleted, because meals and recipes still refer to it. `LaterDays.kt` lists foods on days after today, which can no longer be logged. `Controls.kt` holds the shared buttons, page header, side icons, and form field, so every screen lines up and handles the keyboard the same way.

`ScanPage.kt` is the page behind every scan button. `PackageCamera.kt` shows the camera and reads each picture on the phone, and `PackageWatch` in it decides between a barcode and a label. `Barcode.kt` checks a number and writes it the same way however it was read. `Food.barcode` ties an ingredient to it. `Products.kt` asks Open Food Facts about a number that no ingredient has and reads the answer. Values that aren't listed stay unknown, and a product whose numbers can't be right is not offered. Nothing but the number and the name MiraFit is sent. A label goes on to `Label.kt`.

`Dashboard.kt` renders a day's Diary. `DiaryPages.kt` holds the days as sliding pages and the week strip. `Reports.kt` summarizes dates, nutrients and logged meals and feeds the Compose charts in `ReportChart.kt`. `NutritionReport.kt` holds the cards above the Nutrition charts. The card with the day's intake is `Overview` in `Style.kt`, which gets the diary with the goals of that day. `DiaryHealth.kt` shows the selected day's readings in Activity. `HealthConnection.kt` checks what Health Connect makes available, and `HealthPages.kt` keeps the readings for the Diary and Reports by metric and month in a private file outside backups. `HealthSetup.kt` asks for all access and imports history in one press, and `Health.kt` holds the form for manual entries. Total energy already includes active energy. Aggregate each source through Health Connect.

`GoalPlan.kt` works out the goals without any screen. `Diary.plans` lists the plans, each with the day it starts, so a change never touches earlier days. `GoalDays.on(day)` is the one place that gives the goals of a day: calories typed by hand, or rest for the whole day plus the activity so far minus the deficit. Rest and a usual day are averages of the 14 days before. A plan with typed calories keeps its deficit, and `Diary.weightGoal` stays too, so switching between Fixed and By weight loses nothing. Screens and widgets ask `Diary.activeWeightGoal`, which is empty while the calories are typed. `Goals.kt` holds the pages Goals and Weight goal, and `Progress.kt` the question about a correction and the calendar of days met. `WeightPath.kt` draws the weight against the plan from the start to the target. `GoalPlan.kg` is the weight a plan was worked out from, and a new part of the path begins there. `PlanCheck.kt` looks once a week whether the weight is off the plan. `Diary.planCheck` holds all rules without any screen, `AdjustPlan` applies the result when that was chosen, and `planChange` keeps what held before, for Undo. `Fasting.kt` holds the days recorded as fasted. They count as 0 kcal eaten through `Diary.fastedDays()`, which leaves out days with food.

The home screen widgets are drawn as pictures, because a home screen can't load the app's font. `WidgetFacts.kt` works out what they show, with the same functions as the Diary and Reports. `WidgetLayouts.kt` lists the layouts of each widget from the one that shows the most to the smallest, and `drawWidget` takes the first that fits. `WidgetPieces.kt` holds the parts they are made of. Themes come from `palettes`, corners from `savedCorners` in `Corners.kt`, and goal colors from `intakeShade`, so the widgets follow every change made there. Call `Widgets.changed` wherever something they show is saved. `WidgetViews.kt` puts a picture and its places to press into the views that Android hands to the home screen. `Widgets.kt` holds what Android calls, the taps, and the times at which they are drawn again: at the next meal or at midnight, when the last readings are an hour old, and every half hour where Health Connect may be read in the background. An alarm stands in for that work, because Android puts it off while the phone saves battery. The names of its receivers must stay, or widgets in use disappear.

`DiaryStore` in `Storage.kt` is the only way to read and save the diary. It counts the changes made by widgets, so an open app reads the diary again before it saves its own. A damaged database is never replaced by an empty one. `DiaryRepair.kt` opens a diary with broken parts and finds the parts of a backup that this version doesn't know, by comparing the file with what Gson understands of it. New fields of `Diary` need no registration in either, as long as they are optional. `DiaryCopies.kt` keeps the second copy, the replaced diaries, and the one from before a repair in the private files of the app.

## Data flow

```mermaid
flowchart TD
    Food["Local foods, USDA catalog, and dishes"] --> Recipe["Recipe and portion calculations"]
    Lookup["Open Food Facts, by barcode"] --> Food
    Recipe --> Diary["Saved diary entries"]
    Connect["Health Connect and manual readings"] --> Health["Local health history"]
    Diary --> Reports["Diary and Reports"]
    Health --> Reports
    Diary --> Backup["Meal backups and optional Mira exchange"]
```

Health history stays on the device, except in the encrypted backups and health files that the user saves or turns on. Meal exports supply the optional Mira exchange. Whatever newly reads, keeps, or sends data also belongs on the Privacy page (`Privacy.kt`). Use synthetic fixtures in tests and keep actual diary snapshots and account credentials outside Git.

## Integration source

| Directory | Responsibility |
| --- | --- |
| `mcp/` | Local testable meal exchange adapter |
| `inbox/` | Hosted worker for the optional private meal inbox |
| `integrations/chatgpt/` | Instructions for sending and reviewing Mira requests |
| `tools/windows/` | Optional personal APK signer for the existing separately signed installation |
