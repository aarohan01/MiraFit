# MiraFit changelog

## 0.6.11

- Open Reports on four charts for total and active calories burned, steps, weight, and sleep. Keep Nutrition separate and add three-month and calendar-year ranges.
- Move Custom range into report options and give it separate From and To fields. Put the weight chart above the latest reading.
- Open Trends from the Diary Activity heading. Keep Quick add at the right and put repeat-all inside it.
- Show a rolling Diary calendar, streamline entry editing, and add Edit, Copy, and Delete to recipe menus.
- Read overnight sleep sessions by wake date, count overlapping stages once, and show sleep permissions, sources, and refresh status.

## 0.6.10

- Shortened the Activity bar and moved Health Connect access to Activity and Settings.
- Added a food-row menu for Edit, Delete, Move to, and Copy to in Diary. Routine food logging stays quiet. Delete, move, and copy offer a brief Undo.
- Simplified quantity selectors and add and selected states in the food picker.
- Added a calendar Year view for Nutrition, Weight, and Activity, and corrected the Activity chart labels to match their readings.
- Added an all-history Health Connect import with an on-device preview and optional permission for older readings. Existing saved readings are kept.

## 0.6.9

- Placed the Activity burn bar under Total burned in the two-row layout. In Compact row, the bar starts beneath the readings with its caption beside it.
- Stopped forward Diary swipes at Today.
- Moved Undo from the header to a short notification for data changes on the screen where they happen.

## 0.6.8

- Kept the Activity title on one line and aligned the readings in both layouts.
- Kept the burn track visible. Compatible values show the active and passive split even across different source labels, with an estimate label when sources differ. Total-only readings show the total in blue.
- Swiping right goes back a day and swiping left goes forward. Date changes animate according to the App motion setting.
- Diary display settings save without creating an Undo action for them.
- Added direct sleep permission and retry controls and a manual sleep entry. Health Connect imports include sleep when available.

## 0.6.7

- Refined the two-row Diary Activity panel and centered the four values in Compact row. Show steps, sleep, active calories and total burned.
- Added a short active and passive burn bar with the remaining part of the day in gray when the required readings are available.
- Added day swipes and a setting to hide the week strip. The calendar button still opens the date picker. Use the trash button to remove meal entries.
- Report averages include past days with logged meals automatically. Exclude a partial day under Reports without deleting its entries.

## 0.6.6

- Android Studio's debug build now installs separately as MiraFit Debug. The standard MiraFit 4 app keeps its existing package and signing certificate.
- The personal build checks the configured signing certificate before packaging.
- A diary that fails to open shows recovery options. Restore verifies the backup and archives the existing snapshot before replacement when the database can be read.
- Diary validation accepts rounding differences at floating-point precision while still detecting inconsistent nutrition.

## 0.6.5

- Added graphical Nutrition, Weight and Activity reports, manual weigh-ins and configurable Diary activity summaries.
- Made the recipe name the primary heading during ingredient search.

## 0.6.4

- Standardized control shapes, added a reachable recipe search and supported direct USDA food selection.
- Added scrolling amount and unit controls and more detail on the Health Connect screen.
