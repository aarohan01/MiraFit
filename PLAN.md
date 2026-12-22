# MiraFit project plan

## Active roadmap

This file is the shared roadmap for MiraFit. Update it alongside the work so another session can resume from GitHub. Use the latest code and dated decisions where earlier release notes describe older behavior. The [original Tracker-Plan.md](https://chatgpt.com/library?file_id=libfile_8cde51cf9bbc81919c92bc17e154c262&account_id=personal) remains available in ChatGPT Library for the detailed design, test history, and preview evidence.

### Baseline when this roadmap moved to GitHub

- Source on `main` is **version 0.6.12**, version code 20. Its signed Personal APK is built and verified, see the update log. Installation on the phone isn't confirmed yet.
- The signed app before it is **MiraFit 0.6.11**, version code 19 and package `dev.mirafit.colorcheck`. Release source is [355da4a](https://github.com/aarohan01/MiraFit/commit/355da4a47cb1c3006b086be3c69e55b8654d403b). See the release notes below for the ZIP, 104 passing Android tests, lint results, and signing verification.
- Treat release delivery, automated verification, installation, and live integration results as separate milestones. Confirmation of the 0.6.12 upgrade and Zepp sleep sync on the owner's Galaxy S24 Ultra is pending.

### Approved product decisions

- **Diary and navigation.** Keep the compact visual style, existing themes, intake colors, filled selected-tab icon with short underline, and accessible Back and motion controls. Use flat pages for full-height flows and support narrow widths, large text, and SwiftKey. Keep the independent date button available when the week strip is hidden. The current gestures are swipe right for the previous day and left for the next day, capped at Today. Keep the selected date consistent.
- **Activity.** Keep Off, 2×2, and centered Compact row layouts with Steps, Sleep, Active calories, and Total burned. Keep the compact row free of vertical dividers. Tap Activity to open Trends and keep a distinct Health Connect entry point. The short burn track uses orange for active, blue for the remaining part of measured total when a split is valid, and gray for today's remaining time. Use clear fallbacks for total-only and missing readings. Keep weight in Reports.
- **Diary actions.** Quick add stays at the right with repeat-all inside it. Entry menus offer Edit, Move to, Copy to, and Delete. Moving and copying preserve the entry's portion and nutrition snapshot. Use brief contextual Undo for eligible mutations. Routine logging and display changes stay quiet. Past logged days are included in Nutrition averages with a per-day exclusion for partial logs. The center plus changes its action according to the current tab.
- **Food search and scanning.** Reuse search across Diary, Kitchen, and recipes. Prioritize saved foods, exact brands and descriptors, and first-character prefix matches. Extend with the offline USDA catalog, keep stable catalog IDs, and distinguish using a food from explicitly adding it to Kitchen. Use accurate artwork or a neutral fallback. Preserve Title Case food names, brand, and preparation descriptors. Keep scan review editable, save a confirmed ingredient independently from its recipe draft, and retain known nutrient fields and corrections during rescans.
- **Portions and recipes.** Keep amount and unit independently scrollable. Offer grams, milliliters, counts, and sizes where reliable conversions exist. Equivalent units preserve nutrition. Keep raw and cooked references distinct, and distinguish estimated from measured yields. Default a recipe to one serving, with optional finished weight and further servings. Add results directly and edit portions inline. Start search within reach, pin it above results while typing, and retain the draft through Back or Done. An empty recipe search shows the added ingredients. Support nested recipes with cycle checks, propagate edits to future recipe use, and preserve past diary snapshots. Kitchen Copy creates a new draft with the suffix “copy”. Batch and pack tracking remain outside the recipe flow.
- **Reports.** Trends opens with steps, total and active calories burned, weight, and sleep. Total is the normal calorie view and Active shows only active calories. Sliding along a chart reads its values with a light vibration. Actual and Average buttons cover every chart. Both start on, and the last one stays on. The touched day and the average stand side by side above the chart, and Year has one letter under every month. Week and Month show one average, and 3 mo and Year show a 7-day line. Averages leave out today and excluded food days, except that sleep counts today. Each chart shows the change of its average from the same days one period earlier. The period and dates stay in view while scrolling. Nutrition stays separate. Periods are rolling by default and end today: 7, 30, and 90 days, and 12 months. Settings → Report dates switches to calendar periods. Swipe right for the previous period and left for the next, as in the Diary, starting outside a chart. Keep Custom range in report options, separate From and To fields, and the Weight chart ahead of its latest-reading summary. Keep gaps for missing metrics. Daily weights and the labeled trailing trend stay distinct. Keep food targets independent of energy expenditure and get approval before applying adaptive target changes.
- **Health and data.** Assign overnight sleep to the wake date and avoid double counting overlapping sessions or stages. Show metric source, access, and refresh status. Respect Android's history grant and per-metric permissions. Keep saved/manual entries during reviewed imports. Total energy already includes active energy. Workout-specific estimates are a separate metric. Room owns the local diary. Preserve encrypted meal backups and separate health exports. The private Mira inbox and authorized Sheet are optional exchange routes. A request is pending until the phone has applied and acknowledged it.
- **Reports.** Trends opens with steps, total and active calories burned, weight, and sleep. Total is the normal calorie view and Active shows only active calories. Sliding along a chart reads its values with a light vibration. Nutrition stays separate. Periods are rolling by default and end today: 7, 30, and 90 days, and 12 months. Settings → Report dates switches to calendar periods. Swipe right for the previous period and left for the next, as in the Diary, starting outside a chart. Keep Custom range in report options, separate From and To fields, and the Weight chart ahead of its latest-reading summary. Keep gaps for missing metrics. Daily weights and the labeled trailing trend stay distinct. Keep food targets independent of energy expenditure and get approval before applying adaptive target changes.
- **Health and data.** Assign overnight sleep to the wake date and avoid double counting overlapping sessions or stages. Show metric source, access, and refresh status. Respect Android's history grant and per-metric permissions. Keep saved/manual entries during every import. Total energy already includes active energy. Workout-specific estimates are a separate metric. Room owns the local diary. Preserve encrypted meal backups and separate health exports. The private Mira inbox and authorized Sheet are optional exchange routes. A request is pending until the phone has applied and acknowledged it.

### Open checks and priorities

| Priority | Acceptance to record |
| --- | --- |
| Signing continuity and recovery | Verify an independently recovered owner-controlled key. Confirm the 0.6.12 upgrade on the Galaxy preserves meals, recipes, goals, and settings. |
| Off-phone backup | Verify an automatic encrypted Drive backup after a change and restore the resulting file to a clean emulator or spare device. Compare meals, recipes, portions, favorites, and goals. Synthetic clean-database restore has passed. |
| Zepp and Health Connect | Check a real overnight session in Health Connect, grant read access, open the wake date and refresh twice. Compare date, duration, and source. Locate the problem at the source, permission, or app layer if missing. Verify the oldest/newest available history, stable repeat imports, and retained manual readings. |
| Galaxy layout and controls | Check Diary swipes and date selection, health display layouts, report ranges, SwiftKey and recipe drafts, large text, light and dark themes, and real camera/gallery recognition when relevant. |
| Mira phone round trip | Use synthetic data to verify a queued request, two sync attempts, deduplication, conflict handling, acknowledgment, and undo. Keep private exports and credentials outside Git. |
| Backlog | Improve food coverage, sourcing, and relevance against real search examples. Review recipe editing through Mira, refine reports, and discuss adaptive goals if requested. |

See [Testing](docs/TESTING.md), [Architecture](docs/ARCHITECTURE.md), [Integrations](docs/INTEGRATIONS.md), and [Build and release](docs/BUILD-AND-RELEASE.md) for implementation and verification details.

### Record each update

Add one dated entry to **Update log** with the request, approval state, decisions, affected areas, branch and commit, version and ZIP if built, tests actually run, phone findings, blockers, and next action. Keep release notes in [CHANGELOG.md](CHANGELOG.md) and keep the open checks current. Put unapproved work on an authorized private working branch, or preserve a patch and its exact base if it cannot be pushed. Keep main for approved changes. Preview APKs serve visual review. Verify functional behavior with the relevant build and device or integration. Deliver APKs in ZIP archives.

When passing the project to another assistant, produce one cumulative **MiraFit-Return-Handoff.md** across the entire work period. Include the starting and ending SHAs, an ordered list of updates and their outcomes, current deployed or installed evidence, the latest usable artifact, remaining work, and any unpublished patch and new files. Link the update log and commit or PR history so the account can be checked against GitHub.

### Update log

- **2026-12-21 · Feedback on the combined preview. On the preview branch, not on main.** Rohan liked it overall and asked for a better average line and number, two on/off buttons in place of the three-way switch, and standard month labels. Rohan chose two numbers above the chart. For bar charts Rohan chose bars that are brighter above the average, with thin dashes behind them. Bars keep the slightly rounded, translucent look of the last preview.
- **2026-12-22 · Drag along the week strip. On a branch, not on main.** After the combined preview, Rohan asked for the weight chart's vibrating slide on the week strip, with each day opening under the finger, continuing past the end, and plain scrolling left as it is. The highlight changes color at once again instead of gliding. Built on `claude/project-thread-azzxi4` from the combined preview branch. Next: Rohan's phone check in the next combined preview.
- **2026-12-21 · Feedback on the combined preview. On the preview branch, not on main.** Rohan liked it overall and asked for a better average line and number, two on/off buttons in place of the three-way switch, and standard month labels. Rohan chose two numbers above the chart. The line for bar charts is still Rohan's choice, starting with a thin line behind the bars.
- **2026-12-22 · Combined preview. Not on main.** Rohan asked for one preview of the Reports, Diary, and Health Connect changes, together with the recipe fixes and swipe-to-delete. Built on `claude/project-thread-jmsehi` by merging each branch, so each can still be applied on its own. The Diary now reads through the same saved readings as Reports (`HealthPages.kt`). Next: Rohan's phone check.
- **2026-12-21 · Faster Reports and averages choice. On a branch, not on main.** Rohan approved both parts on 2026-12-21. Year was slow because every chart waited for the slowest metric, a year was read again each time, and the previous year loaded at the same moment. Charts now fill as each metric arrives. Finished days are kept by month in a private file outside backups, older months are checked once a day, and neighbouring periods load after the current one. Daily, Average, and Both apply to every chart. Rohan then approved a large average with its change from the period before, a period and date bar that stays in view, and a shorter By day list. Branch `claude/project-thread-jmsehi`. Areas: Reports, charts, Health Connect reads, tests, and docs. Next: one combined preview with the Diary and Health Connect changes once Rohan asks for it, including the Year load time on the phone.
- **2026-12-21 · App name.** Rohan asked for the name MiraFit instead of "MiraFit 4" from the next version onwards. Only the displayed name changes. The package `dev.mirafit.colorcheck` and the signer stay, so updates install over the current app.
- **2026-12-21 · Signed 0.6.12 built on Rohan's PC.** Built from `d61217e` with JDK 17.0.21.1 and build tools 35.0.0, version code 20, package `dev.mirafit.colorcheck`. `assemblePersonal` passed, including `verifyPersonalSigning` and `lintVitalPersonal`. One v2 signer with certificate SHA-256 `aded13da188bcbf6ea14096f5f4dff60384225c820e903e23f7bb864b0f9dcb5` matches the handoff, and `zipalign -c -P 16 4` passed. APK SHA-256 `645857B0C29E9D4B2C50433885754A0975B00F94E4E16FF22EB84E157BCB66B1`, ZIP `MiraFit-4-0.6.12.zip` SHA-256 `9D338DD83822023934D73005FE3933B15625B35D4869AC22FBCAAA8CC9F3ADCC`. Unit tests weren't run on the PC, the APK wasn't compared with the 0.6.11 file, and installation and data preservation on the phone aren't confirmed.
- **2026-12-21 · Ingredient ticks like the Diary. Preview only, not on main.** After trying preview 5, Rohan asked for the Diary's tick when adding ingredients and chose to match the whole Add food flow: ticks, running total, food suggestions, and staying in the search after a scan. Built on `claude/project-thread-3y42wo`. Areas: `RecipeEditor.kt`, suggestions in `Meals.kt`, tests, and docs. Next: Rohan tries the next combined preview.
- **2026-12-21 · Swipe to delete, Save recipe, and hearts. Preview only, not on main.** Rohan reported Save recipe under the phone's navigation bar and uneven hearts in recipes, and asked for the Kitchen recipe swipe on recipe ingredients and Diary foods as well as the menus. Rohan approved deleting at once with Undo, the same everywhere. Built on `claude/project-thread-3y42wo` on top of the Diary branch (`be48673`). Areas: `SwipeToDelete.kt`, Diary rows, recipe builder, Add food, Kitchen rows, the page frame in `MainActivity.kt`, tests, and docs. Next: Rohan tries the combined preview.
- **2026-12-21 · Smooth Diary. Preview only, not on main.** Rohan asked for the Reports swipe on the Diary, a smoothly scrolling week strip, and faster data, and approved a test build with a free-scrolling strip. Built on `claude/project-thread-azzxi4` from `d61217e`. Areas: Diary pages and week strip (`DiaryPages.kt`), Diary health readings, tests, and docs. Load times have not been measured on a phone. Readings are kept in memory only. Saving them on the phone belongs to the Reports work. Next: Rohan tries the preview.
- **2026-12-21 · One-press Health Connect setup. In preview, not on main.** Rohan asked for one press that takes every permission, sleep included, and a popup that offers to connect and import when that has not happened. Rohan approved the plan the same day and chose automatic saving, which replaces the review step for this import. It skips today, fills only missing values, and offers Undo. Affected areas are the new `HealthSetup.kt`, Health, the Diary Activity panel, tests, and docs, on the branch `claude/project-thread-kf2z23`. Next: try it on the Galaxy, confirm how Android presents the older-history permission, and wait for Rohan's "apply".
- **2026-12-21 · Release 0.6.12 to main.** Rohan approved applying the Reports changes after the MiraFit Debug previews. Version 0.6.12, version code 20. Affected areas are Reports, charts, live Health Connect reads, Settings, tests, and docs. Next: build the signed Personal APK on Rohan's PC, confirm the in-place upgrade keeps all data, and compare today's total burn with Health Connect.
- **2026-12-21 · Reports preview feedback. Released in 0.6.12.** After trying the preview, Rohan asked for a smooth period swipe, Steps above Calories burned (replacing calories first), Total as the normal view with Active for active calories only, and charts that read out each value under the finger with a light vibration. Rohan approved the plan the same day. Reports now uses sliding pages on `claude/project-thread-jmsehi` and reads the neighbouring periods early. Sliding on a chart reads values, and swiping elsewhere changes the period. The Nov and Dec names on the Year weight chart no longer touch. [Preview build 50922176584](https://github.com/aarohan01/MiraFit/actions/runs/50922176584) of `b05c31e` passed all 113 Android tests, and lint reported 0 errors and 25 warnings. Later previews are signed with one permanent MiraFit Debug key kept as a repository secret, separate from the MiraFit 4 signer.
- **2026-12-21 · Reports dates, swipes, and active-only calories. Released in 0.6.12.** Rohan approved applying the earlier Reports patch (`eb1111e`, based on `355da4a`) on the branch `claude/project-thread-jmsehi`, with right swipe for the previous period, calories before steps, and rolling dates by default. Today's total burn is read only up to the current time, and tapping Total leaves only active calories. The Reports tab opens on today, and the Activity heading keeps the Diary date. The patch's two new screen tests failed in their setup and are corrected here. In [Preview build 50915073637](https://github.com/aarohan01/MiraFit/actions/runs/50915073637), all 111 Android tests passed, lint reported 0 errors and 25 warnings, and the MiraFit Debug preview built. Its screenshots showed that the Year weight chart skipped the Feb and Dec labels, which a follow-up commit on this branch corrects. Areas: Reports, chart legend, Health Connect reads, Settings, shared swipe and motion, tests, and docs.
- **2026-12-21 · Roadmap consolidation.** Folded the active Tracker-Plan decisions, verification backlog, and handoff workflow into this file. The app remains at 0.6.11.

## Release history and earlier evidence

### 0.6.12 Reports dates, swipes, and chart reading

All 113 Android tests passed in the previews. Lint reported 0 errors and 25 warnings. The signed APK and its in-place upgrade still need verification.

Reports end at today, with rolling periods by default and calendar periods in Settings. Pages slide between periods, Steps comes first, Total and Active are separate calorie views, and sliding along a chart reads its values with a light vibration. Today's total burn is read only up to the current time.

### 0.6.11 Reports and sleep

[MiraFit-0.6.11.zip](https://chatgpt.com/library?file_id=libfile_312c7a6300548191a9df989c8e52d0ab&account_id=personal) contains the signed in-place update. All 104 Android tests passed. Lint reported 0 errors and 25 warnings. The package and signing certificate match 0.6.10.

The signed in-place update adds the Trends view, three-month and year ranges, a simpler date picker, and direct navigation from the Diary Activity card. Repeat-all is inside Quick add. Recipe actions and entry editing are streamlined.

Preview APKs are for visual review. Verify behavior and integrations with the relevant app build and source data. A live Zepp sleep transfer still needs verification on the Galaxy.

### 0.6.10 Diary actions, health history, and Year reports

[MiraFit-0.6.10.zip](https://chatgpt.com/library?file_id=libfile_15991bc1d1d0819187031299be31a201&account_id=personal) contains the signed in-place update. All 101 Android tests passed. Lint reported 0 errors and 25 warnings. The APK matches the 0.6.9 package and certificate.

- Shorten the Activity burn bar, remove the top Health button, and keep Health Connect accessible from the Activity panel and Settings.
- Add the food-row menu with Edit, Delete, Move to, and Copy to. Transfers preserve the logged nutrition snapshot and use the selected date and meal. Routine logging has no Undo prompt. Restyle portion and add or selected controls in the food picker.
- Add a calendar Year range across reports, with accurate metric names and date navigation by one year.
- Import available history in day batches, using Android’s optional history grant. Review new coverage before saving. Existing saved data stays intact, and unsupported or unavailable readings remain missing.

### 0.6.9 Diary placement, swipe limit, and Undo

[MiraFit-0.6.9.zip](https://chatgpt.com/library?file_id=libfile_f73de4e5229881919bdb34884d82bba0&account_id=personal) contains the signed in-place update. All 99 Android tests passed. Lint reported 0 errors and 25 warnings. The APK matches the 0.6.8 package and certificate.

- Align the Activity burn bar with Total burned in the two-row layout and with the left edge of the readings in Compact row.
- Stop forward swipes at Today. A backward swipe from a future date chosen through the calendar returns to Today.
- Show Undo briefly after meal, food, recipe, or health-data changes. Routine preferences stay quiet, and leaving the screen dismisses the action.

### 0.6.8 Diary follow-up

[MiraFit-0.6.8.zip](https://chatgpt.com/library?file_id=libfile_b5d62a12c2508191a9101b73d8497d65&account_id=personal) contains the signed in-place update. All 99 Android tests passed. Lint reported 0 errors and 25 warnings. The APK matches the 0.6.7 package and certificate.

- Fix the narrow OLED Activity header and align the metric values. Keep the burn bar visible with total-only and missing-data states. Use both readings when active can fit within total and label a split from mixed sources as estimated.
- Swipe right for the previous date and left for the next. Animate the incoming date under the normal motion preference, fade under Reduced, and honor Off. Save Diary display preferences without adding an Undo action.
- Request the sleep permission from Diary, distinguish missing sessions from access or read problems, and include sleep in the explicit Health Connect import. A user can record sleep manually on the selected date. Verify actual sleep sessions on Rohan’s Galaxy.

### 0.6.7 Diary

[MiraFit-0.6.7.zip](https://chatgpt.com/library?file_id=libfile_b0c9ce8914f88191971530b11e0fedb9&account_id=personal) contains the signed in-place update. All 97 Android tests passed. Lint reported 0 errors and 25 warnings. The APK matches the 0.6.6 package and certificate.

- Activity shows total burned, steps, active calories, and sleep. Settings offers Off, a two-row grid, and a centered compact row. Compare displayed readings and sources with Health Connect on the Galaxy.
- When active and total readings can be paired, a short bar uses orange for active, blue for passive, and gray for the time left today. For older dates, the bar shows the recorded split.
- The calendar button remains visible when the week strip is hidden. Swiping left goes back a day and swiping right goes forward. Use the entry's trash button to delete.
- Report averages include past days with logged meals by default. Exclude or re-include a partial day from the Nutrition report. Unlogged days, today, and future dates stay out of averages. Earlier log entries and manual completion markers are kept.

### 0.6.6 data safety

[MiraFit-0.6.6.zip](https://chatgpt.com/library?file_id=libfile_eb563fb0cdfc8191b3017d4b3d27d12b&account_id=personal) contains the signed update for the standard installation. All 94 Android tests passed. Lint reported 0 errors and 25 warnings. The APK has the same package ID and certificate as 0.6.5.

- Retain the package and certificate used by the installed MiraFit app. Install the debug build as MiraFit Debug with separate data.
- Require the existing certificate for standard updates. Keep a durable owner-controlled copy of the existing keystore and credentials. That copy still needs verification.
- Show recovery options when the diary fails to open. Preview a verified backup and preserve the previous readable snapshot before replacing it. Use a small floating-point tolerance for saved nutrition checks.
- Verify backup and restore with synthetic data. The Galaxy's automatic off-phone backup and a clean-device restore of that backup remain open checks. See [testing](docs/TESTING.md).
- Keep the sync mechanisms until their live use is verified. Defer navigation refactors and storage changes.

### Released baseline

MiraFit 0.6.4 is the initial Git source baseline, tagged `v0.6.4` locally. The release passed 83 Android tests, and its signing certificate matched 0.6.3. On-device upgrade, SwiftKey, and live Health Connect behavior still need Galaxy S24 Ultra verification. See the [historical roadmap](https://chatgpt.com/library?file_id=libfile_8cde51cf9bbc81919c92bc17e154c262&account_id=personal) for the full evidence and earlier releases.

### 0.6.5 Reports and Diary health

[MiraFit-0.6.5.zip](https://chatgpt.com/library?file_id=libfile_eb096be3e81081918a39410d603de5f1&account_id=personal) contains the signed APK for the standard installation.

| Area | Delivered behavior | Galaxy acceptance |
| --- | --- | --- |
| Recipe editor | Make the recipe name the dominant title and Ingredients a section heading. Keep active search at the top and results immediately beneath it. Keep one scanner entry point. | Check empty search, adding an ingredient, Done and Back, and draft preservation on SwiftKey. |
| Diary | Put Steps, Sleep, Workout calories and Total burned beneath nutrition and above meals. Add Settings choices for Off, 2×2, and Compact row. Use 2×2 by default. Wrap the compact row at narrow widths or larger text. | Switch each way and relaunch. Match the selected date. Tap for the source and reading date. Label today's burn as in progress. Show missing readings distinctly from zero. |
| Reports | Use graph-first Nutrition, Weight, and Activity views. Draw daily calorie bars with the target line, protein and macro trends, and intake versus total burn on comparable days. Add weight readings plus a labeled rolling trend, and charts for steps, sleep, workout calories and total burn. Retain date navigation and meal breakdowns. | Test date filters, chart selection, long ranges, missing days, large fonts, and both a light and a dark theme. Keep incomplete food logs visible while excluding them from complete-day averages. |
| Weight | Add manual weight entry and editing from Reports. Reuse existing Health Connect weight and local readings. | Review the selected date, preserve earlier readings and the other values on a day, and avoid duplicate weigh-ins when changing a manually entered value. |
| Health sources | Show source and date for each available metric. Compare a complete day across Health Connect, Zepp and Fit. Check current sleep and workout-specific energy separately. Attribute overnight sleep to wake date. | Revoke one permission, compare the same day twice, and confirm unavailable workout energy stays unavailable. |

Report references are [Cronometer's Nutrition Report](https://support.cronometer.com/hc/en-us/articles/360018569691-Nutrition-Report), [MacroFactor's Weight Trend](https://help.macrofactorapp.com/en/articles/21-weight-trend), and [Health Connect's source priority guide](https://support.google.com/android/answer/12990553). MiraFit will use its own layout and clearly label observed values, estimates and data gaps.

### 0.6.5 method and source notes

- Nutrition charts show individual logged days, with partial logs identified in the reading detail. Period averages use only days marked complete. Comparison uses past complete food days with a total-burn reading. Goal lines show your current targets.
- Weight charts show recorded daily weight and a trailing seven-day average where two or more measurements exist in that window. The average uses only real readings. Reports can add or edit one manual weight per date. A manual weight takes precedence in Reports for the same day and leaves other metrics intact.
- Steps and total energy use Health Connect aggregation. Sleep uses the day the session ended and deduplicates overlapping copies. Workout calories require same-source active-energy intervals covering the workout. The app labels this a session estimate and leaves gaps without adequate data. Health Connect reads for the charts take place on the device.
- The Diary summary defaults to 2×2. Settings also offers Off and Compact row. The compact row wraps when the available width or font size makes four columns crowded.
- 89 Android tests passed across 16 suites, with no skips. Lint reported 0 errors, 25 warnings. Standard and unsigned APKs built and passed alignment checks. The standard APK matches the 0.6.4 signing certificate and package ID. Galaxy upgrade, SwiftKey and live Health Connect remain device checks.
