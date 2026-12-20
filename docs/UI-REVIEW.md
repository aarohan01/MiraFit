# MiraFit 0.6.3 design correction

## 0.6.4 phone feedback

- Settings, Reports and Kitchen actions share the same rectangular button shape. Browse tabs retain their underline.
- The recipe ingredient search starts above the footer and moves to the top when active. Done and Back restore the footer and retain the added ingredients.
- USDA references remain available offline. Using one in a recipe or the Diary preserves its data without listing it under Kitchen Foods. Save to kitchen is optional.
- Quantity and unit have independent scroll wheels. Tap the selected amount for exact entry. Calories and protein update as the portion changes.
- The Health screen shows permission status, last check, source and date per metric, and distinguishes missing permissions from missing data or a read failure.

The three Galaxy screenshots show a reserve of unused vertical space above SwiftKey, a rounded full-height modal with a right-side backward navigation icon, and browse filters pressed against the search outline. Rohan asked to continue with the correction.

| Area | Change |
|---|---|
| Keyboard | Hide bottom navigation during IME, consume Scaffold padding before adding IME insets, pin Kitchen search above its own scrollable results, hide non-essential Kitchen heading and filters while typing. |
| Full pages | Replace full-height sheets with integrated rectangular app pages under system bars. Top-level close stays on right; child back goes left. The existing brief content-enter motion remains; native sheet-swipe dismissal is no longer part of full-page navigation. |
| Spacing | Separate header, search, browse filters and content. Flat selection tabs use an accent underline and reflow on narrow widths. Reduce excessive corner radii on cards, inputs and action buttons, retaining round icon targets and familiar portion presets. |
| Add food | Hide unused disabled footer and extra meal controls while searching with keyboard open. Preserve category/date, quantity edits and previously selected foods. |

Galaxy SwiftKey and gesture navigation require physical-device confirmation. Automated tests exercise synthetic IME insets and screen layouts. No database schema, calorie arithmetic, themes or integration changes.

---

# MiraFit 0.6.2 UI/UX review

The user reported a clipped Favorites bubble in Add food and asked for natural, optional transitions. The attached screenshot displays the pre-0.6.1 result list, but the unbounded horizontal chip row also remained in the 0.6.1 source. The user clarified that "eg" matching eggplant is correct; only the incorrect egg image was the issue.

## Implemented

| Area | Finding | Change |
|---|---|---|
| Browse chips | Horizontal scroll clipped the end of Favorites, with no indication there was more. | Measure labels at current font scale; compact pills fit when possible, wrap if space is insufficient. No hidden filter. Apply same control across catalog, dates, categories, themes and recipe detail. |
| Screen motion | Instant screen replacement can feel abrupt. Long overlapping exits might delay input and create duplicate UI actions. | Enter-only 145 ms subtle fade/8 dp translation, or 90 ms fade-only; no outgoing interactive screen. Off removes app effects. |
| Tap feedback | Existing platform ripple was not enough for the desired feel. | Brief 3.5% press scale (70/110 ms) on key controls; no action delay. Stronger filled check for selected foods. |
| Progress | Intake bars jump when a serving is logged. | Short visual interpolation, unchanged final values, thresholds and selected theme colors. |
| Sheets and quantities | Closing via X removed a sheet immediately; inner screens could inherit a long list's scroll position. | Native hide animation for the close action; distinct Back behavior on inner pages and independent scroll state. Native system gestures remain. |
| Responsive food rows | A large portion label can steal width from the name and details. | Stack quantity/actions beneath the identity only on narrow rows, large font sizes or very long portion labels. |
| Date/meal controls | Long names, dates and Undo could squeeze header text. | Adaptive diary action row and logging header; preserve date, quick add and category selection. |
| Search and logging | A selected food can become invisible when another query is entered. | Add Review selected foods shortcut to show selected quantities; clear query without clearing selections. Search scrolling returns to the start on query changes. |
| Artwork | Substring image matching misrepresented eggplant, eggnog and other foods. | Retain 0.6.1 exact food-identity artwork and prefix search. Generic fallback for unsourced images. Differing preparations of a food may share the same representative icon. |

## Motion settings

Settings > Appearance > App motion. Subtle (default), Reduced (fade only), Off (no additional app-specific transitions). The preference is saved locally, not in meal backup data. Android's native system dialogs, sheets and ripples retain platform animation behavior. Custom effects do not delay the actual click action. Device frame pacing has not been physically benchmarked.

## Remaining design work (not changed in this patch)

1. Reports: replace manual custom dates with a date-range picker; Phase 2 weight/calorie expenditure/steps charts remain deferred until Rohan confirms Phase 1.
2. Settings: optional collapsible sections or shortcuts to long-form backup and Mira setup. Keep current controls accessible.
3. Recipes and logging: continue monitoring actual Galaxy keyboard, scanner, lengthy ingredient names and accessibility display sizes; no meal-prep inventory or batch workflow.
4. Search: expand verified household/count portions and explore more advanced semantic ranking only after collecting real query failures.
5. Mira integration: prioritize round-trip phone/inbox workflow after this UI patch is accepted.

No diary/recipe schema, nutrient arithmetic, theme palette or health data was intentionally changed in this UI-only patch.
