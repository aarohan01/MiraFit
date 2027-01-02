# MiraFit verification

The newest version comes first. Use MiraFit Debug with made-up data for anything that deletes or restores. Lists of earlier versions describe the app as it was then. Where a later one differs, the later one counts.

## 0.7.16 The own count for a goal by weight

1. Update from 0.7.15 with a goal **By weight** that still goes by Health Connect. The goal of today should change by itself, and **Use MiraFit's count** should be gone from **Goals**. The goals of the days before should stay.
2. Tap **Daily goal** in the Diary, today and on a day before the update. The line below the sum should say **by MiraFit's count** today, and **from Health Connect** on the earlier day.
3. Choose **Fixed**, then **By weight** again. The goal should go by MiraFit's count.
4. Change the date of a weight goal while your weight is above the one it started from. The line in **Goals** should count from the higher weight.
5. Type a total for today in **Manual entries**. The goal should change at once. Take it out again, and the goal should be the one from before.

`OwnDaysTest.kt` and `GoalPlanTest.kt` check the rules, `OwnCountTest.kt` the whole app, and `OpenFilesTest.kt` a diary of 0.7.15.

## 0.7.15 Active calories from steps

1. In the evening, after the watch has synced, compare the active calories and the steps in the Diary with the app of the watch. The calories should be within about 10%.
2. Open **Settings → Activity → Burned calories**. The part of the watch should say how much of it is from steps. The phone should add nothing for a time in which the watch was worn.
3. Open January 1. Its active calories should be higher than before the update, and its resting calories the same.
4. Take a walk with the phone alone. Its part should say **From steps**. Wear the watch on the next one, and open MiraFit before and after the watch syncs. The part of the phone should go over to the watch, and the sum should stay about the same.
5. Record a workout with the watch. Its calories should be the ones of the watch, without its steps on top.

`OwnBurnTest.kt` checks the rules, `OwnDaysTest.kt` that older days are counted once more, `OpenFilesTest.kt` a diary of 0.7.14, and `BurnPagesTest.kt` the pages.

## 0.7.14 Steps with an own order

1. Open **Settings → Health Connect**, then **Steps**, and choose **My own order** with the watch first. Take a walk with the watch and the phone. The steps in the Diary should be those of the watch, without some of the phone's on top.
2. Leave the watch at home for a walk. Its steps should come from the phone.
3. Tap **Reset to default**. The steps should be the same as in Health Connect again.

`OwnBurnTest.kt` checks the rule.

## 0.7.13 Burned calories, Activity, and About me

1. Make a backup first. Open MiraFit on the first day. Activity should show **Burned so far**, **Sleep**, **Active calories**, and **Steps** in this order, without a line of its own for MiraFit's count. Compare the active calories with the app of the watch in the evening.
2. Take a walk with the watch and the phone. Under **Settings → Activity → Burned calories**, the phone should add nothing for it.
3. Open the day before. Its calories and its goal should be the ones from before the update.
4. In **Reports → Health**, **Calories burned** should have a dotted line at the day of the switch, with its date below.
5. With a goal **By weight**, open **Settings → Goals → Use MiraFit's count**. The goals should stand side by side. Keep the old one first, and nothing should change. Then use the new one. The Diary should follow, and **Undo** should take it back.
6. Open **Settings → About me**. Empty the height, type the inches, and then the feet. It should be saved with the feet. Tap **Read height and body fat** and allow it in Health Connect.
7. Choose **Katch-McArdle** without a body fat. A note should say that Mifflin-St Jeor is used until then.
8. In a new install with Health Connect, the Diary should ask for height, birth date, and sex once. After **Not now** a line in Activity should name what is missing.
9. On the next morning, look at yesterday. Its count should have stayed, and should still do so after you change the formula.

`OwnDaysTest.kt` checks the rules, `OwnCountTest.kt` the switch and the goal on a simulated phone, and `BurnPagesTest.kt` and `HealthSetupTest.kt` the pages and the question.

## 0.7.13 Signs of saving

1. In **Settings → Goals**, switch **Macros follow the calories** on and off. Each time **Saved** should show beside the title, and the phone should vibrate once, not twice.
2. Change the sex, the formula, and the birth date for the resting calories. Each should say **Saved**. Tap the sex that is chosen already, and nothing should show.
3. In **Diary and Reports**, change the layout, the week strip, and the dates. Each should say **Saved**.
4. In **Meals**, switch a meal off, and add one. Both should say **Saved**. Change the icon and the color of a meal. Only the picture should change.
5. Put the apps for steps in an order of your own, then tap **Reset to default**. The bar should say **Your own order removed**, and **Undo** should bring it back.
6. Change the amount of a logged food. The bar should say **Food changed**, and **Undo** should bring the old amount back. Save it without a change, and no bar should show.
7. Change a theme and the corners in **Appearance**. No word should show.

`SavedEverywhereTest.kt` checks the first six on a simulated phone.

## 0.7.13 A calm opening

1. Open MiraFit, wait until Activity shows today's numbers, and swipe the app away from the recent apps. Walk a little and open it again. The Diary should open with the numbers of before, and they should count to the new ones once. The daily goal should never show your old fixed goal, and **Meals** should not move.
2. Open it for the first time on a new day. Steps and calories should be a dash until they are read, and nothing of yesterday should show. Nothing should move down.
3. Log a food with **Quick add**. The calories remaining should count to the new amount together with the bar.
4. Set **Motion** to **Reduced** and then to **Off**. Numbers should change at once. With Off, colors should too.
5. Take away MiraFit's access in Health Connect, and open it again. No earlier readings from Health Connect should show.

`OpeningTest.kt` checks the first two on a simulated phone, and that a slow reading holds the others back for a second at most.

## 0.7.12 Units of the USDA, unfinished foods, and selecting

1. In **Kitchen → USDA search**, open **Onions, raw**. **Units** should list cups, sizes, and slices with their weights, such as **1 medium (110 g)**. Log one medium, and check the calories against 110 g.
2. Open an ingredient that came with MiraFit, such as Red Onion, and a USDA food you saved before. Both should have the units too. Recipes that use them and meals you logged should keep their numbers.
3. Open an ingredient that you typed or scanned. Its units should be as you left them.
4. Tap **New recipe**, type a name, and press Back. Nothing should ask, and the message should have **Discard**. The recipe should wait on top of Recipes with **Continue**. Begin a second one: its page should be empty, and both should now be behind **Not saved yet**.
5. Do the same with **New ingredient**. It should wait under Foods, also after you close MiraFit. Leave an empty page, and nothing should wait.
6. Change the calories of a saved ingredient, leave, and tap **Edit** again. The change should still be there.
7. Hold a food in Kitchen and tap others. Make them favorites, then delete them. One question and one **Undo** should cover all of them. Back should only end the selection.

`UsdaUnitsTest.kt` checks the units of all foods, and `UnfinishedTest.kt` the rest on a simulated phone.

## 0.7.12 Selecting several foods in the Diary

1. Hold a food in the Diary. The phone should vibrate, the food should get a tick, and the bar with **Copy**, **Move**, **Delete**, and **Make recipe** should take the place of the tabs. Nothing in the row should move.
2. Tap foods in other meals. The count, calories, and protein in the bar should follow. Take the last one out again, and the tabs should come back.
3. Hold a closed meal. It should open with all of its foods selected. Tap it, and it should close. Hold it again, and none should be selected.
4. While foods are selected, swipe a food to the left and the page to the side. Nothing should happen. Back should only end the selection.
5. Copy a meal to yesterday, and take it back with **Undo**. Do the same with **Move** and **Delete**. Deleted foods should be in Trash.
6. Select the same food in two meals and a few others, and tap **Make recipe**. The food should be there once, with both amounts. Name and save it, then tap **Replace in diary**. The calories of the day should stay the same. **Undo** should bring the foods back, and the recipe should stay in Kitchen.
7. Begin a recipe in Kitchen and leave it. Then make one from the Diary and leave that too. Both should wait under **Not saved yet**.

