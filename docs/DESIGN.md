# Design parts

This is the list of the shared parts of MiraFit's look, and the rules for using them. Read it before you change or add anything that is seen on a screen. It is for everyone who works on the app, people and AI agents alike.

## The rule

1. **Reuse.** Look for a part below first. If one fits, use it, even if it needs a new parameter.
2. **Don't copy.** A page never draws its own tick, arrow, menu, card, or sheet.
3. **Note what is new.** If nothing fits, write a new part in the file where its relatives are, and add it to this page in the same commit: its name, and when to use it. A look that the owner has not seen yet needs a picture and a yes first.
4. **Keep this page true.** When a part changes, change its line here too.

`DesignPartsTest` fails when a page draws its own copy, and when a shared part is missing on this page.

## Basics

| What | Rule | Where |
| --- | --- | --- |
| Corners | `ControlShape` for buttons and boxes, `CardShape` for cards, `BottomSheetShape` for sheets, `BarShape` for bars. People set the corners in Settings, so never type a size, and check a new screen with 1 and with 12. Only the main plus button has a shape of its own, `PlusShape`. | Style.kt, Corners.kt |
| Text | Only the sizes in `TextSize`. | TextSizes.kt |
| Colors | Only from the theme. Primary is for what can be tapped or is chosen, `onSurfaceVariant` for quiet words and icons. | Colors.kt |
| Red | Only for what deletes or drops something, and for amounts above a goal. | `Removes` |
| Orange | Something went wrong or needs attention. | `Problem` |
| Edges | Text on a page starts at 16 dp, and in a card 16 dp from the card's edge. Icons and words of buttons without a box line up with those edges, and their touch area hangs over (`overhang`). | Controls.kt |
| Icons | Only Lucide icons, `R.drawable.ic_*`, drawn with `Glyph`. None of Android's Material icons. | Dashboard.kt |
| Icon sizes | `ROW_ICON` (20 dp) for crosses, arrows, dots, and hearts in a row, `PAGE_ICON` (24 dp) at the top of a page. | Parts.kt |
| Touch | At least 44 dp high. What is pressed moves with `pressMotion`. | Motion.kt |
| Widgets | They follow every change of colors, corners, and icons in the app. | WidgetLayouts.kt |

## Signs

In Parts.kt.

| Part | Use it for |
| --- | --- |
| `PickTick` | Whatever is selected, chosen, or saved. A plain tick in the primary color, never in a circle or a box. |
| `Cross` | Closing, clearing, or taking away what it stands in. |
| `Arrow` | An arrow in any of the four directions. In a row, take one of the next two instead. |
| `LeadsOn` | The end of a row that opens a page or a sheet. |
| `Unfolds` | The end of a row that opens right below itself. |
| `StepIcon` | One step back or forward, as from day to day. In Controls.kt. |
| `Removes` | The red words of a button or choice that deletes or drops something. |

## Buttons

In Controls.kt. `ListButton`, `ChoiceButton`, `FoodMenu`, and `MenuTick` are in Parts.kt.

| Part | Use it for |
| --- | --- |
| `PageAction` | The one main button of a page. It stays at the bottom of the screen. |
| `Action` | The one main button of a card or sheet. |
| `SecondAction` | Other choices beside it, with an outline. `removes` makes its words red, as in "Delete workout". |
| `ButtonPair` | Two buttons side by side. |
| `TextAction` | A choice in plain words, in line with the text around it. |
| `DialogAction` | The answers at the bottom of a dialog. |
| `EdgeIcon` | An icon to tap at the side of a row. |
| `ListButton` | Shows what is chosen now and opens the other choices. Its look is `plain` on every row of a long list. |
| `ChoiceButton` | The same with a menu: the meal, or the kind of a workout. |
| `FoodMenu` | The three dots of a food and their menu. Delete is always last. |
| `MenuTick` | Takes the place of the three dots while foods are selected, with the tick in the very same spot. |
| `BarAction` | One of a few actions side by side in a bar at the bottom of the screen: an icon with a word below. `removes` makes it red. In Controls.kt. |
| `SelectBar` | What can be done with all that is selected. It takes the place of the tabs, and says how much is selected. In DiarySelect.kt, with the two that use it: `DiaryBar` for logged foods, and `KitchenBar` for saved ones. |

## Rows of foods

