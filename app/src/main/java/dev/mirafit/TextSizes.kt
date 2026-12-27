package dev.mirafit

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * All sizes of text in the app, each with the height of its line. A new text takes one of these and never a number of
 * its own. Widgets fit their large numbers to their space, and take everything smaller from here too.
 */
internal object TextSize {
    /** Names at the bottom bar, days, and the figures along a chart. */
    val TINY = 12.sp
    val TINY_LINE = 16.sp

    /** Buttons, tabs, choices, hints, and the lighter line below a name. */
    val SMALL = 13.sp
    val SMALL_LINE = 18.sp

    /** Names, amounts, and what you type. */
    val NORMAL = 15.sp
    val NORMAL_LINE = 20.sp

    /** Titles of cards, sheets, and foods. */
    val TITLE = 20.sp
    val TITLE_LINE = 26.sp

    /** The name of a page, the number a card is about, and the calorie goal where it is typed. */
    val PAGE = 24.sp
    val PAGE_LINE = 28.sp

    /** Calories while an ingredient is filled in. */
    val LARGE = 30.sp
    val LARGE_LINE = 36.sp

    /** Calories left today. */
    val HUGE = 36.sp
    val HUGE_LINE = 41.sp
}

/** Android's own styles in the app's font and sizes, for its buttons, fields, dialogs, and calendar. */
internal val typography =
    Typography().let { t ->
        fun TextStyle.sized(size: TextUnit, line: TextUnit = lineHeight) =
            copy(fontFamily = dm, fontSize = size, lineHeight = line)
        t.copy(
            displayLarge = t.displayLarge.sized(TextSize.HUGE, TextSize.HUGE_LINE),
            displayMedium = t.displayMedium.sized(TextSize.HUGE, TextSize.HUGE_LINE),
            displaySmall = t.displaySmall.sized(TextSize.HUGE, TextSize.HUGE_LINE),
            headlineLarge = t.headlineLarge.sized(TextSize.LARGE, TextSize.LARGE_LINE),
            headlineMedium = t.headlineMedium.sized(TextSize.PAGE, TextSize.PAGE_LINE),
            // The titles of dialogs look like the titles of cards and sheets.
            headlineSmall =
                t.headlineSmall.sized(TextSize.TITLE, TextSize.TITLE_LINE)
                    .copy(letterSpacing = (-0.5).sp, fontWeight = FontWeight.Bold),
            titleLarge = t.titleLarge.sized(TextSize.TITLE, TextSize.TITLE_LINE),
            titleMedium = t.titleMedium.sized(TextSize.NORMAL),
            titleSmall = t.titleSmall.sized(TextSize.SMALL),
            // Everything without a style of its own starts from this one. Closer letters keep long lines whole.
            bodyLarge = t.bodyLarge.sized(TextSize.NORMAL).copy(letterSpacing = 0.25.sp),
            bodyMedium = t.bodyMedium.sized(TextSize.SMALL),
            bodySmall = t.bodySmall.sized(TextSize.TINY),
            labelLarge = t.labelLarge.sized(TextSize.SMALL),
            labelMedium = t.labelMedium.sized(TextSize.TINY),
            labelSmall = t.labelSmall.sized(TextSize.TINY, TextSize.TINY_LINE),
        )
    }