`DiarySelectTest.kt` checks all of this on a simulated phone.

## 0.7.11 Burned calories and sources

1. Open **Settings → Goals → Resting calories** and type height, birth date, and sex. Each formula should show its result. Choose another one, then **My own number**, and go back to the default.
2. Go to the Diary. Activity should have a line **MiraFit's own count**. Today its rest should grow through the day. Tap it.
3. On **Burned calories**, compare a finished day with the app of the watch. Below it, the parts of the apps should add up to the active calories.
4. Tap **Add a workout** and choose a kind, a start, and the minutes. It should count at once and take the place of what the apps have for that time. Change it, delete it, and bring it back with **Undo**.
5. Open **Health Connect → Where readings come from → Active calories and workouts**. Move an app up and switch one off. Only today should change, not yesterday. **Reset to default** should bring the earlier number back.
6. Choose **My own order** for steps, sleep, and weight in turn. Diary, Reports, and the widgets should follow from today on.
7. The calorie goal, and the calories in Reports and the widgets, should be the same as before the update.
8. Save a backup and restore it. Your details, the orders, and the added workout should be there.

`OwnBurnTest.kt` checks the formulas and how records are counted, and `BurnPagesTest.kt` the pages.

## 0.7.10 Labels with one camera

1. Open **Scan package** and hold a nutrition label in view. The phone should vibrate once, and the form should open with the numbers. No second camera should open.
2. Do it again from further away and a little tilted, so that the table is only part of the picture.
3. Tap **Scan label** right away, before MiraFit finds the label by itself.
4. Scan a curved label, such as a bottle, and a shiny bag.
5. In the form, tap **Camera**. The same camera should open over the form. The arrow closes it, and **Google's scanner** opens Google's.
6. Scan a barcode that isn't listed, then **Scan nutrition label**. The barcode should stay with the new ingredient.
7. Refuse the camera in Android's settings and tap **Scan label**. Google's scanner should open.

`LabelAreaTest.kt` and `BarcodeFlowTest.kt` check how the table is found and the way from the camera to the numbers.

## 0.7.9 Delete a meal

1. In **Settings → Meals**, add two meals and give both another icon and color. Swipe the first to the left. It should go at once, and the second should keep its name, icon, and color. **Undo** should bring the first back.
2. Log food in one of them and swipe it. MiraFit should ask which meal the food moves to. Swipe the question down: nothing should change. Swipe again and choose a meal. The food should be there in the Diary, also on earlier days, with the same calories. **Undo** should put it back.
3. Tap the icon of a meal you added. **Delete meal** should stand at the end in red. It should not be there for Breakfast, and Breakfast should not move when you swipe it.
4. Delete a food of an added meal, then the meal, then restore the food from Trash.
5. Look at the **Meals** widget afterwards. A tap on a meal should open Add food for that meal.

## 0.7.8 Search in Settings

1. Open Settings. The keyboard should stay closed until you tap **Search settings**.
2. Type "vib" and tap **Vibration**. Appearance should open and scroll down to it, and the line should light up for about a second. Back should return to the results.
3. Try "night mode", "Excel", and "new phone". Try "noise", "insomnia", and "selfie", which should stand under **Similar**.
4. With a fixed calorie goal, search for "target weight". It should lead to **Calorie goal**, where **By weight** is. With **By weight**, it should open **Weight goal** at that line.
5. Search for the name of one of your meals and of a theme.

## 0.7.7 The same amounts for every ingredient

1. Open an ingredient that was scanned from a label such as "1/4 cup (23g)". It should say **Nutrition for 100 g**, with 1 cup and **1 serving (23 g)** under Units. Kitchen and its search should show 100 g too.
2. Tap **Edit**. The weight should still be the label's own, 23 g with 80 kcal.
3. Add it to the diary for the first time. The amount should start at 23 g.

## 0.7.6 Units of a label, brands, and other names

1. Scan a label such as "1/4 cup (23g)". 23 g should be open, with ¼ cup and 1 serving as small lines marked **From the label, not saved yet**.
2. Tap **Save**. ¼ cup should open with the numbers of the label. Save again for 1 serving. Then all three should say **Saved**.
3. Scan again, correct the calories before the first **Save**, and check that the next units have the corrected number. **Leave out** should skip only that unit, and **Cancel** on the first one drops all of the label.
4. Close MiraFit from the recent apps between two units and open it again. The units should be where you left them.
5. Look at the lists in Kitchen, Diary, and the search, also in a light theme. The brand should be gray and the name bold.
6. Give a food two other names and search for one of them. Only that one should stand below the name, together with the preparation and the calories. A search for the main name shows none.

## 0.7.5 Labels, other names, and Edit inside a recipe

1. Scan a label such as "1/4 cup (23g)" with a real camera. The list should show the weight, the cup, and 1 serving, and **Additional nutrients** should match the package.
2. Add that food to a recipe. The unit wheel should have g, oz, cup, and serving, and the nutrients should be open.
3. Give a food another name and search for it. The list should show the main name, with the brand first, and the other name below it.
4. Press an ingredient in the search of a recipe, change it, and save. The recipe should be as you left it.
5. Type a name in New ingredient. The scan bar should appear above **Save ingredient**, also with the keyboard open, and **Discard** should ask first.
6. Choose a photo from **Gallery** and from **Files**. Files should start at the images. Turn on **Always use this** and change it again in **Settings → Appearance**.

## 0.7.4 Signs that a change was saved

1. In **Settings → Goals**, change the calories and press Enter. The box should light up for about a second, **Saved** should show beside the name of the page and fade, and the phone should vibrate once. Nothing should move.
2. Change a number and tap somewhere else, close the keyboard, go back, or leave MiraFit. Each time the new number should be there when you return.
3. Type 0 for the steps and wait. The box should get an orange outline, with **Not saved** beside the name of the page. Leave the field: the earlier number should come back.
4. In **Weight goal**, without a weight from the last days, type a weight slowly, such as 72.5. The field should stay until you are done.
5. With a target weight, choose **Keep**. A bar should say **Target weight removed**, and **Undo** should bring the target and its date back.
6. In **Reports → Goals**, answer a question about the weight plan. A bar should say what changed, with **Undo**.
7. Rename a meal in **Settings → Meals**. The same sign should show as for a goal.
8. Open the settings of a widget. **Done** should close them.
9. Type a weight in **Manual entries**, or change the amount of a logged food, and go back. MiraFit should ask first. Without a change it should not ask.

`SavedAtOnceTest.kt`, `GoalsFlowTest.kt`, and `PlacesTest.kt` check when something is saved, Undo, and the questions.

## 0.7.4 Seven text sizes and new icons

1. Go through Diary, Add food, Kitchen, Reports, and Settings. Names should have the same size everywhere, and so should the lighter lines below them.
2. Open Kitchen, Foods. A long name should take two lines in the same size as the short ones, and the line with calories and protein should stay on one line on most phones.
3. Look at the tabs in Kitchen, Add food, and Reports. They should stay on one line, with every word whole.
4. Fill in an ingredient, a recipe, and a goal. The numbers should fit their boxes.
5. Compare the numbers under Activity, in a food, and above the charts of Reports with the title of their card. The numbers should be larger. Under Calories burned, slide over the graph in 3 mo: the three numbers should stay on one line on every day, and the graph should stay in place.
6. Set Android's font size to the largest and repeat step 3. The tabs may take two lines, but every word should stay whole. In Appearance, the themes should stand in two columns, with whole names.
7. Look at every widget on the home screen.
8. Look at MiraFit and MiraFit Debug on the home screen, also with themed icons. Both should show the ring with nothing cut off, and only MiraFit Debug should say DEV.
9. Close MiraFit and open it in a dark and in a light theme. The ring should be easy to see while it starts.