| Part | Use it for |
| --- | --- |
| `FoodRow` | A food in any list: picture, name, a line about it, the word for a recipe, and what stands at the end. In Parts.kt. |
| `FoodSearchRow` | A food to add, with its amount and the plus or tick. In Portions.kt. |
| `CatalogSearchRow` | A food in the results of a search. In Search.kt. |
| `PortionChip` | How much of a food, as a button. In Portions.kt. |
| `SwipeRow` | Around a row that can be swiped away, always with Undo or a question. In SwipeToDelete.kt. |
| `pickable` | The touch of a row that opens with a tap and is selected with a long press. A modifier, in DiarySelect.kt. |
| `NotSavedYet` | What was left before it was saved, on top of a list: one as a row with Continue, several folded behind one line. In Unfinished.kt. |

In the Diary and in Kitchen, a long press selects a row, and then a tap selects others. It does nothing like that elsewhere. A selected row shows its tick and nothing else: no color behind it, and no circles on the rest. Swipes rest as long as something is selected.

## Cards

In Pieces.kt and SettingsParts.kt.

| Part | Use it for |
| --- | --- |
| `Panel` | Most cards. It keeps the room to the edges. |
| `RowCard` | A list whose rows go from edge to edge, and that can grow. |
| `ListCard` | One thing on each line, as in Settings, with a small title if it has one. |
| `CardShell` | Only the card itself, if none of the three fits. |
| `CardLine` | The thin line between rows that go from edge to edge. It starts where the words start. |
| `InnerLine` | The same line inside a `Panel`, which keeps the room by itself. |
| `Heading` | The name of a card or a sheet. |
| `Subheading` | A group inside a card, and the name of a card in Settings. |
| `GroupTitle` | The name above a group of cards. |
| `CardNote` | A remark below a card. |
| `Hint` | A quiet line of text. |
| `Problem` | A warning. |
| `Liner` | Things side by side in one line. |

## Lines in a ListCard

In SettingsParts.kt. Each one fills the line, and all of the line can be tapped.

| Part | Use it for |
| --- | --- |
| `SettingRow` | Opens something, and says how it stands now. |
| `SwitchRow` | On or off. |
| `ValueRow` | A name with a value or a field at the right. |
| `WideValueRow` | The same for a wide value, which moves below the name on a narrow screen. |
| `ChoiceRow` | One of a few answers below each other. |
| `TaskRow` | Does something at once, and then says how that went. |
| `HeightFields`, `BirthDate`, `SexChoice`, `BodyFat` | The details of a person. They are the same in About me and in the question that asks for them. `HeightFields` also takes the inches before the feet. In AboutMe.kt. |
| `CardRow` | The empty line for anything else. |
| `Words` | The name and the quiet line below it in a `CardRow`. |

## Readings

| Part | Use it for |
| --- | --- |
| `BurnBar` | How much of the burned calories was active and at rest, and how much of the day is left. In DiaryHealth.kt. |
| `GoalKey` | Names a line of a chart below the graph. Dashes are a goal, and dots a guess or the day from which the numbers are counted in another way (`since` of `ReportChart`). In ReportChart.kt. |

## Choosing

| Part | Use it for |
| --- | --- |
| `Chips` | A few short choices, or tabs when `flat`. In Pieces.kt. |
| `PictureChoice` | Choices that are shown as small pictures. In SettingsParts.kt. |
| Boxes of icons and colors | The chosen box has a 1.5 dp frame in the primary color, and keeps its background. Boxes that stand above each other have the same number in each row, so that they line up. In MealIcons.kt and Pictures.kt. |

## Pages, sheets, and fields

| Part | Use it for |
| --- | --- |
| `PageHeader` | The title of every page, with the arrow back. In Controls.kt. |
| `Sheet` | A full page on top of the tabs. In Picker.kt. |
| `AskSheet` | A card from the bottom of the screen: every one of them, with its title. In SettingsParts.kt. |
| `BottomCard` | The sheet under `AskSheet`. Pages don't use it themselves. |
| `Passing` | Around a sheet, so that it slides away after a choice. |
| `Input` | Every field to type in. `FieldLook` says how it looks. In Controls.kt. |
| `StartTyping` | Puts the cursor in the first field of a form. |
| `NameAndExtras` | The top of the page that fills in a food, the same for ingredients and recipes: the picture, the name, and the lines that open below it. In Pictures.kt. |
| `ExtraLine` | One of those lines, such as Details or Other names. In Pictures.kt. |
| `InlineSearch` | The search field. In Search.kt. |
| `PassphraseForm` | Asks for a passphrase. |
| `rememberFileSaver` | Saves a file where the person chooses. |
| `KeepPlace` | Keeps a list where it was left. |

