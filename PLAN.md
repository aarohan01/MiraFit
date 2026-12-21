# MiraFit project plan

## 0.6.11 Reports and sleep

[MiraFit-0.6.11.zip](https://chatgpt.com/library?file_id=libfile_312c7a6300548191a9df989c8e52d0ab&account_id=personal) contains the signed in-place update. All 104 Android tests passed. Lint reported 0 errors and 25 warnings. The package and signing certificate match 0.6.10.

The signed in-place update adds the Trends view, three-month and year ranges, a simpler date picker, and direct navigation from the Diary Activity card. Repeat-all is inside Quick add. Recipe actions and entry editing are streamlined.

Preview APKs are for visual review. Verify behavior and integrations with the relevant app build and source data. A live Zepp sleep transfer still needs verification on the Galaxy.

## 0.6.10 Diary actions, health history, and Year reports

[MiraFit-0.6.10.zip](https://chatgpt.com/library?file_id=libfile_15991bc1d1d0819187031299be31a201&account_id=personal) contains the signed in-place update. All 101 Android tests passed. Lint reported 0 errors and 25 warnings. The APK matches the 0.6.9 package and certificate.

- Shorten the Activity burn bar, remove the top Health button, and keep Health Connect accessible from the Activity panel and Settings.
- Add the food-row menu with Edit, Delete, Move to, and Copy to. Transfers preserve the logged nutrition snapshot and use the selected date and meal. Routine logging has no Undo prompt. Restyle portion and add or selected controls in the food picker.
- Add a calendar Year range across reports, with accurate metric names and date navigation by one year.
- Import available history in day batches, using Android’s optional history grant. Review new coverage before saving. Existing saved data stays intact, and unsupported or unavailable readings remain missing.

## 0.6.9 Diary placement, swipe limit, and Undo

[MiraFit-0.6.9.zip](https://chatgpt.com/library?file_id=libfile_f73de4e5229881919bdb34884d82bba0&account_id=personal) contains the signed in-place update. All 99 Android tests passed. Lint reported 0 errors and 25 warnings. The APK matches the 0.6.8 package and certificate.

- Align the Activity burn bar with Total burned in the two-row layout and with the left edge of the readings in Compact row.
- Stop forward swipes at Today. A backward swipe from a future date chosen through the calendar returns to Today.
- Show Undo briefly after meal, food, recipe, or health-data changes. Routine preferences stay quiet, and leaving the screen dismisses the action.

## 0.6.8 Diary follow-up

[MiraFit-0.6.8.zip](https://chatgpt.com/library?file_id=libfile_b5d62a12c2508191a9101b73d8497d65&account_id=personal) contains the signed in-place update. All 99 Android tests passed. Lint reported 0 errors and 25 warnings. The APK matches the 0.6.7 package and certificate.

- Fix the narrow OLED Activity header and align the metric values. Keep the burn bar visible with total-only and missing-data states. Use both readings when active can fit within total and label a split from mixed sources as estimated.
- Swipe right for the previous date and left for the next. Animate the incoming date under the normal motion preference, fade under Reduced, and honor Off. Save Diary display preferences without adding an Undo action.
- Request the sleep permission from Diary, distinguish missing sessions from access or read problems, and include sleep in the explicit Health Connect import. A user can record sleep manually on the selected date. Verify actual sleep sessions on Rohan’s Galaxy.

## 0.6.7 Diary

[MiraFit-0.6.7.zip](https://chatgpt.com/library?file_id=libfile_b0c9ce8914f88191971530b11e0fedb9&account_id=personal) contains the signed in-place update. All 97 Android tests passed. Lint reported 0 errors and 25 warnings. The APK matches the 0.6.6 package and certificate.

- Activity shows total burned, steps, active calories, and sleep. Settings offers Off, a two-row grid, and a centered compact row. Compare displayed readings and sources with Health Connect on the Galaxy.
- When active and total readings can be paired, a short bar uses orange for active, blue for passive, and gray for the time left today. For older dates, the bar shows the recorded split.
- The calendar button remains visible when the week strip is hidden. Swiping left goes back a day and swiping right goes forward. Use the entry's trash button to delete.
- Report averages include past days with logged meals by default. Exclude or re-include a partial day from the Nutrition report. Unlogged days, today, and future dates stay out of averages. Earlier log entries and manual completion markers are kept.

## 0.6.6 data safety

[MiraFit-0.6.6.zip](https://chatgpt.com/library?file_id=libfile_eb563fb0cdfc8191b3017d4b3d27d12b&account_id=personal) contains the signed update for the standard installation. All 94 Android tests passed. Lint reported 0 errors and 25 warnings. The APK has the same package ID and certificate as 0.6.5.

- Retain the package and certificate used by MiraFit 4. Install the debug build as MiraFit Debug with separate data.
- Require the existing certificate for standard updates. Keep a durable owner-controlled copy of the existing keystore and credentials. That copy still needs verification.
- Show recovery options when the diary fails to open. Preview a verified backup and preserve the previous readable snapshot before replacing it. Use a small floating-point tolerance for saved nutrition checks.
- Verify backup and restore with synthetic data. The Galaxy's automatic off-phone backup and a clean-device restore of that backup remain open checks. See [testing](docs/TESTING.md).
- Keep the sync mechanisms until their live use is verified. Defer navigation refactors and storage changes.

## Released baseline

MiraFit 0.6.4 is the initial Git source baseline, tagged `v0.6.4` locally. The release passed 83 Android tests, and its signing certificate matched 0.6.3. On-device upgrade, SwiftKey, and live Health Connect behavior still need Galaxy S24 Ultra verification. See the [historical roadmap](https://chatgpt.com/library?file_id=libfile_8cde51cf9bbc81919c92bc17e154c262&account_id=personal) for the full evidence and earlier releases.

## 0.6.5 Reports and Diary health

[MiraFit-0.6.5.zip](https://chatgpt.com/library?file_id=libfile_eb096be3e81081918a39410d603de5f1&account_id=personal) contains the signed APK for the standard installation.

| Area | Delivered behavior | Galaxy acceptance |
| --- | --- | --- |
| Recipe editor | Make the recipe name the dominant title and Ingredients a section heading. Keep active search at the top and results immediately beneath it. Keep one scanner entry point. | Check empty search, adding an ingredient, Done and Back, and draft preservation on SwiftKey. |
| Diary | Put Steps, Sleep, Workout calories and Total burned beneath nutrition and above meals. Add Settings choices for Off, 2×2, and Compact row. Use 2×2 by default. Wrap the compact row at narrow widths or larger text. | Switch each way and relaunch. Match the selected date. Tap for the source and reading date. Label today's burn as in progress. Show missing readings distinctly from zero. |
| Reports | Use graph-first Nutrition, Weight, and Activity views. Draw daily calorie bars with the target line, protein and macro trends, and intake versus total burn on comparable days. Add weight readings plus a labeled rolling trend, and charts for steps, sleep, workout calories and total burn. Retain date navigation and meal breakdowns. | Test date filters, chart selection, long ranges, missing days, large fonts, and both a light and a dark theme. Keep incomplete food logs visible while excluding them from complete-day averages. |
| Weight | Add manual weight entry and editing from Reports. Reuse existing Health Connect weight and local readings. | Review the selected date, preserve earlier readings and the other values on a day, and avoid duplicate weigh-ins when changing a manually entered value. |
| Health sources | Show source and date for each available metric. Compare a complete day across Health Connect, Zepp and Fit. Check current sleep and workout-specific energy separately. Attribute overnight sleep to wake date. | Revoke one permission, compare the same day twice, and confirm unavailable workout energy stays unavailable. |

Report references are [Cronometer's Nutrition Report](https://support.cronometer.com/hc/en-us/articles/360018569691-Nutrition-Report), [MacroFactor's Weight Trend](https://help.macrofactorapp.com/en/articles/21-weight-trend), and [Health Connect's source priority guide](https://support.google.com/android/answer/12990553). MiraFit will use its own layout and clearly label observed values, estimates and data gaps.

## 0.6.5 method and source notes

- Nutrition charts show individual logged days, with partial logs identified in the reading detail. Period averages use only days marked complete. Comparison uses past complete food days with a total-burn reading. Goal lines show your current targets.
- Weight charts show recorded daily weight and a trailing seven-day average where two or more measurements exist in that window. The average uses only real readings. Reports can add or edit one manual weight per date. A manual weight takes precedence in Reports for the same day and leaves other metrics intact.
- Steps and total energy use Health Connect aggregation. Sleep uses the day the session ended and deduplicates overlapping copies. Workout calories require same-source active-energy intervals covering the workout. The app labels this a session estimate and leaves gaps without adequate data. Health Connect reads for the charts take place on the device.
- The Diary summary defaults to 2×2. Settings also offers Off and Compact row. The compact row wraps when the available width or font size makes four columns crowded.
- 89 Android tests passed across 16 suites, with no skips. Lint reported 0 errors, 25 warnings. Standard and unsigned APKs built and passed alignment checks. The standard APK matches the 0.6.4 signing certificate and package ID. Galaxy upgrade, SwiftKey and live Health Connect remain device checks.

## Later

- Explore a suggested calorie target based on goal weight and weight trend. Show the reason, request approval before applying a change, and preserve prior daily targets.
- Finish the Mira request round trip and review recipe editing through Mira.
- Expand food coverage and improve search relevance against examples from the real diary.

For each release, add the version, Git commit, test results, signing verification and any outstanding phone checks. Keep feature ideas here until their behavior has been verified.