`TextSizesTest.kt` fails when a text on a main page has a size of its own.

## 0.7.3 Swiping back

The phone needs gesture navigation. With buttons for navigation, everything stays as it was.

1. Open a page in Settings, and slowly swipe back from the left edge. Settings should show behind the page, a little darker, before you let go. Let go: the page leaves to the right, and Settings stays as it is.
2. Do the same and turn around before you let go. The page should come back to its place, scrolled as before.
3. Swipe back from the right edge. The page should give way to the left.
4. Try it from Kitchen to the Diary, from Themes, from the amount of a food in **Add food**, and from the search in a recipe.
5. Type something in Quick add, close the keyboard, and swipe back. Nothing should show behind, and **Leave without saving?** should come.
6. Swipe back from the Diary. Android should show the home screen behind MiraFit.
7. Set **Motion** to **Off**. Swiping back should work without the page behind.

`BackSwipeTest.kt` covers the rest, such as two quick swipes and what Android keeps when it ends the app.

## 0.7.3 Colored meal icons

1. Open the Diary. Every meal should have its own color. Breakfast and Dinner should not look like the orange of a goal.
2. In **Settings → Meals**, tap the icon of Dinner. Choose another icon and then another color. The sheet should stay open without moving, and all icons on it should take the color at once.
3. Go back to the Diary, and open **Move to** in the menu of a food. Both should show the new icon.
4. Put the **Meals** widget on the home screen, or look at the one there. It should show the same icons and colors.
5. Tap the icon of Dinner again and choose **Use the first icon and color**. The pink sunset should be back.
6. Look at the Diary in a light theme, in one from the wallpaper, and with large text.
7. Save a backup with a chosen icon and restore it. The icon should come back.

## 0.7.3 New app icons

1. Look at MiraFit and MiraFit Debug on the home screen, in the app list, and among the recent apps. Both should fill the shape of the other icons, with nothing cut off, and be easy to tell apart.
2. Turn on themed icons in the wallpaper settings, in light and in dark mode. Both should take the color of the wallpaper, and MiraFit Debug should still say DEV.
3. Close MiraFit and open it again. The icon should be easy to see while it starts.

## 0.7.3 Vibration

Touch vibration has to be on in the settings of the phone. The volume makes no difference.

1. Scroll the week strip slowly and then fast. Every day that passes should be felt, and a fast scroll should stay a row of ticks. Drag from the selected day: it should feel the same.
2. Swipe the Diary to another day, and Reports to another period. One click should come as the new page takes over. The arrows and the calendar's choice should be silent.
3. Open the calendar, and scroll through a few months. Each month should be felt.
4. Slide along a chart with a week, one with three months, and the weight plan in Settings. All should feel the same.
5. Turn both wheels of an amount, also in a recipe. Each value should be felt.
6. Swipe a food left until the bin is red, and pull it back. Both ways should be felt.
7. Turn a switch in Settings on and off. Do the same with a line of a chart, and with **Count in averages** in Reports.
8. In **Add food**, tap the plus of a food and tap it again. Then log it: a confirm should come once it is in the Diary. Try **Quick add** and yesterday's meals too.
9. Save a weight, an ingredient, and a recipe. Each should confirm. **Undo**, tabs, and buttons should be silent.
10. Scan a barcode and a nutrition label. Both should confirm when the camera finds them. Turn on airplane mode and scan a product that is not in Kitchen: two short ones should follow.
11. Turn off **Vibration** in **Settings → Appearance**. Nothing in MiraFit should be felt, also after a restart. Turn it on again: the switch should be felt at once.

## 0.7.2 Smoother movement

1. Close MiraFit and open it in a dark and in a light theme. The start should have the color of the theme, without a white flash. The first start after the update can still be dark, because Android learns the theme from the app.
2. Go into a few pages in Settings and Kitchen and back. In comes from the right, back from the left. Open **Add food**: it should rise as one page.
3. In Kitchen, tap the plus and choose **New ingredient**. The sheet should slide away while the page is already there. Do the same with **Move to** in the menu of a food.
4. Open and close a meal, the sum behind the goal, and **All nutrients**. They should unfold and fold away.
5. Delete a food from its menu and tap **Undo**. The row should slide out and unfold again, and the page should not jump when the bar comes.
6. Tap the search in Kitchen and in **Add food**, and close the keyboard. The tabs should stay below it, without a stutter.
7. Pick a day in the calendar, tap the dates in Reports after going back a few weeks, and swipe on the dates and on the empty space below a short day.
8. Log a food. The bars on top of the Diary should grow.
9. Turn both wheels of an amount. Each value should be felt.
10. Press and hold a meal, a food, and rows in Kitchen, **Add food**, and a recipe. The highlight should reach both edges of the card.
11. Set **Motion** to **Off**, and then turn on **Remove animations** in the accessibility settings of Android. Nothing should move, and Appearance should say why.

`MovementTest.kt` and `MovementPartsTest.kt` look at the frames of these movements.

## 0.7.1 Clearer themes

1. Update over 0.7.0. The theme from before should still be chosen, in the app and on each widget with a theme of its own.
2. In **Settings → Appearance**, go through all themes. Look at the Diary, Goals, Kitchen, and Reports in a few of them. Cards, empty bars, fields, and selected buttons should be easy to see.
3. Choose **Wallpaper dark** or **Wallpaper light**, change the wallpaper of the phone, and come back. The colors should follow, and the widgets too once MiraFit was open.
4. In the week at the top of the Diary and in **Reports → Nutrition**, a finished day within its calorie goal should be green, also when it was close to it. Only today can be orange.
5. In **Reports → Goals**, a day above its calorie goal should be a dot.
6. In **Add food**, open a food with the keyboard up and down. **Log portion** should stay in view at the bottom. Do the same with an entry, a recipe, and a scanned product.
7. In **Goals**, type a number above 999 for the calories and the steps. The comma should come and go by itself, and the cursor should stay where you type.

## 0.7.0 The points of the review

1. In Kitchen, start a new ingredient and type a name and some numbers. Open the camera or a game that needs a lot of memory for a few minutes and come back. The text should still be there. Do the same with ticked foods in **Add food** and with a typed Quick add. Change the text size or dark mode while a form is open. Nothing should be lost.
2. In **Goals**, choose **Fixed**, and the next day or later **By weight**. The target and the deficit should be the ones from before, the date should be later, and **Reports → Goals** should start again from today's weight instead of showing you far behind.
3. Search for **strawberry**, **strawberries**, **jalapeno**, and **creme fraiche**.
4. Tick five foods and log them. They should stand in the meal in the order in which you ticked them. Swipe three foods away quickly, and tap three hearts in Kitchen quickly. All of them should be saved.
5. Type an amount with a comma, such as **1,5**. It should turn into 1.5.
6. Open the calendar in the Diary and in Reports. The week should begin on Monday.
7. Choose a backup with photos to restore and cancel. Then restore it. The pictures should be there.
8. Turn on automatic backups to a folder, move them to Google Drive, and look at Backup after the next change.
9. Ask Mira to correct an entry. With the new instructions and the inbox page put online again, the request should be accepted. Change the entry on the phone first, and it should be refused.
10. Look at Goals and at a new ingredient with the largest text and display size.

`RestartTest.kt` and `Fixes070Test.kt` cover the rest, and `OpenFilesTest.kt` opens files written by the released 0.6.18.

## 0.6.18 Scan and Indian dishes

