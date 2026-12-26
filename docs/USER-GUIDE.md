# MiraFit · Diary, reports and recipes

## Install on your Galaxy

Extract [MiraFit-0.6.10.zip](https://chatgpt.com/library?file_id=libfile_15991bc1d1d0819187031299be31a201&account_id=personal), open the signed APK, and tap **Update** over the standard 0.6.9 installation or an earlier standard installation with the same signing certificate. The app icon still says MiraFit. If you installed the separate `dev.mirafit` build with your own key, follow the [Windows signing steps](BUILD-AND-RELEASE.md#build-variants-and-signing). If Android asks you to uninstall, cancel.

## Recover a diary

If MiraFit cannot open its saved diary, or finds that it is gone, the recovery screen opens instead of an empty diary. Nothing is deleted.

- **Copies on this phone** lists what MiraFit kept by itself. **Second copy** is the diary as it was when MiraFit was last used, at most an hour behind that. Tap a copy to see what is in it before anything is replaced.
- **Choose backup** opens a backup file. Its passphrase is asked after you choose it.
- **Export recovery copy** saves the diary as it is now, encrypted, when it can still be read as text.
- **Retry opening diary** tries again.

When only a part of the diary is broken, the rest opens as usual. MiraFit says once what was repaired. An entry that no longer agrees with its food keeps the calories and nutrients that were saved for it. The diary from before the repair stays under **Settings → Backup → Copies on this phone** for 30 days, and so does every diary that a restore replaced.

## Navigation

The active tab has a solid icon and a short line under its label. Both use your chosen theme’s accent. Tap each tab to check that the line moves with you. Tap the tab you are in to go to the top of its page. While MiraFit is open, each tab stays as you left it, with its list, search, and period. The heart opens Health on a page of its own, and Back returns to where you were.

## Diary activity and dates

- Open **Settings → Diary and Reports** for **Off**, **Grid**, or **Row**, and to switch the **Week strip** on or off. Row shows all four readings on one line at standard text sizes. At narrow widths or larger text sizes it uses two rows for readability.
- Tap anywhere on Activity to open Reports on the week ending that day. Tap the heart for Health Connect. The burn bar sits under Total burned in the two-row layout. In Row, it aligns with the left edge of the readings. The orange portion is active burn, the blue portion is total burn minus active burn, and gray shows the remaining part of today. The orange and blue portions together fill the elapsed part of the day. If active falls within total, the bar shows the split and labels it estimated when the sources differ. With total alone the blue section is the total. The bar uses recorded energy without predicting the rest of the day.
- Swipe right to go back a day and left to go forward. The page follows your finger, and forward swipes stop at Today. Swipe the week strip itself to look through earlier days, and tap one to open it. To move from day to day, drag along the strip from the selected day, or press another day for a moment and then drag. Hold at the left end to keep going back. The first of each month shows the month's name. The calendar button opens the date picker with the week strip shown or hidden. Swipe a food left to delete it, or open its three-dot menu to edit, delete, move, or copy it. Pull it about half its width, until the phone vibrates and the bin beside the row turns red. A quick flick slides back. The same swipe removes ingredients in the recipe builder, selected foods in Add food, and recipes and ingredients in Kitchen, where MiraFit asks first. Move and copy open over the Diary: pick the date if it changes, then tap the meal. Food can be on today or an earlier day. If some was put on a later day before, today starts with a line that leads to it. Wherever a form shows a date, the arrows go one day back or forward and a tap on the date opens the calendar. A brief Undo appears after delete, move, and copy. Leaving the screen dismisses it, and what was deleted stays in **Trash** for 30 days.
- Tap a meal to open or close it. An empty one offers to repeat that meal from yesterday, if there was one. The plus beside it opens Add food.
- **Record fast** stands below the meals of a day without food. A fasted day counts as 0 kcal eaten in averages and in the calendar of Reports. An empty day that isn't recorded counts for nothing, because MiraFit can't know why it is empty. **Undo** takes it back, and so does logging food on that day.
- If a reading is blank, tap the heart. **Sync now** reads the last 30 days again, and **Manual entries** takes weight, steps, calories, and sleep for the day you were looking at. Change its date for another day. Sleep belongs to the day you woke up. What you type for a day takes the place of the synced reading, in the Diary and in Reports. Empty a field and save to go back to the synced one.
- Reports automatically include past days with logged meals in averages. To leave out a partial day, open **Reports → Nutrition**, tap the day under **Days**, and switch **Count in averages** off. The day stays visible in the graphs and in the list.

## Widgets

Press and hold an empty place on the home screen, choose **Widgets**, and look for MiraFit. There are eight: **Today** with the calories left, macros, steps, and sleep, **Usual foods** to log with one tap, **Add food**, **Meals**, **Macros**, **Steps and sleep**, **Last 7 days**, and **Weight**. Press and hold a widget to change its size. It shows as much as fits.

- The plus on **Usual foods** logs the amount you usually take, for today and the meal of the hour. **Undo** takes its place for a minute.
- **Add food** opens the search, the label scanner, or Quick add. A meal on **Meals** opens Add food for that meal. Everywhere else a tap opens the page the numbers come from.
- Widgets take their theme and corners from **Settings → Appearance** and change together with it. Press and hold a widget and open its settings to give it a theme of its own, the corners of your phone, or a see-through background.
- Android lets a closed app read Health Connect only if you allow it. Open the settings of a widget and tap **Readings while MiraFit is closed**. It counts for all widgets, which then read about every half hour. Without it they show what MiraFit read when it was last open, and from when that is.

## Backup reminder

After a few days of meals, the Diary shows a line when they could be lost with the phone: when nothing was ever backed up, when the last automatic backup failed, when automatic backups never started or missed three days of meals, when a week of meals is missing from the last copy saved by hand, or when all copies of the last 30 days are on this phone. **Back up** opens the Backup page of Settings. The cross hides the line for a week, and the one about copies on this phone for a month. A folder counts as on this phone even if another app copies it elsewhere, because MiraFit can't see that.

## Import Health Connect history

When MiraFit opens without full access or without imported data, it offers **Connect and import**. One press asks for steps, weight, active and total calories, sleep, workouts, and older history, then imports and saves everything it can read up to yesterday. Keep MiraFit open while it works. The import adds missing days and fields while keeping already saved values, and **Undo** on the last screen removes only what it added. Today's readings stay live in the Diary.

**Not now** keeps the offer away. A short line in the Diary Activity panel starts the same steps later, and so does the button on the Health Connect page, which you reach from the heart or **Settings → Health Connect**. If Android stops asking after two refusals, that button opens Health Connect instead, where **App permissions** leads to MiraFit. It reads supported metrics shared to Health Connect, including workout calories when a matching energy reading is available.

## 0.6.5 — Diary health and Reports

- In **Reports → Nutrition**, **Daily average** compares your average day with your goals and the period before. **Meals** and **Foods** show what brings the most of the calories or nutrient you pick. **Days** lists every day, and **Open in Diary** leads to it. The graphs of calories, protein, and one of carbs, fat, or fiber follow, each with its goal. A green bar is within the goal, an orange one close to it, and a red one over it. For protein and fiber, orange means the goal is not reached yet.
- Use **Reports → Nutrition** for food and energy charts, **Weight** to log a weigh-in and see the trend, and **Activity** for steps, sleep and energy. Tap a graph to inspect a date.
- Use Day, Week, Month, Year, or Custom to pick a range. Year opens the full calendar year and the arrows move one year at a time. Missing activity readings are displayed as gaps.

## 0.6.4 — portions, ingredient search and Health

- Settings, Reports and the Add to Kitchen menu use the same button style.
- Add ingredient stays above the recipe total. It moves to the top during search. Tap plus to add a food and the tick to take it out, as in the Diary. Before you type, it lists foods you use often. Done or Back restores the draft with your changes.
- The portion editor places the amount and unit on side-by-side wheels. Swipe either wheel or tap the selected amount to type an exact quantity.
- Use USDA foods directly in the Diary and recipes. Choose Save to kitchen when you want one listed under Foods.
- The Health Connect page checks connection and access. **Manage permissions** opens Health Connect, where **App permissions** leads to MiraFit. When sleep from last night is missing there, the page names the newest night and the app it is from.

## 0.6.3 — flatter screens and keyboard space

- Add food, quantity, theme selection and manual readings are full-height pages, not rounded floating panels. The close action is on the right of a top-level page; the Back arrow is on the left in a child page. Android Back returns to the parent page and retains your food selections.
- Kitchen search stays visible while you scroll. The navigation bar, Kitchen heading and browse tabs hide when the keyboard opens, giving results more space. They return after the keyboard closes.
- Browse filters use flat text tabs with a green underline on the selected tab in Daylight (your accent in other themes). They wrap at large text sizes instead of cutting off. Search fields have clear separation from filters.
- Main cards, input fields and action buttons use small corner radii, which you can change under Appearance. Existing themes and intake colors are unchanged.

## 0.6.2 — responsive controls and motion

- In Add food, Frequent, Recent, Recipes and Favorites stay inside the screen. At narrow widths and larger font sizes, chips wrap rather than clipping. The same layout is used by other chip groups.
- Search remains unified. **eg** can return eggplant (a valid prefix match), and eggplant uses a neutral food icon instead of the egg icon.
- Long food names/quantity labels use a second control row when space is limited. Long meal names, dates and quick-add controls adapt to the available width.
- **Review selected foods** appears when you have selected items during a search. Tap it to clear the query and see your existing selections without losing them.
- **Settings** is a list. Each line opens a page and says how things stand, such as your calorie goal, the last backup, or the number of things in Trash. Orange means that something needs attention.
- Everything in **Settings** saves by itself. Goals and meal names save while you type. A goal must be a number above 0, and two meals can't have the same name. If something can't be saved, the earlier value comes back when you leave the field.
- **Settings → Version** shows which MiraFit and which MiraFit Debug are on this phone. Previews count from 1 again with every new version, as in "0.6.15 · Preview 1".
- **Settings → Goals → Follow what you burn** makes your calorie goal move with the day. It is your rest for the whole day, plus your activity so far, minus your deficit. The Diary shows the goal as it is now. Tap **Daily goal** or its number to see how it adds up, and tap again to close it. In the calendar of **Reports → Health**, a tap on today also says about where it will be by tonight on a usual day. A usual day is the average of your last 14 days. It needs burned calories from Health Connect. Without them, the goal stays at your last fixed one.
- **Weight goal** goes from top to bottom. Type your target weight, then pick the date to reach it by. The deficit a day follows from both, at 7,700 kcal for a kilogram. The first date is a suggestion. If you change the deficit yourself, the date stays and the target weight follows. **Keep** has no deficit, and **Gain** adds calories. **Use a fixed calorie goal** goes back to one number for every day.
- **Macros follow the calories** sets fat to 30% of the calories, carbs to what is left after protein, and fiber to 14 g for every 1,000 kcal. Protein stays the way you typed it. Turn it off to type them all.
- **Steps** and **Sleep** can have a goal, too. They stand below the calories in **Settings → Goals**. The Diary shows them behind your readings under Activity, as in "5,200 / 10,000". Goals shows how far you are today. Reports draws them in their graphs and shows the days that met them. Empty the field to remove a goal.
- **Reports → Goals** shows the whole way from your starting weight to your target, whichever dates are chosen above. The dashed line is the plan, and the solid line is your average weight of the last 7 days. Between them it is orange when you are behind and green when you are ahead. Slide a finger along the graph to read a day, also one that is still to come. **Your pace** goes on from today the way your weight moved in the last four weeks, and the line above the graph says when that reaches the target.
- **When you’re off the plan** in **Weight goal** decides what happens when your average weight is more than 0.5 kg off for two weeks. MiraFit looks once a week. With **Ask me**, a line in the Diary leads to a question in **Reports → Goals**: take a new deficit and keep the date, take a later date and keep the deficit, or leave it for a week. With **Adjust by itself**, MiraFit changes the deficit, tells you, and lets you undo it for a week. If catching up would take more than 0.9 kg a week or leave less than 1,200 kcal to eat, the date moves instead. After any change, the plan gets two weeks to show.
- Below the way in **Reports → Goals** is a calendar of the days that met a goal. A day counts for calories when you ate no more than that day's final goal. The line under a day is green when it met the goal and red when you ate more. A day that fell short, such as one with too few steps, has an orange line that shows how far it came. Tap a day for its numbers. If you didn't log all food, leave the day out. After four weeks, a question below the weight may offer to correct the burned calories, because your weight shows that you burn more or less than the watch says. Nothing changes until you answer. It comes before any change of the plan.
- A new goal counts from the day you set it. Earlier days keep theirs.
- **Settings → Meals**: tap a name to change it, and switch a meal off to take it out of the Diary. One meal always stays on.
- **Settings → Appearance** shows all dark and light themes at once. Tap one to use it. With **Follow phone** on, one of each is marked, and MiraFit changes between them with the phone.
- **Settings → Appearance → Corners** has a slider for buttons, fields, and pictures, and one for cards and sheets. The app changes while you slide. **Reset** goes back to 3 and 6. The main plus button keeps its own shape. The choice stays on the device.
- **Settings → Backup** asks for your passphrase only when a file needs it, and for a new one twice. Every file is read back after saving, and the line then says **Saved and checked**. Backups hold your health readings too. A restore adds them where the phone has none. To restore, choose the file first and then enter its passphrase. You see what is in it before anything is replaced, and **Undo the last restore** brings your earlier diary back. **Where** moves automatic backups to another place without turning them off. Google Drive needs a one-time setup, described under Google setup in the [integrations guide](INTEGRATIONS.md).
- **Settings → Appearance → Motion**: Subtle (short screen entrance, tap feedback and progress animation), Reduced (short fade only), or Off (no added app motion). The preference stays on the device. Platform sheets/dialogs and ripples may continue to follow Android's system animation settings.
- See the [UI review](UI-REVIEW.md) for the UI audit and further roadmap items.

## Unified search in 0.6.1

Typing in Diary, Kitchen or a recipe searches the same saved foods and full offline USDA catalog, regardless of the previously selected browsing chip. **Your kitchen** is shown first, followed by **USDA foods**. Less-direct USDA matches and entries with identical normalized display names, nutrient values and unit equivalents are tucked under **Other USDA matches**; they remain selectable. Select Show more to page through a section. The dedicated USDA search tab still searches USDA only (including exact FDC ID).

Try egg, eg, eggp, eggplant, raw chicken thighs and carbmaster. Completed common ingredient words do not expand to unrelated compounds. The first character and partial words still work, and known brand aliases remain. Icons are chosen by whole food identity. Other foods use a neutral icon.

## Search

- In **Kitchen**, search for **carbmaster** or **Karbmaster**. Both original and chocolate milk appear. Try **Fry’s chocolate milk**, **chicken thighs skinless raw**, **non fat Greek yoghurt** or **tur daal**. The first line shows the ingredient and brand in bold. The second line describes preparation or product details.
- Tap **+** while in **Kitchen** to make a recipe, add an ingredient manually or scan a label. In **Diary**, the same button logs a meal.
- **Recipes:** type a name and press Enter to go to the ingredients. Tap plus to add a food and the tick to take it out. An empty search shows your added ingredients first, then foods you use often. A recipe is logged in grams or ounces, or as a part of it, such as ½. MiraFit adds up its weight from the ingredients, counting 1 mL as 1 g, and marks it with "about". Cooking changes the weight, so weigh the finished food and enter it under **Total weight** for exact calories. The quantity chip changes an amount or unit. Unfinished recipes are kept on this device and listed under **Not saved yet** in Kitchen.
- **Deleting a recipe or an ingredient:** swipe it left in Kitchen, or choose Delete on its page or in its three-dot menu. MiraFit asks first and names the recipes that use it. Undo appears for a few seconds. Earlier meals and recipes that use it keep it. A recipe under **Not saved yet** is deleted with the same swipe, without a question.
- **Trash:** what you delete in the Diary or in Kitchen stays there for 30 days. Open it with the bin at the top of Kitchen or from Settings. **Restore** puts a Diary entry back on its day and meal, and a recipe or ingredient back in Kitchen with its heart, photo, and units. The bin beside an item deletes it for good, and **Empty trash** does so with all of them. Both ask first. The trash is part of your backup.
- **Editing an ingredient:** choose **Edit** on its page or in its three-dot menu. Meals you already logged keep their numbers. Recipes with it use the new ones from then on. An edited USDA food becomes one of your own.
- **Nested recipes:** create your own chicken tikka recipe, then search for it while creating gravy. Edit the saved tikka when its ingredients change. Parents update for future logging; already logged nutrition stays unchanged. Use a fraction or grams when a valid weight is known; optional yield settings allow additional servings or a measured finished weight. The app does not track batches or meal-prep inventory. Older saved recipes retain their original measurements.
- **Portions:** open a quantity chip, swipe the amount and unit wheels or tap the selected amount to type an exact quantity. Another unit starts at 1, or at 100 for g and mL, and going back to a unit brings back the amount you set in it. Apple and banana have small/medium/large sizes, eggs and cashews have individual counts, and suitable liquids have ml, cups and spoons. See **Units** below for your own ingredients. Estimated weights are not measured weights; use grams when accuracy matters. A volume is never converted to grams without a weight reference.
- **Logging:** choose a meal, tap the date for another day, then tap + on foods or choose a quantity before selecting. **Log portion** on a page in Kitchen opens the same page with that food selected. Recipes say **Recipe** at the right end of their row. To swap a food in the Diary for another, tap it and choose **Replace food**. Review the total beside Log before submitting. Previously logged amounts are remembered for the same meal category. In a recipe, an ingredient starts at 100 g, 100 mL, or 1 of its unit. The search covers both your kitchen and the bundled 7,793-record USDA database. MiraFit preserves the USDA nutrition reference with the recipe or log. Save to kitchen is optional. Manually created and confirmed scanned ingredients are saved independently; they survive leaving an unsaved recipe.
- **Search:** exact words, literal one-character prefixes, common aliases and curated food concepts/typos are ranked locally. Related results are labeled. This is not a trained embedding model and cannot identify every brand. Check the raw/cooked/skinless details and your package label.

## Portion references

Apple sizes (edible weights) follow the [USDA SR apple report](https://resources.finalsite.net/images/v1703097875/chambersburgk12paus/mpitvq0yks6xou0i25os/apple__fresh.pdf); banana sizes follow the [USDA SR banana report](https://resources.finalsite.net/images/v1703097886/chambersburgk12paus/yhjldammdesimjei66dd/banana__fresh.pdf). A cashew count uses an estimate of 18 kernels per 28 g from the [USDA Nutritive Value of Foods](https://www.ars.usda.gov/is/np/NutritiveValueofFoods/NutritiveValueofFoods.pdf) roasted cashew reference; raw or different-sized nuts may vary. Existing portion references are preserved. Liquid units use nutrition-label conventions unless the stored item has its own conversion.

## Units

An ingredient can have several kinds of units, each with nutrition of its own:

- **Weight:** fill in one, such as 100 g, and MiraFit works out the others (g and oz).
- **Volume:** fill in one, such as 1 cup, and MiraFit works out the others (mL, fl oz, tsp, tbsp, and cup).
- **Count:** one piece, such as an egg.
- **Your own:** any unit with a name you type, such as a slice.

**New ingredient** lists them under **Units and nutrition**. Nothing is open at first. Tap **Add** beside the unit that you want to start with, such as **Weight**. A tap on the amount, such as **100 g**, lets you type another one and choose another unit of the same kind. Fill in the numbers and tap **Save**, or close the unit again with **Cancel**. A saved unit stands in the list with a tick. Tap **Add** beside another one for the next. Its calories are enough. MiraFit works out the rest from the first unit and shows it in gray, until you tap a number and type your own. When the units are saved, **Save ingredient** at the bottom saves the whole ingredient and names its units.

A tap on a saved unit opens it again, to change or remove it. If you start another unit before saving, the first one stays in the list as **Not saved yet**.

For an ingredient in Kitchen, choose **Edit**, or **Add or change units** below its units. What you logged before stays the same, and recipes use changed numbers from then on. If you remove a unit that a recipe uses, that recipe keeps its old numbers.

The unit wheel in recipes and the Diary shows only the units an ingredient has. For cups and pieces the amounts include ¼, ⅓, ½, ⅔, and ¾, and a tap on the amount lets you type any number, such as 0.22.

A recipe's weight needs grams. For an ingredient counted in cups that also has a weight, MiraFit compares the calories of both to tell what a cup weighs.

## Icons and photos

Tap the picture of a recipe or an ingredient to change it, in Kitchen or while you create it. Choose a built-in icon, take a photo, or pick one from your phone. While you create something new, **Photo (optional)** below its name has **Take** and **Choose** for a photo. In New ingredient, **Add brand, details or a photo** shows it. After a scan with a photo of the front of the package, you can use that one too. On the page of a saved recipe or ingredient, **Change picture** does the same as a tap on the picture.

## Scan a package

1. In Kitchen, tap **+** and **Scan nutrition label**. Google's scanner opens directly. It finds the label, and you can drag the corners to crop it. The first use needs internet to download the scanner. Use **Camera** or **Choose photo** to try again. If the scanner is unavailable or you close it, you can use the phone's camera app instead. Choose **Nutrition facts** for the back panel. Frame the serving size, calories, fat, carbohydrate, fiber and protein straight on. Use good light. If the label has several columns, choose the one you want.
2. Review the detected values and their serving basis. The scanner looks for English labels with grams or milliliters. The numbers fill the unit they are for, such as a weight. If the label's amount can't be read, MiraFit asks for it. “Less than 1 g” is entered as 0.5 g. The message names the values it could not find and says when the calories do not fit the other values. Check that the quantities use the same serving as the nutrition numbers. Use **Review detected text** for a closer check.
3. If the panel lacks a product name, choose **Product name** and photograph the front. This updates name suggestions while retaining the nutrition numbers. Edit **Ingredient name**, **Brand** and **Details**. You can also type them directly. **Add brand, details or a photo** below the name opens the fields.
4. Compare the values to the label, fill required blanks, tap **Save** for the unit, and then **Save ingredient**. When scanning inside a recipe, the ingredient is saved immediately and added separately to the draft. Adjust its quantity if needed. A partial rescan keeps known fields; conflicting readings prompt a choice.
5. Search for your new name. Try half the reference quantity and check that the calories and macros halve. If a photo fails, use **Paste label text** or type the data.

Recognition runs on your phone using the bundled Latin text model. MiraFit deletes its temporary camera file after processing. Choosing an existing picture leaves the original in your gallery. Saved ingredients are included in meal exports. A photo you keep as an icon is stored small inside MiraFit and is part of encrypted meal backups only. No images are sent to the Mira inbox by this flow.

## Brand sources

The included original and chocolate products use separate labels. Kroger is the brand and Fry’s is a searchable store alias. Look at your carton in case the formula changes.

| Product | Serving | kcal | Protein | Carbs | Fat | Fiber |
|---|---|---|---|---|---|---|
| [Kroger CARBmaster Chocolate](https://www.kroger.com/p/kroger-carbmaster-chocolate-nonfat-milk-beverage/0001111050769) | 240 ml | 80 | 11 g | 7 g | 0 g | 1 g |
| [Kroger CARBmaster Original](https://www.kroger.com/p/kroger-carbmaster-original-nonfat-lactose-free-milk-beverage/0001111050767) | 240 ml | 60 | 11 g | 3 g | 0 g | 0 g |

The remaining catalog includes personal starter estimates and USDA SR Legacy data. The underlying database records for saved meals retain their existing nutrition values.
