# MiraFit changelog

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