1. In **Add food**, tap the scan icon. MiraFit asks for the camera the first time. Point at a barcode: the phone vibrates and the product comes up. Compare the numbers with the package, log it, and scan it again. The second time it says that you already have it.
2. Point at a nutrition label without the barcode in view. **Nutrition label found. Hold still.** appears, and then Google's label scanner opens. Turn the package slowly from the label to the barcode: the barcode should win.
3. Scan a product that isn't listed. Scan its label once and save it. The next scan of the barcode should find it.
4. Scan in airplane mode, from Kitchen, from a recipe, and from the **Add food** widget. Try a small, a curved, and a shiny package, and a dark room.
5. Refuse the camera. **Scan label** and **Type barcode** should still work, and **Allow the camera** should lead to Android's question or settings. **Take photo** under **Add picture** should ask for the camera too.
6. Search for **dal**, **roti**, **aloo gobi**, **rajma**, and **chicken**. Indian dishes should come first, except for chicken, where they follow the USDA foods. Log a roti and a cup of dal, and save one to Kitchen.
7. Repeat steps 1 and 6 with large text and in a light theme.

`BarcodeFlowTest.kt`, `PackageWatchTest.kt`, and `DishesTest.kt` cover the rest with made-up products. No test uses a camera or goes online.

## 0.6.18 Privacy and access

1. **S14** Open **Settings → Privacy**. It says what stays on the phone and what can leave it. In Health Connect, open the access of MiraFit and its privacy policy: the same page opens.
2. **S17** Save a backup file and restore it. Restore one from 0.6.17 or older too. Both open. Saving and opening may take a moment longer.
3. **S20** Turn automatic backups to a folder off. The copies stay in the folder. Turning them on again asks for the folder again.
4. **S21** Choose **Export all data** and upload the file to the Mira inbox. It is accepted, and Mira finds foods and meals as before. The file has no `trash` and no `weightGoal` in it.

## 0.6.18 Widgets in step with the app

1. Hide a meal in Settings and log a food in it. It should stand on **Meals** as long as that food is there, as in the Diary.
2. Tap each widget beside its buttons. **Last 7 days** should open the week in Reports → Nutrition, **Steps and sleep** the week in Reports → Health, and **Weight** Reports → Goals, or Health with a fixed calorie goal or without a target weight. All others should open the Diary.
3. Without **Readings while MiraFit is closed**, leave MiraFit closed for a little over an hour. **Today** should say from when your activity is, or show that time beside Steps when the calorie goal stays the same all day.
4. Log a food from **Usual foods** and delete it in the Diary within a minute. The widget should offer the plus again, and it should work.
5. Change the target weight and look at **Weight**. The dashed plan should go on from today's average weight, without a line that joins it to the old one.
6. Make **Today** three rows high, and then as high as it goes. Calories, macros, steps, and sleep should each say how much is done and of how much, with the numbers of the Diary. The higher one should have a line for each.
7. Turn on battery saver, don't open MiraFit, and look at **Today** a few minutes after midnight. It should start at zero.
8. Repeat step 6 with the largest text on the phone. Macros should still stand below the calories.

## 0.6.18 A calorie goal that is fixed or by weight

1. Open **Settings → Goals**. **Calorie goal** at the top has **Fixed** and **By weight**. Only one is on, and only what belongs to it stands below: the number, or the weight goal with its target, date, and deficit.
2. With **By weight**, open **Weight goal**. It has target, date, and deficit, and nothing about a fixed goal.
3. Choose **Fixed** and type another number. The Diary should show that number, and a tap on it should do nothing. The Goals line in Settings should name it. **Reports → Goals** should say that the goal is fixed, and the **Weight** widget should show only the weight.
4. Choose **By weight** again. Target, date, and deficit should be the ones from before, and the graph and the plan on the widget should be back. Choose **Fixed** once more. The number from step 3 should be back.
5. Look at yesterday in the Diary after each step. Its goal should stay.
6. In an app without a weight goal, choose **By weight**. It should ask whether to lose, keep, or gain weight, and the goal should stay until you answer.
7. Repeat steps 1 and 6 with large text and in a light theme.

## 0.6.17 A diary that can't get lost

Use MiraFit Debug with sample data.

1. Open **Settings → Backup → Save a backup file**. The passphrase is asked twice, and the button waits until both are the same. After saving, the line says **Saved and checked**.
2. Save it into a folder on the phone, with three days of meals in the Diary. The Diary and Settings should say that the backups are only on this phone. Save one to Google Drive, and both should stop.
3. Type a weight, save a backup, delete the weight, and restore the backup. The weight should be back. Then type another weight and restore again. The typed one should stay.
4. Restore two different backups, one after the other. **Copies on this phone** should list the diaries from before each, and a tap on the older one should bring it back.
5. On a spare installation, turn on automatic backups to a folder and delete that folder. After the next change, the Diary should say that the last backup failed.

Damaged files, broken entries, newer backups, and files that don't arrive are covered by `DiarySafetyTest.kt`, because they can't be made by hand on a phone.

## 0.6.17 The way to the target weight

1. Open **Reports → Goals** with a weight goal. The graph should run from the start to the target and its date, and stay the same with Week, Month, and Year. Compare the weight, the planned weight, and how far apart they are by hand. Slide a finger along the graph into the days to come.
2. Change the target or the date in **Settings → Goals → Weight goal**. The path should go on from today's average weight, and the older part should stay.
3. With an average weight more than 0.5 kg off the plan for two weeks, the Diary should show one line about it. **Look** should lead to the question. Try each answer. The question should be gone afterwards, and Weight goal should show the new deficit or date. The cross on the line should put it away for a week.
4. Choose **Adjust by itself** in Weight goal. The Diary should say what changed. **Undo** in Reports → Goals should bring back the deficit and the date.
5. While the question about the burned calories is open, no change of the plan should be offered.
6. Repeat steps 1 and 3 with large text and in a light theme.

## 0.6.16 Safer delete, trash, units, and the version page

1. Open **Settings → Version** in MiraFit Debug. This app should come first with its version, and in a preview its number, then MiraFit with the version Android shows under App info. On a phone without the other app, its line should say **Not installed**. Back should return to the end of Settings.
2. Swipe a food in the Diary slowly. The phone should vibrate and the bin turn red at about half the width of the row. Let go before that and it should slide back. Flick it quickly and it should slide back too.
3. Delete an ingredient that a recipe uses in Kitchen, with a swipe, from its page, and from its three-dot menu. Each time MiraFit should ask and name the recipe. Cancel should keep it. The recipe should keep its calories.
4. Open **Trash** with the bin at the top of Kitchen. Restore a Diary entry and a recipe with a heart and a photo. The entry should be back on its day and meal, and the recipe in Kitchen with both. Delete one item for good, then empty the trash. Both should ask first.
5. Make a backup with something in the trash and restore it. The trash should have the same items and days left.
6. Tap the amount on a wheel in the Diary and in a recipe. The number should stand level with the unit beside it, with Done below. Repeat with large text.
7. Tap a food and a recipe in the Diary. All nutrients should show below the calories and protein, one per line. Hide them, go back, and open it again. They should show again.
8. Open New ingredient. Weight, Volume, Count, and Your own should all be closed, each with **Add**, and **Save ingredient** should be gray. Type a name and tap it. It should ask for a unit. Tap **Add** beside Weight. The cursor should be in the calories, and **Save** should be gray. Type only calories and tap Save. It should say that the protein is missing and put the cursor there. Fill in the rest and save. The line should say 100 g with a tick.
9. Tap **Volume** and type only calories. The other numbers should be worked out in gray. Tap **1 cup**, choose ⅓ and mL, and go back to 1 cup. Scroll the page with a finger on the amount. Nothing should change. Save, then add a **Count** and a unit of **Your own**. With a half-filled one, **Save ingredient** should not be offered before it is saved or canceled.
10. Tap 1 cup in the list, change it, then remove it and use Undo. Change the calories of 100 g. The worked-out numbers of the cup should follow, the typed ones should not.
11. On the page of a saved ingredient, open 1 cup to see its nutrients. Tap **Add or change units** and change a unit that a meal and a recipe use. The meal should keep its calories, and the recipe should have new ones. Remove a unit that a recipe uses. The page should name the recipe, which keeps its old numbers.
12. Scan a label without a readable amount. The amount should be open and asked for. **Save ingredient** should only appear after the numbers are saved.
13. Move, copy, and add a food. No date after today should be offered. If a food is on a later day, today should start with a line about it. Its page should move and delete it.
14. Open **Reports → Nutrition → Week**. **Daily average**, meals or foods, and **Days** should come first, and the graphs after them. Compare **Daily average** with the days by hand, leaving out today. Every graph should have a goal line, and the bars should have the colors those days have in the Diary.
15. Below **Daily average**, switch between **Meals** and **Foods** and pick Protein. The shares should add up to about 100%. A tap should open the nutrients.
16. Under **Days**, open yesterday, switch **Count in averages** off, and check that the average changes. **Open in Diary** should show that day. Repeat in Day, Month, 3 mo, and Year.

