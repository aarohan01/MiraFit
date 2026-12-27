package dev.mirafit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

// TESTING ONLY. Never merge. Tries sizes for the lists in Kitchen.
class Trial(val name: TextUnit, val nameLine: TextUnit, val rest: TextUnit, val restLine: TextUnit, val medium: Boolean = false)

val trials =
    mapOf(
        "p2" to Trial(16.sp, 21.sp, 14.sp, 18.sp),
        "s15" to Trial(15.sp, 20.sp, 13.sp, 17.sp),
        "m16" to Trial(16.sp, 21.sp, 14.sp, 18.sp, true),
        "m16s" to Trial(16.sp, 21.sp, 12.sp, 16.sp, true),
        "b16s" to Trial(16.sp, 21.sp, 12.sp, 16.sp),
        "b14" to Trial(14.sp, 18.sp, 12.sp, 16.sp),
        "b14l" to Trial(14.sp, 18.sp, 14.sp, 18.sp),
    )
var trial by mutableStateOf(trials.getValue("p2"))
