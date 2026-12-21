# MiraFit project plan

## Released baseline

MiraFit 0.6.4 is the initial Git source baseline, tagged `v0.6.4` locally. The release passed 83 Android tests, and its signing certificate matched 0.6.3. On-device upgrade, SwiftKey, and live Health Connect behavior still need Galaxy S24 Ultra verification. See the [historical roadmap](https://chatgpt.com/library?file_id=libfile_8cde51cf9bbc81919c92bc17e154c262&account_id=personal) for the full evidence and earlier releases.

## 0.6.5 Reports and Diary health

The signed [MiraFit-0.6.5.apk](https://chatgpt.com/library?file_id=libfile_f3890b63156c81919a2e3f54ce5391e5&account_id=personal) is available for the standard installation.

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
- Verify backups, clean-device restore, and signing continuity outside this workspace.
- Expand food coverage and improve search relevance against examples from the real diary.

For each release, add the version, Git commit, test results, signing verification and any outstanding phone checks. Keep feature ideas here until their behavior has been verified.