## 0.6.16 Corners

1. Look at the plus button in the bottom bar, in a dark and a light theme. It should be clearly rounder than the other buttons.
2. In Settings → Appearance, slide **Buttons** and **Cards** slowly from end to end. The page should follow at once, with a light tick at each size, and scrolling the page should not move a slider by accident.
3. Set both to 12, then both to 1. Each time, open the Diary, Kitchen, Add food, New ingredient, Reports, a menu, and a sheet. No text or icon should be cut off, and the plus button should not change.
4. Close the app fully and open it again. The sizes should be kept. **Reset** should bring back 3 and 6 and then disappear.

## 0.6.16 Goals that follow what you burn

1. In Settings → Goals, tap **By weight** and choose **Lose**. Open **Weight goal** below it. Type a target weight, then pick a date. The deficit should follow each time. Change the deficit. The date should stay and the target weight should follow. Try a deficit that is far too high for a date in a year. It should be refused.
2. Go back to Goals. The first card should show the target, the date, and the deficit, and no sum of today's calories.
3. Open the Diary. The same goal should stand in the card at the top. Tap **Daily goal** or its number. The sum should open below the calories eaten and add up to the goal. Compare rest and activity with the watch. It should stay open on the day before, and be closed after leaving MiraFit and coming back. With a fixed goal, nothing should happen. Walk for a while, sync the watch, and open the Diary again. The goal should be higher.
4. Open yesterday and a day from before the change. Yesterday's goal should be the fixed one from before.
5. Turn **Macros follow the calories** off and on. The numbers you typed should come back.
6. Set goals for steps and sleep, below the calories in Goals. The Goals line in Settings should name both. Below each field stands how far today is. Reports → Health should show both as a line.
7. Open Reports → Goals. The weight should be drawn against the plan. In the calendar below it, count the days met by hand for one week. Leave a day out and count it again.
8. Turn off the watch's access to total calories in Health Connect. Goals should say that the goal stays at the last fixed one.
9. Save a backup, change the plan, and restore the backup. The plan should be back.
10. On a day without food, tap each meal. It should open and close, and offer yesterday's meal only if there was one. Tap **Record fast**, then **Undo**, then **Record fast** again. The calendar in Reports should count the day as met once it is over. Log a food on that day. The fast should be gone.
11. Look at Activity as **Grid** and as **Row**, with goals for steps and sleep. The goals should be easy to tell from the readings.
12. Repeat steps 1, 3, 7, 10, and 11 with large text and in a light theme.
13. Open Settings → Health Connect and press **Manage permissions**. Health Connect should open. On a day without sleep from last night, the page should name the newest night and its app. Compare it with Data and access → Sleep in Health Connect.

## 0.6.16 Home screen widgets

1. Open the list of widgets on the home screen. MiraFit should have eight, each with a picture and one line about it. Place all of them.
2. Compare **Today** with the Diary. Calories, goal, macros, steps, and sleep should be the same. Compare **Last 7 days** with Reports and **Weight** with Reports → Health.
3. Make each widget as small and as large as it goes, also with large text. No words should be cut in the middle of a number, and nothing should overlap.
4. Tap the plus beside a food on **Usual foods**. It should say **Added** and offer **Undo**, and the calories left should drop on every widget. Open the Diary, where the food should be on today's meal. Go back and tap **Undo**. Log one again and wait for a minute. Undo should be gone.
5. Do the same while MiraFit is open beside the home screen or in split screen. The Diary should show the food at once.
6. Tap the search, the scanner, and Quick add on **Add food**, each time with MiraFit closed and with it open on another page. Leave something half typed first. MiraFit should ask before it goes.
7. Change the theme and the corners in **Settings → Appearance**. Every widget should follow within a second or two. With **Follow phone**, switch the phone between light and dark.
8. Press and hold a widget and open its settings. Give it another theme, the corners of the phone, and a see-through background. Only that widget should change, and it should stay so after a restart of the phone.
9. Allow **Readings while MiraFit is closed**, walk for a while without opening MiraFit, and look again after half an hour. Then take the permission back in Health Connect. The widget should say from when its readings are.
10. Leave the phone over 10 AM, noon, and midnight. **Usual foods** and **Add food** should move on to the next meal, and **Today** should start at zero.

The pictures in the list of widgets are fixed ones, in the look the app starts with. When that look changes, run `WidgetDrawingTest`, look at `app/build/previews/widget_*.png`, and copy them to `app/src/main/res/drawable-nodpi/`.

## 0.6.15 Units, editing, one look, and kept places