## Signs of saving

MiraFit saves by itself. What a person sees then depends on what was done, and never on the page. Look for the kind of change here, and use the sign beside it.

| What was done | Sign | How |
| --- | --- | --- |
| One thing was changed on a page of Settings: a number, a name, a date, a choice, or a switch | "Saved" beside the title, and one vibration. A field that was typed in glows too. What can't be saved gives way to the old value, with an orange "Not saved". | The page saves with the `change` that `OpenedPage` wraps in `saidBy`. A box that opens once to ask for several things, such as the one for your details, needs a Save button. Fields are `SavedInput` or `AmountField`, and switches use `felt`, which keeps them from vibrating twice. In SaveSign.kt, Settings.kt, and Haptics.kt. |
| Something was added with a button, deleted, moved, or changed in a way that loses something | The bar with Undo, which says what happened | `DiaryKeeper.tell`, or `undoMessage` of `OpenDiary.save`. The page has to be in `undoPages` or `toldPages` in DiaryKeeper.kt. |
| Several fields were filled in that belong together | A Save button, then the bar with Undo | `Action`, or `PageAction` for a whole page |
| The result is in view at once: themes, corners, motion, hearts, the icon and color of a meal or a food, a food that was logged | No word | The plain `change` of `DiaryKeeper` |

- **Every control on a page follows the same line.** A date or a switch never stays silent beside a number that says "Saved". Only Appearance, where the whole app changes before one's eyes, has no word.
- **A word that stays on its line** is only for the units of an ingredient, which are kept before the ingredient is, and for backup files, which take a while (`TaskRow`). Don't use it anywhere else.
- **No silent change.** If none of these fits, ask the owner with a picture.
- A tap on what is chosen already changes nothing, and says nothing.
- A sheet covers the title, so "Saved" can't be seen there. What is asked on a sheet needs a button, or shows its result at once.
- Nothing may move when a sign appears.

## Movement and numbers that change

In Motion.kt, if nothing else is said. Everything that moves takes `QUICK` (100 ms), `NORMAL` (200 ms), or `SLIDE` (300 ms), and never a time of its own. **Reduced** only fades, and with **Off** everything is there at once. The parts below take care of that.

| Part | Use it for |
| --- | --- |
| `Counting` | An amount that can change while it is in view, such as the calories remaining, the goal, and steps. It counts from the old number to the new one, as fast as the bars. It never counts up from zero when a page opens. |
| `smoothProgress` | How full a bar is. |
| `fadingColor` | The color of a bar or a text that depends on an amount, such as green that turns orange. |
| `appears` | An amount that was not known before. It fades in where the dash was. A modifier. |
| `Fold` | What opens below a line, and closes again. |
| `enterMotion` | A page that comes into view. |
| `Underline` | The short line under tabs. |
| `Busy` | The spinner. Only for what takes long enough to be noticed. |

What comes in later must not be seen as a page that loads again:

1. **Begin with what is known.** A page opens with the last readings and their time, not with dashes or with another goal. `HealthPages` keeps them, and `DiaryKeeper.read` opens them before the Diary.
2. **Change once.** What is read when the app comes into view is shown in one go (`HealthPages.together`), after a second at the latest.
3. **Keep the room.** A line that fills in later stands there from the start. Nothing below it moves.
4. **Then let it move.** `Counting`, `fadingColor`, and `appears` come on top of these three and never replace them, or they only draw the eye to wrong numbers. No gray placeholders that shimmer.

## Decided, and not to be changed by the way

- A page that keeps what is filled in closes without a question, and the message below says so with Discard. `DiscardDraft` asks only for the Discard on the page itself, which has no Undo.
- Bars keep the heights they have on each page.
- The scan bar of an ingredient has its icon at the right, and "Add ingredient" in a recipe has the search at the left and the scan at the right.
- "Reset to default" keeps its outline, and "Reset" beside a name stays plain words.
- In the amount of a unit, the chosen unit is filled and has no frame.
