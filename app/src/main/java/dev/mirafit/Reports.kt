package dev.mirafit

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import java.time.LocalDate

@Composable
fun Reports(d: Diary, initial: LocalDate) {
    var day by remember { mutableStateOf(initial) }
    var period by remember { mutableIntStateOf(1) }
    var from by remember { mutableStateOf(initial.minusDays(6).toString()) }
    var to by remember { mutableStateOf(initial.toString()) }
    Chips(listOf("Day", "Week", "Month", "Custom"), period) { period = it }
    fun move(x: Long) {
        day =
            when (period) {
                0 -> day.plusDays(x)
                1 -> day.plusWeeks(x)
                else -> day.plusMonths(x)
            }
    }
    val (a, b) =
        if (period == 3) {
            Input("Start · YYYY-MM-DD", from) { from = it }
            Input("End · YYYY-MM-DD", to) { to = it }
            runCatching { LocalDate.parse(from) to LocalDate.parse(to) }.getOrNull() ?: return
        } else range(day, period)
    if (b < a) {
        Hint("Check dates")
        return
    }
    if (period != 3)
        Liner {
            IconButton({ move(-1) }) { Icon(Icons.Default.KeyboardArrowLeft, "Earlier") }
            TextButton({ day = LocalDate.now() }, Modifier.weight(1f)) {
                Text(if (a == b) a.toString() else "$a — $b")
            }
            IconButton({ move(1) }) { Icon(Icons.Default.KeyboardArrowRight, "Later") }
        }
    val r = Report(d, a, b)
    Panel {
        Nutrients(r.totals, "Period total")
        Hint("${r.days.size} logged days · ${r.done.size} marked complete")
        r.average?.let {
            Nutrients(it, "Average per complete day")
            Hint(
                "Protein goal reached on " +
                    r.done.count { (r.days[it]?.knownProtein ?: 0.0) >= d.protein } +
                    " complete days"
            )
        } ?: Hint("Mark a day complete in Diary to include it in the average.")
    }
    if (period == 1 || period == 2) {
        val last = if (period == 1) a.minusWeeks(1) else a.minusMonths(1)
        val stop = if (LocalDate.now() in a..b) LocalDate.now() else b
        val nDays = java.time.temporal.ChronoUnit.DAYS.between(a, stop)
        val current = Report(d, a, stop)
        val previous = Report(d, last, minOf(last.plusDays(nDays), a.minusDays(1)))
        Panel {
            Heading("Daily averages")
            Hint("Complete days only · matched elapsed dates")
            Text("Selected · " + (current.average?.summary() ?: "No complete days"))
            Text("Previous · " + (previous.average?.summary() ?: "No complete days"))
        }
    }
    Panel {
        Heading("By meal")
        d.categories.forEachIndexed { i, s ->
            val n = r.byCategory(i)
            Text(
                s +
                    " · " +
                    (if (r.totals.kcal > 0) (100 * n.kcal / r.totals.kcal).f() + "%" else "—")
            )
            Hint(n.summary())
        }
    }
    Panel {
        Heading("By day")
        (r.days.keys + d.health.keys.filter { it in a.toString()..b.toString() })
            .sortedDescending()
            .forEach { dayKey ->
                val n = r.days[dayKey]
                Text(dayKey + if (dayKey in d.complete) " · complete" else " · partial")
                Hint(n?.summary() ?: "No meals")
                d.health[dayKey]?.let { v ->
                    Hint(
                        "Weight ${v.kg?.f()?:"—"} kg · Steps ${v.steps?.f()?:"—"} · Total burn ${v.burn?.f()?:"—"} kcal"
                    )
                    if (
                        n != null &&
                            dayKey in d.complete &&
                            LocalDate.parse(dayKey) < LocalDate.now()
                    )
                        v.deficit(n)?.let {
                            Hint(
                                if (it >= 0) "Estimated deficit ${it.f()} kcal"
                                else "Estimated surplus ${(-it).f()} kcal"
                            )
                        }
                }
            }
    }
    Panel {
        Heading("Foods & recipes")
        r.entries
            .groupBy { it.portion.food }
            .mapValues { it.value.map { e -> e.n }.total() }
            .entries
            .sortedByDescending { it.value.kcal }
            .forEach { (k, n) ->
                FoodName(d.food(k))
                Hint(n.summary())
            }
    }
}