1. Look at buttons, fields, chips, food pictures, cards, dialogs, menus, and the bottom sheets in a dark and a light theme. Buttons and boxes should have barely rounded corners and cards slightly more.
2. Open every tab and page. Titles should stand at one height, and the Back arrow, titles, cards, and page-level text buttons should start at the same left edge.
3. In cards, compare the left edge of headings, text buttons, and fields, and the right edge of numbers, arrows, plus signs, and hearts.
4. Open New ingredient, Quick add, and Reports → Log weight. The keyboard should open in the first field. Press Enter through each form. The last field should close the keyboard. In New ingredient, the name closes it too, because no unit is open yet.
5. Open Kitchen, Add food, Settings, and Health. The keyboard should stay closed until a field is tapped.
6. In Settings → Goals, tap Calories and press Enter. The next number should be selected, so typing replaces it.
7. In the recipe builder, open Total weight. The keyboard should open on the number, and Enter should close the dialog. The simulated tests cannot open a dialog with a text field.
8. Set Android's font size to large and repeat step 2.
9. Tap the date in Add food, Move to, Copy to, Log weight, and Manual entries in Health. The calendar should open each time. Pick a day, then use Today. Add food, Log weight, and Manual entries should not offer days in the future.
10. Delete a recipe from its page, from its three-dot menu, and with a swipe. It should go after the question, and Undo should bring it back. A meal that used it should keep its calories.
11. In Settings → Goals, change Calories and go back before doing anything else. The Diary should use the new number. Empty the field and tap another one. The earlier number should come back.
12. Rename a meal, and hide another right after it. Both should stay after a restart. A name that another meal has should show a note and not be saved.
13. Move a food and copy a food from its three-dot menu. A sheet with the date and the meals should open over the Diary, and a tap on a meal should finish it. The meal the food is in now can only be picked for a copy or on another day.
14. Leave a new recipe with only a name. Swipe it away under **Not saved yet** in Kitchen and bring it back with Undo.
15. Swipe an ingredient away in Kitchen → Foods and bring it back. Delete a saved USDA food from its page, then find it under USDA search and save it again.
16. In New recipe, the picture should be as tall as the name field and line up with it, also with large text. There and in New ingredient, use **Add picture** with **Take photo** and **Choose photo**, and remove the picture. Saving should not ask about a photo.
17. In New ingredient, tap **Weight** and fill in 100 g. Its line should say "Also in oz". Tap **Volume**, give 1 cup only its calories, and save it. The rest of the cup should be worked out. No line should start with "=".
18. Open a saved ingredient, tap **Add or change units**, and add 1 cup to it. Its calories for 100 g should not change. Add it to a recipe. It should start at 100 g, and the unit wheel should show only g, oz, cup, mL, fl oz, tsp, and tbsp. Cup should start at 1, with ¼, ⅓, ½, ⅔, and ¾ above it. Tap the amount and type 0.22.
19. Swipe a food slowly in the Diary. A bin should appear beside the row, gray at first and red once the phone vibrates. Let go before that, and the row should slide back. Let go after it, and the rows below should move up. Repeat with App motion set to Off.
20. Look at Add food and a day in the Diary. Recipes should say "Recipe" at the right end of the row, and ingredients nothing.
21. Open an ingredient that a recipe and an earlier meal use, tap **Edit**, and change its calories. The earlier meal should keep its calories, and the recipe should have new ones. Tap Undo, and both should be as before. Then change only its name. The earlier meal should show the new name.
22. Edit a recipe that is high in Frequent. It should stay there, with its heart and its last amount.
23. In Health, type steps for a day that also has a synced reading. The Diary and Reports should show the typed number. Empty the field and save. Both should show the synced one again. Compare today's total burned in the Diary and in Reports → Day.
24. With at least three days of meals and automatic backups off, the Diary should start with a line about the backup. **Back up** should open the Backup page. The cross should hide the line. After **Save a backup file**, the line should stay away for a week of meals.
25. In Kitchen, scroll down in Foods, open one, and go back. The list should stand where it was. Do the same with a search, and by switching tabs. In Reports, choose Month and Nutrition, switch tabs, and return. Tap the tab you are in to go to its top.
26. Open Health Connect from the Diary, from Settings, and from the end of Reports → Health. Back should return to each.
27. Open a recipe in Kitchen and tap **Log portion**. Add food should open with the recipe selected, your meals without the hidden ones, and a date that opens the calendar. In the Diary, tap a food and **Replace food**. The lists should be those of Add food.

## 0.6.14 Review fixes

1. Leave the Diary open over midnight, or open the app the next morning without closing it. It should show the new day. An earlier day that was chosen on purpose should stay.
2. In Settings → Backup, restore a backup. **Undo the last restore** should appear and return the earlier diary.
3. Quick add calories only. Protein, carbs, fat, and fiber should keep their amounts and say "+ 1 item unknown". In Reports → Nutrition, the average should say how many days it uses.
4. Select a food in Add food and press Back. The app should ask first. Repeat with a quick entry and a half-filled new ingredient. With nothing filled in, it should not ask.
5. In Kitchen, tap **+ → New ingredient**. Add 100 g, then 1 cup, each with its nutrition. Save, then log the food by cup, tablespoon, and ounce, and compare the calories.
6. Start a recipe, leave it, and find it under **Not saved yet** in Kitchen.
7. Check the source under each reading in Reports and Health. No package names should show.
8. Search for **skim milk powder**. Only USDA entries should appear. The coffee recipe should keep its calories.
9. Open the amount of a chicken drumstick, boneless chicken thighs, and rice. Only the drumstick should ask about bones or peel.
10. In a food with spoons and cups, change the unit. The wheel should start at 1, or at 100 for g and mL, and go back to the earlier amount with the earlier unit.
11. Set Android's font size to large and check Add food, a recipe page, and the themes.

## 0.6.14 Recipes in grams, photos, and Health

1. Open a recipe that was logged before. Its page should show nutrition for 100 g and what the whole recipe makes. Log 250 g and compare the calories by hand. Earlier entries should keep their numbers.
2. Edit the same recipe, open **Total weight**, and type the weight of the finished food. The calories per 100 g should follow. Empty it again and check that "About" returns.
3. Start a new recipe. The keyboard should be open on the name. Press Enter and check that the ingredient search opens.
4. Add a new ingredient with 100 g, then 1 cup. Its page should name oz under the first, and mL, fl oz, tsp, and tbsp under the second. Log it in one of those units.
5. Tap the picture of a recipe and of an ingredient. Choose an icon, take a photo, and choose a photo from the phone. The picture should change in Kitchen, the Diary, and Add food.
6. Save a new ingredient and a new recipe. Saving should not ask about a photo. Scan the front of a package and check that its photo can be used.
7. Make an encrypted backup with a photo in use, remove the app's data on a spare device, and restore. The photo should return.
8. Open Health Connect from the heart. Press Sync now, Import, and Manage permissions. Type a weight and a night for an earlier day, save, and check both in Reports. Undo it.
9. Look at every Reports chart in Week, Month, 3 mo, and Year. The text below should say only what belongs to that chart.
10. Compare the icons of MiraFit and MiraFit Debug on the home screen.

## 0.6.13 Reports and averages

1. Open Reports → Year twice, closing the app in between. The first time, charts should fill one after another. The second time, they should appear at once. Note how long each takes.
2. Revoke one Health Connect permission and reopen Reports. That chart should lose its synced readings. Grant it again and confirm they return.
3. Tap Actual and Average inside several charts, in each period and in Nutrition. Both start on, either can go off, the last one stays on, and other charts don't change. Calories burned has Total, Active, and Average. Day has no Average button. Week and Month show a flat average, and 3 mo and Year a 7-day line. In Year, Actual alone shows only the monthly bars.
4. Compare one Week average with the daily values by hand, leaving out today. Exclude a food day and confirm the calorie average changes.
5. Compare the change shown under an average with the same days one period earlier. A chart with few earlier readings shows no change.
6. Scroll down in Health and Nutrition. The period and dates should stay at the top, and the arrows and swipes should still work there.
7. In Nutrition → Month, Days should list 7 days, with a button for the rest.

## 0.6.13 Adding ingredients to a recipe

1. In Build recipe, tap Add ingredient and search for egg. Tap plus. The food stays in the list with a tick, and the ingredient count, calories, and protein show at the bottom. Tap the tick to take it out.
2. Clear the search. Added ingredients come first, then Frequent, Recent, Recipes, and Favorites. Add one without typing, then change its amount and confirm it is not added twice.
3. Scan a label from the search. After saving, the search is still open with the new ingredient ticked. Tap Done and save the recipe.
4. Edit a recipe that another recipe uses. The other recipe should not be offered as an ingredient.

## 0.6.13 Swipe to delete and page edges

1. In the Diary, swipe a food left and let go once the phone vibrates. It should disappear with an Undo, and the day should stay. Undo it. A short swipe should spring back.
2. On an earlier day, swipe right on a food for the previous day, and left on the calories card for the next day. Neither should delete anything.
3. In the recipe builder, swipe an ingredient left and undo. It should return to the same place. Repeat with a selected food in Add food and a recipe in Kitchen.
4. Open Build recipe with gesture and three-button navigation. Save recipe should sit fully above the bar, with and without the keyboard having been open.
5. In Kitchen, compare the gaps on each side of the heart in Recipes, and check that the hearts line up in Favorites.

## 0.6.13 Diary Activity card

1. Tap the title, each reading, the burn bar, and an empty part of the card. Each tap should open Reports on the week ending that day.
2. Tap the heart. Health should open. The heart's right edge should line up with the text of the calories card.
3. Type a night under Manual entries, save it, and check it in the Diary and in Reports.

## 0.6.13 Diary day pages and week strip

