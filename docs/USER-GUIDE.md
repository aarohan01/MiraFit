# MiraFit user guide

- [Install and update](#install-and-update)
- [Getting around](#getting-around)
- [Diary](#diary)
- [Add food and search](#add-food-and-search)
- [Portions and units](#portions-and-units)
- [Recipes and ingredients](#recipes-and-ingredients)
- [Scan a package](#scan-a-package)
- [Goals](#goals)
- [Activity and About me](#activity-and-about-me)
- [Reports](#reports)
- [Health Connect](#health-connect)
- [Widgets](#widgets)
- [Settings](#settings)
- [Backups and recovery](#backups-and-recovery)
- [Mira](#mira)
- [Where the nutrition comes from](#where-the-nutrition-comes-from)

## Install and update

MiraFit needs Android 14 or newer. Extract the release ZIP, open the signed APK, and tap **Update**. The diary, recipes, goals, and settings stay. An update must have the same signature as the installed app. If Android asks you to uninstall first, cancel, because that would delete the diary. If you installed the separate `dev.mirafit` build with a key of your own, follow the [Windows signing steps](BUILD-AND-RELEASE.md#build-variants-and-signing).

**MiraFit Debug** is the preview app. It installs beside MiraFit and has a diary of its own. **Settings → Version** shows which version of each is on this phone. Previews count from 1 again with every new version, as in "0.6.16 · Preview 1".

A backup made with a newer version should not be restored in an older one. Older versions drop what they don't know, such as weight goals or Trash.

## Getting around

The bar at the bottom has Diary, Kitchen, Reports, and Settings. The active tab has a solid icon and a short line under its label, in the accent of your theme. Tap the tab you are in to go to the top of its page. While MiraFit is open, each tab stays as you left it, with its list, search, and period.

The plus in the middle logs food. In Kitchen it makes a recipe, adds an ingredient, or scans a package.

Pages that open over a tab have a Back arrow on the left or a cross on the right. Android's Back does the same and keeps the food you have selected.

## Diary

### Days

- Swipe right to go back a day and left to go forward. The page follows your finger and stops at today.
- Swipe the week strip to look through earlier days, and tap one to open it. To move from day to day, drag along the strip from the selected day, or press another day for a moment and then drag. Hold at the left end to keep going back. The first of each month shows the month's name.
- The calendar button opens the date picker, also when the week strip is hidden. Wherever a form shows a date, the arrows go one day back or forward and a tap on the date opens the calendar.

### Meals

- Tap a meal to open or close it. An empty one offers to repeat that meal from yesterday, if there was one. The plus beside it opens Add food.
- **Quick add** logs calories without a food. It can also repeat all of yesterday's meals.
- Swipe a food left to delete it, or open its three-dot menu to edit, delete, move, or copy it. Pull it about half its width, until the phone vibrates and the bin beside the row turns red. A quick flick slides back.
- Move and copy open over the Diary. Pick the date if it changes, then tap the meal. The portion and its nutrition stay as logged.
- To do something with several foods, hold one until it gets a tick, then tap others, also in other meals of that day. Hold a meal to select all of it, and hold it again to take all of it out. A tap on a meal still opens and closes it. The bar at the bottom shows how many are selected, with their calories and protein, and has **Copy**, **Move**, **Delete**, and **Make recipe**. Its cross or Back ends it. Swipes do nothing meanwhile. One **Undo** brings everything back.
- **Make recipe** opens a new recipe with the selected foods filled in. Give it a name and save it. A food you selected twice becomes one ingredient with both amounts, and a food you edited since counts as it is now. Foods from Quick add have no weight, so weigh the finished food if you want to log the recipe in grams. The Diary stays as it was, unless you tap **Replace in diary** after saving. Then the whole recipe takes the place of those foods, in the meal that had most of their calories. If you leave the recipe without saving, it waits in Kitchen under **Not saved yet**.
- To swap a food for another, tap it and choose **Replace food**. The same page shows all its nutrients, one per line.
- **Undo** appears for a few seconds after delete, move, and copy. What was deleted stays in **Trash** for 30 days.
- Food can be on today or an earlier day. If an older version put some on a later day, today starts with a line that leads to it. Move it from there, or delete it from its menu.

### Days without food

**Record fast** stands below the meals of a day without food. A fasted day counts as 0 kcal eaten in averages and in the calendar of Reports. An empty day that isn't recorded counts for nothing, because MiraFit can't know why it is empty. **Undo** takes it back, and so does logging food on that day.

### Activity

Activity shows steps, sleep, active calories, and total calories burned for the day. Choose **Off**, **Grid**, or **Row** in **Settings → Diary and Reports**. Row uses two lines when the screen is narrow or the text is large.

- When you open MiraFit, Activity and your calorie goal start with the last readings and their time. New ones come in together a moment later, and the numbers count to them. The first time you open it on a day, steps and calories are a dash until they are read.
- A tap anywhere on Activity opens **Reports → Health** on the week that ends with that day. The heart opens Health Connect.
- Burned calories are [MiraFit's own count](#burned-calories) from the day on that it knows your height, birth date, and sex. Before that day, and until then, they are the numbers of Health Connect. Reports marks the day.
- In the bar under the burned calories, orange is active burn, blue is the rest of the total, and gray is the part of today still to come. It shows recorded energy and predicts nothing. When active and total come from different sources, the split is marked as estimated.
- If a reading is blank, tap the heart and then **Sync now**, or type it under **Manual entries**.
- If a detail for the count is missing, a line under the readings names it and opens [About me](#about-me).

### Burned calories

MiraFit counts what you burn itself. It takes rest from your [formula](#resting-calories), for the part of the day that has passed, and adds the active calories of your apps. Your watch goes first:

1. Workouts you added by hand count for their minutes.
2. The calories that the watch shares count as they are. Zepp shares them only for workouts and longer walks.
3. All its other steps get calories from your weight and height: about 0.57 kcal for each kilogram and kilometer, which is the average of 18 studies, with a step of 0.414 times your height. Until MiraFit knows both, it takes 70 kg and 170 cm.
4. The phone counts by its steps in the same way, but only in blocks of 10 minutes in which the watch had neither steps nor calories. Its own calories don't count, because they are the same for every weight. When the watch sends its steps later, they take the place of the phone's.

So nothing counts twice. The part from steps is an estimate, which can be about 17% off. Movement without steps, such as weights or cycling, only counts when the watch recorded it as a workout or you add it.

- The count starts by itself on the first day it can be worked out. Days before it keep their numbers and their goals, and a dotted line in Reports marks the day.
- A finished day is saved with its count, so a new weight or another formula never changes it. For three days, movement that the watch sends late is still added. When an update of MiraFit changes the rules for movement, the days since the start are counted once more, and keep their rest.
- **Settings → Activity** holds all that belongs to it: what you burned today, **Resting calories**, the order of the apps for **Active calories**, and **Burned calories**.

The page **Burned calories** compares the count with the numbers of Health Connect, for any day and for the average of the last 14 finished days. Below, you see what each app brings, and how much of it is worked out from steps. Some apps share totals with rest in them. Those are left out, and a line says so.

**Add a workout** is for one that your watch didn't record. Choose the kind, the start, and the minutes. The calories follow the last recorded workout of that kind, or else your weight, and you can type your own. It replaces what the apps have for those minutes. Tap an added workout to change or delete it.

A calorie goal [By weight](#goals) goes by this count too, from the first day on that there is one. The days before keep their goals, and a correction from your weight starts at 0, because it belonged to the other count. After four weeks, MiraFit checks the goal against your weight. A **Fixed** goal isn't affected. The sum behind **Daily goal** in the Diary says for each day whether rest and active are MiraFit's count or from Health Connect, or go by your manual entries. A total that you type for today counts at once, as what you burned so far.

## Add food and search

Diary, Kitchen, and recipes search the same foods: your own first, under **Your kitchen**, then 221 **Indian dishes** and 7,793 **USDA foods**, which work offline. A plain ingredient such as chicken comes before the dishes made with it. Less direct matches and doubles are under **Other USDA matches**. They can still be chosen. **Show more** goes on through a list.

- Results start with the first letter. Try **eg**, **eggp**, **chicken thighs skinless raw**, **non fat Greek yoghurt**, or **tur daal**. Partial words, common other names, and frequent typing mistakes work, so **Karbmaster** finds CARBmaster. The search compares words. It doesn't know every brand.
- The first line of a result is the brand in gray and the food in bold, such as Swiss Miss **Dry Milk Powder**. The second line has the preparation, such as raw or skinless. Check it against your package.
- Before you type, **Frequent**, **Recent**, **Recipes**, and **Favorites** list foods you know.
- Choose the meal, and tap the date for another day. Tap the plus on foods, or open the quantity before you select one. **Review selected foods** shows what you have picked during a search. Check the total beside **Log**.
- MiraFit remembers the amount you used last in the same meal.
- A food or a recipe can have other names, such as **milk powder**. The search finds it by each of them. Lists show its main name. When another name was what you searched for, it stands below, such as **Also called Milk Powder**. All of them are shown once you tap the food.
- Hindi names find a dish too, such as **aloo gobi**, **rajma**, or **baingan**. Dishes of the USDA start with a cup or a piece, such as one medium roti. Those of the British table are weighed, because it lists no portions. Home cooking differs, so a recipe of your own is more exact for what you eat often.
- A USDA food or a dish can be logged or used in a recipe directly. Choose **Save to kitchen** only when you want it listed under Foods.

## Portions and units

Tap a quantity to change it. The amount and the unit are two wheels side by side. Swipe either one, or tap the selected amount to type any number, such as 0.22. For cups and pieces the amounts include ¼, ⅓, ½, ⅔, and ¾. Another unit starts at 1, or at 100 for g and mL, and going back to a unit brings back the amount you set in it.

An ingredient can have several kinds of units, each with nutrition of its own:

- **Weight:** fill in one, such as 100 g, and MiraFit works out the others (g and oz).
- **Volume:** fill in one, such as 1 cup, and MiraFit works out the others (mL, fl oz, tsp, tbsp, and cup).
- **Count:** one piece, such as an egg.
- **Serving:** one serving as the package counts it, whatever its size.
- **Your own:** any unit with a name you type, such as a slice.

The wheel shows only the units an ingredient has. A volume is never turned into grams without a weight to go by. Weigh the food when it matters.

USDA foods and the ingredients that came with MiraFit also have what the USDA weighed: cups and spoons, sizes such as **medium**, a **slice**, a **piece**, or a **serving**. Their page shows what each of them weighs, such as **1 medium (110 g)**. These are averages. A cup of something cut says how, such as **cup, chopped**. Foods that the USDA only weighed have grams and ounces. An ingredient you changed gets them while it has its old name and something in MiraFit still uses the earlier one. Your other ingredients keep the units you gave them.

**New ingredient** lists the kinds under **Units and nutrition**. Nothing is open at first. Tap **Add** beside the unit that you want to start with, such as **Weight**. A tap on the amount, such as **100 g**, lets you type another one and choose another unit of the same kind. Fill in the numbers and tap **Save**, or close the unit again with **Cancel**. A saved unit stands in the list with a tick. Tap **Add** beside another one for the next. Its calories are enough. MiraFit works out the rest from the first unit and shows it in gray, until you tap a number and type your own. When the units are saved, **Save ingredient** at the bottom saves the whole ingredient and names its units.

Below the main nutrients, **Additional nutrients** opens the rest of a label: saturated and trans fat, cholesterol, sodium, sugars, vitamins, and minerals. All of them are optional. Type what the label says. Where it gives only a percentage of the daily value, tap the unit beside the box, such as **mg**, to type the percentage.

A tap on a saved unit opens it again, to change or remove it. If you start another unit before saving, the first one stays in the list as **Not saved yet**.

## Recipes and ingredients

### Make a recipe

Tap the plus in Kitchen and choose a new recipe. Type a name and press Enter to go to the ingredients. **Add details, other names or a picture** below the name opens lines for more, such as **spicy, no sugar** or **masala chai**. Details stand in gray below the name in every list, and the search finds the recipe by all of them. The search starts above the total and moves to the top while you type. Tap the plus to add a food and the tick to take it out. An empty search shows your added ingredients first, then foods you use often. **Done** or Back returns to the recipe. You can leave at any time, see [Finish later](#finish-later).

A recipe is logged in grams or ounces, or as a part of it, such as ½. MiraFit adds up its weight from the ingredients, counting 1 mL as 1 g, and marks it with "about". Cooking changes the weight, so weigh the finished food and enter it under **Total weight** for exact calories. For an ingredient counted in cups that also has a weight, MiraFit compares the calories of both to tell what a cup weighs.

A recipe can be an ingredient of another one, such as tikka in a gravy. When you change the tikka, the gravy follows from then on. What you already logged stays the same. MiraFit doesn't track batches or what is left of them.

**Set quantity** shows all nutrients of an ingredient right away. **Additional nutrients** below them opens the rest, if any is known. A recipe adds up what its ingredients state. **+ some ingredients unknown** says that one of them doesn't state it.

To change an ingredient on the way, press its row in the search of the recipe for a moment, or tap **Edit** on **Set quantity**. Saving or Back returns to the recipe as you left it.

### Finish later

**New recipe** and **New ingredient** in Kitchen always start empty. Leave one before you save it, and it waits on this phone, on top of **Recipes** or **Foods** in Kitchen. Nothing asks first. **Discard** in the message drops it instead, and an empty page leaves nothing. One has a row of its own with **Continue**. Several are behind the line **Not saved yet**, the newest first. Until they are saved, the search doesn't find them and they can't be logged.

Changes to a saved recipe or ingredient wait the same way and are there again when you tap **Edit**. An ingredient that you begin in Add food or inside a recipe is part of what you do there, so MiraFit still asks before you leave it.

### Change or delete

- **Edit** is on the page of a recipe or ingredient and in its three-dot menu. Meals you already logged keep their numbers, and recipes use the new ones from then on. An edited USDA food becomes one of your own.
- **Add or change units** stands below the units of an ingredient. If you remove a unit that a recipe uses, that recipe keeps its old numbers.
- To delete one, swipe it left in Kitchen, or choose **Delete** on its page or in its menu. MiraFit asks first and names the recipes that use it. They keep it, and so do earlier meals. One that isn't saved yet is deleted with the same swipe, without a question.
- To delete several or make them favorites, hold one in Kitchen until it gets a tick, then tap others. The bar at the bottom has **Favorite** and **Delete**. Its cross, Back, or another list ends it.
- **Log portion** on a page in Kitchen opens Add food with that food selected.

### Trash

What you delete in the Diary or in Kitchen stays in Trash for 30 days. Open it with the bin at the top of Kitchen or from Settings. **Restore** puts a Diary entry back on its day and meal, and a recipe or ingredient back in Kitchen with its heart, photo, and units. The bin beside an item deletes it for good, and **Empty trash** does so with all of them. Both ask first. Trash is part of your backup.

### Icons and photos

Tap the picture of a recipe or an ingredient to change it, in Kitchen or while you create it. Choose a built-in icon, take a photo, or pick one from your phone. While you create something new, **Add picture** below its name leads there too. **Add brand, other names or a picture** shows it, and in a recipe **Add details, other names or a picture**. **Choose photo** asks for **Gallery** or **Files**. Turn on **Always use this** to open one of them right away, and change it later in **Settings → Appearance**. The label scan follows the same choice. After a scan with a photo of the front of the package, you can use that one too. On the page of a saved recipe or ingredient, **Change picture** does the same.

## Scan a package

Tap the scan icon in a search, or the plus in Kitchen and **Scan package**. Point the camera at the package. MiraFit asks once whether it may use the camera.

- **A barcode** is recognized by itself. A product you have already comes up as you saved it. Others are looked up at [Open Food Facts](https://world.openfoodfacts.org), where anyone can add and change products, so compare the numbers with the package. **Correct the numbers** opens them for changes. Choose the amount and log it. It is then in Kitchen, and the next scan needs no internet.
- **A nutrition label** is photographed by the same camera once it has been in view for about a second and a half. Hold still until the phone vibrates. When both are in view, the barcode counts.
- If a product isn't listed, scan its label or type the numbers once. MiraFit ties them to the barcode.
- **Scan label** and **Type barcode** are there for a package that isn't recognized, and when MiraFit may not use the camera.

In **New ingredient** and while you edit one, **Scan label** at the top opens the same scan. Once you type something, it is a bar above **Save ingredient**, and **Discard** stands at the top. Discard asks first.

For a nutrition label:

1. The table doesn't have to fill the picture. MiraFit finds it on the photo, straightens it, and reads it up close. It should be sharp, in good light, and whole. **Scan label** or **Take photo** takes the photo right away. For another try, use **Camera** or **Choose photo**. If the label has several columns, choose the one you want. **Google's scanner**, beside **Take photo**, is another way. It has a camera of its own, finds the edges of a page, and lets you drag the corners. It also opens when MiraFit may not use the camera. Its first use needs internet to download it. If it is unavailable or you close it, you can use the phone's camera app instead.
2. Check the numbers and the amount they are for. The scanner looks for English labels with grams or milliliters. If the label's amount can't be read, MiraFit asks for it. "Less than 1 g" is entered as 0.5 g. For a label that says "1/4 cup (23 g)", MiraFit opens the weight and lists the cup and one serving below it, marked **From the label, not saved yet**. Vitamins, minerals, and the other lines of the label go under **Additional nutrients**. The message names the values it could not find and says when the calories do not fit the other values. **Review detected text** shows what was read.
3. For a product name, choose **Product name**, tap **Camera**, and photograph the front with Google's scanner. The numbers stay. You can also type **Ingredient name**, **Brand**, **Details**, and **Other names**.
4. Fill in what is missing and tap **Save** for the unit. The next unit of the label opens with its numbers. Save it too, or tap **Leave out**. Then tap **Save ingredient**. When you scan inside a recipe, the ingredient is saved at once and then added to the recipe. A second scan keeps the fields you know and asks where the two differ.
5. If a photo fails, use **Paste label text** or type the numbers.

The text is read on your phone. MiraFit deletes its own camera file afterwards and leaves pictures from your gallery alone. A photo you keep as an icon is stored small inside MiraFit and is part of encrypted backups only.

## Goals

**Settings → Goals** holds goals for calories, steps, sleep, and nutrients. They save while you type. A new goal counts from the day you set it. Earlier days keep theirs.

### Calorie goal

Choose at the top of the page how your calorie goal is set. Only what belongs to your choice stands below it. Switching keeps the numbers of the other one, so you can go back without typing them again. When you go back to **By weight** after some days, the way starts again from your weight of that day, so the date moves.

- **Fixed** is one number for every day.
- **By weight** follows what you burn, for the weight you want. The first time, choose whether to lose, keep, or gain weight. A tap on the line below it opens **Weight goal**.

**By weight** makes your calorie goal move with the day. It is your rest for the whole day, plus your activity so far, minus your deficit. The Diary shows the goal as it is now. Tap **Daily goal** or its number to see how it adds up, and tap again to close it. In the calendar of **Reports → Goals**, a tap on today also says about where it will be by tonight on a usual day, which is the average of your last 14 days. This needs [burned calories](#burned-calories). Without them, the goal stays at your last fixed one.

### Weight goal

This page belongs to **By weight**. Type your target weight, then pick the date to reach it by. The deficit a day follows from both, at 7,700 kcal for a kilogram. The first date is a suggestion. If you change the deficit yourself, the date stays and the target weight follows. **Keep** has no deficit, and **Gain** adds calories. MiraFit warns about a pace above 0.9 kg a week, less than 1,200 kcal to eat, and a target below 40 kg. What you have lost or gained is measured from the weight on the first day of the goal. If you change the plan when your weight has gone further away from the target, it is measured from that weight, which the deficit goes by as well.

**When you're off the plan** decides what happens when your average weight is more than 0.5 kg off for two weeks. MiraFit looks once a week.

- With **Ask me**, a line in the Diary leads to a question in **Reports → Goals**: take a new deficit and keep the date, take a later date and keep the deficit, or leave it for a week.
- With **Adjust by itself**, MiraFit changes the deficit, tells you, and lets you undo it for a week.

If catching up would take more than 0.9 kg a week or leave less than 1,200 kcal to eat, the date moves instead. After any change, and after a time with a fixed goal, the plan gets two weeks to show.

### Macros, steps, and sleep

- **Macros follow the calories** sets fat to 30% of the calories, carbs to what is left after protein, and fiber to 14 g for every 1,000 kcal. Protein stays the way you typed it. Turn it off to type them all.
- **Steps** and **Sleep** stand below the calories. The Diary shows their goals behind your readings under Activity, as in "5,200 / 10,000". Empty the field to remove a goal.

## Activity and About me

### About me

**Settings → About me** has what the formulas need: your height, birth date, and sex. Weight is the average of your last 7 days. Body fat is optional and only for one formula. MiraFit asks for missing details once, in the Diary, but never for body fat.

Height and body fat can come from Health Connect, if an app shares them. Tap **Read height and body fat** to let MiraFit read them. What you type goes first, and an emptied field goes back to Health Connect.

### Resting calories

These are the calories your body needs in a whole day without moving. Open **Settings → Activity → Resting calories** and choose how to work them out. Each choice shows its result.

- **Mifflin-St Jeor** is the default, and **Harris-Benedict (revised)** needs the same details.
- **Katch-McArdle** needs your body fat instead. Until it is there, the default is used.
- **My own number** stays the same when your weight changes.

Another choice counts from that day on.

## Reports

Reports has three tabs: **Health**, **Nutrition**, and **Goals**. Choose Day, Week, Month, 3 mo, Year, or Custom, and swipe or use the arrows to go to an earlier period. Periods end today unless you choose calendar weeks and months under **Settings → Diary and Reports → Dates in Reports**. Slide a finger along a graph to read its values. **Actual** and **Average** under the title of a graph switch each on or off. Missing readings are gaps.

- **Health** has steps, calories burned, sleep, and weight. **Log weight** adds a weigh-in.
- **Nutrition** starts with numbers. **Daily average** compares your average day with your goals and the period before. **Meals** and **Foods** show what brings the most of the calories or nutrient you pick. **Days** lists every day, and **Open in Diary** leads to it. The graphs follow, each with its goal. A green bar is within the goal and a red one over it. Orange means that today is close to its goal. For protein and fiber, orange means the goal is not reached yet.
- Averages count past days with food, not today. To leave out a day with food missing, tap it under **Days** and switch **Count in averages** off. It stays visible in the graphs and in the list.
- **Goals** shows the whole way from your starting weight to your target, whichever dates are chosen above. The dashed line is the plan, and the solid line is your average weight of the last 7 days. Between them it is orange when you are behind and green when you are ahead. Slide a finger along the graph to read a day, also one that is still to come. **Your pace** goes on from today the way your weight moved in the last four weeks, and the line above the graph says when that reaches the target. With a fixed calorie goal, this graph rests.
- **Days met** below it is a calendar. A day counts for calories when you ate no more than that day's final goal. The line under a day is green when it met the goal and has a red dot instead when you ate more. A day that fell short, such as one with too few steps, has an orange line that shows how far it came. Tap a day for its numbers.
- After four weeks, a question below the weight may offer to correct the burned calories, because your weight shows that you burn more or less than was counted. Nothing changes until you answer. It comes before any change of the plan.

## Health Connect

MiraFit reads what other apps, such as the one of your watch or scale, share with Android's Health Connect. The heart in the Diary and **Settings → Health Connect** open its page.

- **Connect and import** asks once for steps, weight, height, body fat, active and total calories, sleep, workouts, and older history, then imports everything up to yesterday. Keep MiraFit open while it works. The import adds missing days and leaves saved values alone. **Undo** on the last screen removes only what it added. Today's readings show by themselves.
- **Not now** keeps the offer away. A line under Activity and the button on the Health Connect page start the same steps later. If Android stops asking after two refusals, that button opens Health Connect instead, where **App permissions** leads to MiraFit.
- **Sync now** reads the last 30 days again.
- **Manual entries** takes weight, steps, calories, and sleep for the day you were looking at. Change its date for another day. Sleep belongs to the day you woke up. What you type takes the place of the synced reading, in the Diary and in Reports. Empty a field and save to go back to the synced one. MiraFit asks before you leave with readings that are not saved.
- **Where readings come from** has a page for each kind of reading. **Active calories and workouts** lists the apps in the order in which they count for your [burned calories](#burned-calories). Steps are the same as in Health Connect, sleep is the longest record, and weight is the average of the day, until you choose **My own order** for them. With an order for steps, the next app only counts when the one before it recorded nothing for 15 minutes before and after. Move an app up with its arrow, or switch it off. A change counts from that day on, and **Reset to default** goes back, with **Undo** for a moment. What you type yourself always goes first.
- When sleep from last night is missing, the page names the newest night that Health Connect has and the app it is from.
- **Save readings to a file** and **Load readings from a file** move the readings to another phone, encrypted. Loading adds only the days you don't have.

## Widgets

Press and hold an empty place on the home screen, choose **Widgets**, and look for MiraFit. There are eight: **Today** with the calories left, macros, steps, and sleep, **Usual foods** to log with one tap, **Add food**, **Meals**, **Macros**, **Steps and sleep**, **Last 7 days**, and **Weight**. Press and hold a widget to change its size. It shows as much as fits.

- **Today**, **Macros**, and **Steps and sleep** say how much is done and of how much, as in "5,240 / 8,000". At about four rows, **Today** has a line for each goal.
- The plus on **Usual foods** logs the amount you usually take, for today and the meal of the hour. **Undo** takes its place for a minute.
- **Add food** opens the search, the scanner, or Quick add. A meal on **Meals** opens Add food for that meal. Everywhere else a tap opens the page the numbers come from: the Diary, or the tab in Reports with steps and sleep, the calories of the week, or the weight.
- Widgets take their theme and corners from **Settings → Appearance** and change together with it. Press and hold a widget and open its settings to give it a theme of its own, the corners of your phone, or a see-through background.
- Android lets a closed app read Health Connect only if you allow it. Open the settings of a widget and tap **Readings while MiraFit is closed**. It counts for all widgets, which then read about every half hour. Without it they show what MiraFit read when it was last open, and from when that is.

## Settings

Settings is a list. Each line opens a page and says how things stand, such as your calorie goal or the last backup. Orange means that something needs attention. Everything saves by itself. What you type is saved once you are done: with Enter, a tap somewhere else, closing the keyboard, going back, or leaving MiraFit. After every change, also of a date, a choice, or a switch, **Saved** shows beside the name of the page, and a box that you typed in lights up. Only what you see at once, such as a theme or the icon of a meal, comes without the word. An orange outline and **Not saved** mean that the value can't be used. The earlier one comes back when you leave the field.

**Search settings** at the top finds a setting by its name, by other words for it, or by words that are close in meaning, which stand under **Similar**. Tap a result to open its page at that setting, which lights up for a moment. Back returns to the results. The search knows single English words, not whole sentences, and a word with a typing mistake finds nothing. It works offline.

- **Meals:** tap the icon of a meal to choose another icon and color for it. **Theme** gives it the main color of your theme. Widgets show the same icons. Tap a name to change it, and switch a meal off to take it out of the Diary. Its foods stay saved. Two meals can't have the same name, and one meal always stays on. To delete a meal you added, swipe it to the left, or tap its icon and then **Delete meal**. If food is logged in it, choose the meal it moves to. **Undo** puts everything back. Food of that meal in Trash moves along, or to the last of MiraFit's own meals when nothing else is logged in it. MiraFit's own six meals can only be switched off, because it uses their order to suggest a meal by the time of day.
- **Appearance:** all dark and light themes are shown at once. Tap one to use it. **Wallpaper dark** and **Wallpaper light** take their colors from the wallpaper of your phone and follow when you change it. Widgets follow the next time MiraFit is opened or the widget changes. With **Follow phone** on, one of each is marked, and MiraFit changes between them with the phone.
- **Appearance → Corners** has a slider for buttons, fields, and pictures, and one for cards and sheets. The app changes while you slide. **Reset** goes back to 3 and 6. The main plus button keeps its own shape.
- **Appearance → Motion:** **Subtle**, **Reduced** with short fades only, or **Off**. Android may still move its own controls. When **Remove animations** is on in the accessibility settings of Android, nothing moves in MiraFit either.
- **Swiping back:** with gesture navigation, a slow swipe from the edge of the screen shows the page before behind the one in view. Let go to go there, or turn around to stay. This needs **Motion → Subtle**.
- **Appearance → Vibration** turns everything off that you can feel in MiraFit. When it is on, a tick is one step further, such as a day or an amount, a click is a switch or another page, a longer one means that something was saved or found, and two mean that it didn't work. How strong it feels, and whether touches vibrate at all, is set on your phone.
- **Diary and Reports:** the look of Activity, the week strip, and the dates in Reports.

The choices under Appearance stay on this phone. The others are part of your backup.

## Backups and recovery

### Back up

**Settings → Backup** says whether your diary is safe, since when, and where the copies are.

- **Turn on automatic backups** saves an encrypted copy to Google Drive or a folder after changes and twice a day. It keeps the last 14 days with changes, and one a month for 6 months. **Where** moves them to another place without turning them off. Google Drive needs a one-time setup, described under [Google setup](INTEGRATIONS.md#optional-google-setup).
- **Save a backup file** saves one encrypted copy where you choose. Every file is read back after saving, and the line then says **Saved and checked**.
- A passphrase protects each backup. MiraFit asks for a new one twice. It can't be recovered, so keep it in a safe place.
- Backups hold your diary, foods, photos, Trash, goals, and health readings.
- **Export for a spreadsheet** and **Export all data** are not encrypted. They leave out health readings, Trash, your weight goal, and the details and workouts for your burned calories.
- Turning automatic backups off also ends MiraFit's access to the folder. The copies stay there.
- A backup opens in the version that made it and in every later one, not always in an older one.

After a few days of meals, the Diary shows a line when they could be lost with the phone: when nothing was ever backed up, when the last automatic backup failed, when automatic backups never started or missed three days of meals, when a week of meals is missing from the last copy saved by hand, or when all copies of the last 30 days are on this phone. The cross hides the line for a week, and the one about copies on this phone for a month. A folder counts as on this phone even if another app copies it elsewhere, because MiraFit can't see that.

### Restore

Choose **Restore from a backup**, pick the file, and enter its passphrase. You see what is in it before anything is replaced. Health readings are added where the phone has none. **Undo the last restore** brings your earlier diary back. MiraFit warns when a backup comes from a newer version and would lose parts of it.

**Copies on this phone** lists the diaries that a restore or repair replaced in the last 30 days, and the second copy that MiraFit makes by itself, at most once an hour. They don't help when the phone is lost.

### If the diary can't be opened

If MiraFit can't open its saved diary, or finds that it is gone, the recovery screen opens instead of an empty diary. Nothing is deleted.

- **Copies on this phone** lists what MiraFit kept by itself. **Second copy** is the diary as it was when MiraFit was last used, at most an hour behind that. Tap a copy to see what is in it before anything is replaced.
- **Choose backup** opens a backup file. Its passphrase is asked after you choose it.
- **Export recovery copy** saves the diary as it is now, encrypted, when it can still be read as text.
- **Retry opening diary** tries again.

When only a part of the diary is broken, the rest opens as usual. MiraFit says once what was repaired. An entry that no longer agrees with its food keeps the calories and nutrients that were saved for it.

## Mira

Mira is an assistant in ChatGPT that can prepare meals, foods, and recipes for MiraFit. It never writes to your phone. **Settings → Mira requests** opens the inbox, takes a request as a file or as text, and shows what is in it. Nothing is added until you tap **Add to my diary**. To let Mira read your meals, choose **Export all data** in Backup and upload that file to the inbox. See [Integrations](INTEGRATIONS.md#mira).

## Where the nutrition comes from

MiraFit includes a list of common foods with estimated values and the USDA SR Legacy database, with the weights of its cups, pieces, and servings. Saved meals keep the values they were logged with.

The Indian dishes come from two public tables. One is the [USDA FNDDS 2021-2023](https://fdc.nal.usda.gov), the other [McCance and Widdowson's Composition of Foods 2021](https://www.gov.uk/government/publications/composition-of-foods-integrated-dataset-cofid) of the United Kingdom, which has many home recipes of families from India, Pakistan, and Bangladesh. The line under a dish names its table. The British table counts carbs without fiber, so MiraFit adds the fiber it lists, to match all other foods. Where it lists no fiber, fiber is shown as unknown and the carbs are without it. Nothing is estimated. Products found by barcode come from Open Food Facts under the [Open Database License](https://opendatacommons.org/licenses/odbl/1-0/).

Apple sizes (edible weights) follow the [USDA SR apple report](https://resources.finalsite.net/images/v1703097875/chambersburgk12paus/mpitvq0yks6xou0i25os/apple__fresh.pdf), and banana sizes the [USDA SR banana report](https://resources.finalsite.net/images/v1703097886/chambersburgk12paus/yhjldammdesimjei66dd/banana__fresh.pdf). One cashew counts as a part of 18 kernels in 28 g, from the [USDA Nutritive Value of Foods](https://www.ars.usda.gov/is/np/NutritiveValueofFoods/NutritiveValueofFoods.pdf) for roasted cashews. Raw or different-sized nuts may vary. Liquid units use nutrition-label conventions unless the food has its own.

Two milk drinks come from their labels. Kroger is the brand, and Fry's is a store name that finds them too. Look at your carton in case the formula changes.

| Product | Serving | kcal | Protein | Carbs | Fat | Fiber |
|---|---|---|---|---|---|---|
| [Kroger CARBmaster Chocolate](https://www.kroger.com/p/kroger-carbmaster-chocolate-nonfat-milk-beverage/0001111050769) | 240 ml | 80 | 11 g | 7 g | 0 g | 1 g |
| [Kroger CARBmaster Original](https://www.kroger.com/p/kroger-carbmaster-original-nonfat-lactose-free-milk-beverage/0001111050767) | 240 ml | 60 | 11 g | 3 g | 0 g | 0 g |