1. Swipe right for the previous day and left for the next. The page should follow your finger with the other day beside it, and a short drag should spring back. Swipe left on Today and confirm it stays. Scroll down first and check that vertical scrolling still works and the position is kept.
2. Drag and flick the week strip. It should glide, rest on whole days, and stop at Today without changing the open day. Tap a day several weeks back and confirm it slides in once.
3. Scroll the strip away, then swipe the page. The strip should return to the selected day.
4. Drag from the selected day along the strip. Each day should open with one light vibration, and the color should change at once. Repeat from another day after pressing it for a moment. Rest your finger at the left end and confirm it keeps going, slowly at first, and stops when you lift. A quick swipe should only scroll.
5. With Health Connect allowed, swipe back three days at a normal pace. Activity should already be filled for days nearby, and returning to a day should not show dashes again. Tap the heart, then Sync now, go back, and check that the Diary agrees.
6. Set App motion to Reduced and Off. Days should snap into place without sliding.

## 0.6.13 Health Connect setup

1. Open MiraFit without Health Connect access. The offer should appear over the Diary. Choose **Not now**, relaunch, and confirm only the line in Activity remains.
2. Press that line. Android should ask for all six metrics, sleep included, and older history. Note whether older history is on a second screen. Allow everything and confirm the import starts by itself.
3. Compare the oldest date and a few days with Health Connect. Manual weight and sleep must be unchanged. Import again and confirm nothing new is added.
4. Switch to another app during an import and return. It should continue.
5. Press **Undo** on the result and confirm only the imported readings disappear.
6. Remove all access in Health Connect and reopen MiraFit. The offer should appear once more. Refuse access twice, press again, and confirm the Health Connect settings open.

## 0.6.13 Label scanning

1. In Kitchen, tap **+** and **Scan nutrition label**. Google's scanner should open. The first use needs internet to download it. Photograph a flat label and compare all five values and the serving amount.
2. Repeat with a curved can or bottle, a tilted photo, and a small label. Note which values are missing or wrong.
3. Scan a label with two columns. Two buttons should appear, and the chosen one should fill the fields.
4. Scan a label with "less than 1g". The field should show 0.5 and the message should say so.
5. Close the scanner without a photo. **Use the phone's camera app** should appear and work.
6. Use **Choose photo** with a label picture from **Gallery** and from **Files**. Files should not open the folder of the backups. With **Always use this**, it should open right away the next time, until you change it in **Settings → Appearance**.
7. Edit a value, scan again, and check that **Keep edits** keeps it.

## 0.6.12 Reports

1. In Reports → Health, open Day, Week, Month, 3 mo, and Year. Each should end today with Later turned off. Go back two periods and return with Later, then with a tap on the dates.
2. Swipe right for the previous period and left for the next, starting outside a chart. The page should slide without a jump or a flash of empty charts. Swipe left on the current period and confirm it springs back. Vertical scrolling should still work.
3. Compare **Total** for today with Health Connect in the morning and again in the evening. It should grow through the day and never start at a full day of resting burn. Check that the Diary shows the same total.
4. Total is selected above Calories burned. Tap Active to leave only the orange bars and rescale. Tap Total to return.
5. Slide along each chart. The date and value should appear above the finger with a light vibration at each new reading, and the period should not change.
6. Select an earlier Diary date, then tap the Reports tab. It should open on today. Tap Activity on that same Diary date and confirm the week ends on it.
7. Switch Settings → Diary and Reports → Dates in Reports to Calendar, relaunch, and confirm the week starts on Monday and stops at today.

## 0.6.10 Diary and Health Connect

1. Check the shorter burn bar in both Activity layouts. Open Health Connect from Activity and Settings, including when Activity is Off.
2. Log food and confirm there is no Undo prompt. Use the food menu to edit, move, copy, and delete. Verify calories and portion on the destination meal. Undo a move and a deletion from the notification.
3. Check the quantity and add controls in both the food search results and Selected foods at normal and larger font sizes.
4. Open Year in Nutrition, Weight, and Activity. Navigate to the prior year and back. Confirm the year and the metric names.
5. Import history with and without permission to access older data. Compare the oldest and newest dates against Health Connect on the Galaxy. Keep existing manual readings, retry the import to confirm it does not duplicate days, and verify a missing or failed metric is reported accurately.

## 0.6.9 Diary on the Galaxy

1. In the two-row layout, check that the burn track lines up with the Total burned value and sits above the second row. In Row, check that the track and its caption sit beneath the four readings.
2. Swipe right from Today to Yesterday, then left to Today. Swipe left again and confirm the date stays on Today. Repeat with the week strip hidden.
3. Change a layout preference and verify no Undo appears. Delete a test diary entry and undo it from the notification. Change tabs after another data edit and verify Undo does not follow you.

## 0.6.8 Diary follow-up on the Galaxy

1. In OLED Black and with larger text, verify the Activity title fits and the four values line up. Test both layouts with live data.
2. Compare total and active calories from Health Connect. With both values, check the orange active and blue passive split. With only total burn, check the blue total and the remaining gray track. Tap Total for the source and meaning of the colors.
3. Change the Diary layout and week-strip preference without a preceding diary edit. The header should have no Undo action. With an earlier diary edit, undo that edit and confirm the preference stays saved.
4. Swipe right for the previous date and left for the next, with and without App motion. Check the Sleep tile with permission missing and after granting it. Compare the selected wake date with the same session in Health Connect. Verify the manual duration survives a relaunch.

## 0.6.7 Diary on the Galaxy

1. Toggle Off, Grid, and Row in **Settings → Diary and Reports**. Check the four values, compact layout, large-text fallback, and activity details in a light and a dark theme.
2. Compare a day with active and total calories in Health Connect. Check the burn split and the remaining time on today. Pick a past day and verify there is no remaining-day segment. Compare the displayed source, ensure missing readings are clear, and confirm the totals against the data the Galaxy receives.
3. Toggle **Show week strip** off and relaunch. Open the date picker with the calendar button. Swipe left and right over nutrition and meals to move one day. Vertical scrolling and removing an entry with its trash button should still work.
4. In **Reports → Nutrition**, check automatically included past logged days, an unlogged day and today's log. Take a partial day out of the averages under **Days** and put it back. The day should remain visible, while averages update.

## 0.6.6 data safety

- Automated tests restore an encrypted meal backup into a fresh Room database, verify startup recovery for malformed data, and check that an archive failure leaves the original diary in place.
- On Android, install MiraFit Debug beside MiraFit. Open both and verify they have separate diaries. For a standard update, compare the old and new APK package IDs and signer fingerprints before tapping Update. Verify the meals, recipes and goals after the update.
- On the Galaxy, save an encrypted meal backup to Google Drive and confirm the file is available off the phone. If using automatic Drive backups, check a new backup and its verified time after a diary edit. Restore that file on a clean emulator or spare device with **Settings → Backup → Restore from a backup**. Compare meals, recipes, quantities, favorites and goals. Meal backups omit health readings. Use the separate health export if you need local health history.
- In an isolated test installation, verify Retry, the encrypted recovery export, the restore preview, and the previous-copy export after a restore. Keep the real diary on the Galaxy during these tests.

## 0.6.5 on the Galaxy

1. In Settings → Diary and Reports, try **Off**, **Grid**, and **Row**. Reopen the app and confirm the choice persists. Test the row at large font sizes.
2. Read Steps, Sleep, Workout calories and Total burned on a recent completed day. Tap the heart to check each source. Compare that specific day in Health Connect, Zepp and Google Fit. Grant and revoke one metric permission and check its message. Test overnight sleep and a recorded workout.
3. Open Reports → Nutrition. Check Day, Week, Month and Custom. Tap a plot to inspect a day. Check that partial food logs remain visible and are excluded from the complete-day averages.
4. In Reports → Weight, log a weight, edit the same date and confirm there's one reading for it. Enter a second date within seven days and check the average. Existing activity readings should remain intact.
5. Check the recipe title hierarchy, one scanner per search state, and adding from the pinned SwiftKey search. Back and Done should preserve the draft.

## 0.6.4 device checks

1. Open Settings and Reports. Compare Off and Day with the longer labels. In Kitchen, open the center + and compare all three action buttons.
2. Open a one-ingredient recipe and one with many ingredients. Verify Add ingredient stays above the total. Tap it with SwiftKey, scroll the results, add ingredients with + and press Done or Back. Verify the dock returns and the recipe keeps the selected ingredients.
3. Search for a USDA food you haven't saved. Use it in a recipe and the Diary. Verify both portions after relaunch, and confirm the food only appears in Kitchen Foods if you tap Save to kitchen. Previously saved USDA foods should still be visible.
4. Open a brewed coffee portion. Swipe both wheels, set 240 mL and then 1 cup, and verify that both have the same nutrition. Tap the centered amount and type 137 mL. Repeat with a food that only supports grams and an item with an edible percentage.
5. Tap the Health icon. Check the state and last-check time. Grant steps only, return, then grant additional permissions and check for updates. Confirm source and date against Health Connect. Deny one permission and verify the corresponding row explains the missing access. Verify that an authorized metric with no available records is described separately.

## 0.6.3 device checks

1. With SwiftKey, open Kitchen and type eg. The title, filters and bottom navigation should disappear while typing; the search field stays on top and scrolling results fill the region immediately above the keyboard. Hide the keyboard; the top heading, filters and navigation should return. Repeat in dedicated USDA search.
2. Open Diary → Add food. The page should fill the display under the status bar, without the rounded floating panel or gray band. Check the gap between search and flat Frequent/Recent/Recipes/Favorites tabs. Tap Favorites and confirm its underline and selected results.
3. Tap a food quantity, check that Back is on the left and that the header and food name have clear separation. Use Android Back and the header Back control; both should return to the same Add food selections. Add a portion, log it and verify once.
4. Open the keyboard in Add food; the empty disabled footer and extra meal header should hide. Clear the search, hide the keyboard and confirm the meal/date and browse controls return.
5. Repeat on one light and one dark theme and at larger text size. This is a real-device acceptance check; synthetic insets cannot reproduce every SwiftKey/Samsung setting.

## 0.6.2 device checks

1. Open Add food without a query. Verify the Favorites chip is fully visible, along with Frequent, Recent and Recipes. Increase the phone's font/display size temporarily; chips should reflow rather than clip. Try a long meal category and a quantity such as large apple.
2. In Settings → Appearance choose Subtle. Tap between tabs, open/close Add food, open a quantity, and return. The motion should be quick, not a blocking transition. Tap an ingredient several times and check the selection count and totals. Try Reduced, then Off. Relaunch the app to check preference retention. Platform-native motion follows Android's animation settings.
3. Search eg (eggplant is a legitimate prefix result); verify that eggplant is never shown with the egg artwork. Try eggp, two foods, and Review selected foods. Check that the selected quantities survive.
4. Check Diary title/date/Undo and the navigation bar at narrow display sizes. Real Galaxy frame pacing and keyboard/IME rendering require a physical-device check.

## 0.6.1 acceptance checks

- In Diary, Kitchen and a new recipe search **egg**. The saved egg should be under Your kitchen; fresh raw and common cooked USDA eggs under USDA foods. Eggplant and eggnog should not appear for egg. Egg-containing dishes and less common preparations are available under Other USDA matches.
- Search **e**, **eg**, **eggp**, then **eggplant**. Confirm prefix matches, correct icon and no egg icon on eggplant, egg rolls, egg noodles or eggnog.
- Switch browse chips before searching, clear the search and confirm browsing returns to the previous chip. Check the same quantity and Add behavior remains in Diary and recipe search. Kitchen keeps favorite and delete actions. Catalog results can be used directly or added with Save to kitchen.
- Check Show more and expand/collapse Other USDA matches. No catalog entries are deleted or silently merged. Search a known exact USDA FDC ID to access a particular entry.
- Confirm that Daylight and the chosen dark theme still display the approved bottom tab highlight and intake bars. Previous saved data should remain unchanged.

## Galaxy checks (physical device required)

1. Back up important existing data. Extract the ZIP, open the signed APK over the real tracker (MiraFit), and choose Update. Do not uninstall. Check your existing diary, saved recipes, preferences and selected theme.
2. In Kitchen, tap + → New recipe. Name a recipe. Tap Add ingredient. The search should move to the top above results and the keyboard should open. Type e, then eg, then egg. Results should show immediately from the first character, with no arbitrary suggestions when cleared. Check that the search stays visible while scrolling with the Samsung keyboard on screen. Tap Done; additions should remain. Press Back, reopen the new recipe and confirm the draft is restored.
3. Tap a quantity chip for an apple; switch between grams and a size, confirm the equivalent calories don't jump, and choose two apples before adding. Add eggs and cashews by count; check that grams are offered where the conversion is known. Tap + on another ingredient; no second Add confirmation should be needed.
4. Save a one-serving test recipe, add it inside another recipe, log the parent, edit the child, and verify the old diary entry is unchanged while the next parent portion reflects the new recipe. Try deleting a recipe and undoing the change.
5. In Kitchen, try an actual English package label with the camera and gallery. Check the serving basis, all nutrients, bold name and plain details. Edit the name, scan a partial label again, and check the prior values. Confirm and save a new ingredient inside a recipe, then leave the recipe unsaved. The ingredient must remain in Kitchen. Check a duplicate warning. Do not rely on unreviewed OCR.
6. Log multiple foods in Diary, check their quantity chips, total, date and meal category, repeat a meal and undo. Inspect Reports by meal, day, week and month. Tap through the Daylight and dark themes; colors and navigation should remain unchanged.
7. Open Health Connect with the heart and type readings under Manual entries. Sync Zepp and compare the same dates in Health Connect and MiraFit. Retry an import; the same readings should not double. Live watch access, permissions, camera/OCR accuracy and keyboard rendering require this device check.
8. If you use backups, try a test encrypted backup and restore preview. Verify the chosen folder and passphrase before relying on it. Keep another secure copy off your phone. Check optional Google Drive authorization separately.
9. For Mira, use **Export all data** in Settings → Backup and share only through your private inbox if you choose. Start with a synthetic test meal request, confirm the date and amounts, apply once and open it again to check replay protection. Upload a fresh export and verify acknowledgment. Live end-to-end exchange, optional Google setup and automatic sync remain open.
10. If using your own separate package signed on Windows, follow the [build and release guide](BUILD-AND-RELEASE.md#build-variants-and-signing) and reuse your existing key. Do not share the key or passwords.

## Automated coverage

`./gradlew testDebugUnitTest lintDebug assembleDebug` runs 417 Android tests and lint. GitHub runs the same for every pull request and for `main`. The tests use a simulated Android (Robolectric). They cover:

- nutrition, portions, units, recipes inside recipes, and earlier versions of foods,
- search and label reading,
- the Diary, Kitchen, Reports, Settings, forms, Undo, Trash, and navigation,
- goals that follow the burned calories, the weight path, the weekly look at the plan, fasts, and corrections,
- backups, copies, damaged diaries, backups of newer versions, and what the open export leaves out,
- diaries and backups written by released versions, which must open unchanged,
- readings, sources, time zones, and imports from Health Connect,
- requests from Mira, and the facts and layouts of the widgets.

`python mcp/test_server.py` checks the six tools of the local adapter, and `node inbox/check.mjs` the seven tools of the inbox.

Only a phone can show the camera and scanner, Samsung's keyboard and home screen, Google's sign-in, live readings from a watch, an update over the signed app, and a restore on another phone. The lists above are for that.
