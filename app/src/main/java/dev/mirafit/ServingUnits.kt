package dev.mirafit

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

data class UnitAmount(val unit: String, val amount: Double) {
    val label
        get() = wheelNumber(amount) + " " + displayUnit(unit)
}

/**
 * One amount of a food in several units, such as 100 g and 1 cup. The nutrition values are for the
 * first. An added weight brings the other weights with it, and an added volume the other volumes.
 * The wheels hold the next one to add.
 */
@Stable
class ServingUnits(start: List<UnitAmount> = emptyList()) {
    val added = mutableStateListOf<UnitAmount>().apply { addAll(start) }
    var unit by mutableStateOf("g")
        private set

    var amount by mutableDoubleStateOf(100.0)

    /** Until something is added, the wheels say what the values are for. */
    private var assumed by mutableStateOf(true)

    init {
        if (start.isNotEmpty()) next()
    }

    val reference: UnitAmount?
        get() =
            added.firstOrNull() ?: UnitAmount(unit, amount).takeIf { assumed && amount.positive() }

    /** Units that are neither added nor converted from an added one. */
    val free: List<String>
        get() {
            val known = added.associate { it.unit to it.amount }
            return standardUnits.filter { it !in known && equalAmount(known, it) == null }
        }

    /** What [row] is in the other units of its kind. Only the first weight and the first volume convert. */
    fun converted(row: UnitAmount): List<UnitAmount> {
        val kind = added.filter { sameKind(it.unit, row.unit) }
        if (kind.firstOrNull() != row) return emptyList()
        return standardUnits.filter { unit -> kind.none { it.unit == unit } }
            .mapNotNull { unit -> equalAmount(mapOf(row.unit to row.amount), unit)?.let { UnitAmount(unit, it) } }
    }

    /** Turns the wheels to [next]. */
    fun choose(next: String) {
        if (next == unit) return
        unit = next
        amount = startAmount()
    }

    fun add() {
        val row = UnitAmount(unit, amount)
        if (!amount.positive() || added.any { it.unit == unit }) return
        added += row
        next()
    }

    fun remove(row: UnitAmount) {
        added -= row
        assumed = true
        if (unit !in free) next()
    }

    /** A scanned label states one amount. Other units no longer match it. */
    fun replace(row: UnitAmount) {
        added.clear()
        added += row
        next()
    }

    /** A label without a readable amount leaves it open, so 100 g is not assumed. */
    fun clear() {
        added.clear()
        assumed = false
    }

    fun units(): LinkedHashMap<String, Double> {
        val rows = added.toList().ifEmpty { listOfNotNull(reference) }
        return rows.associateTo(linkedMapOf()) { it.unit to it.amount }
    }

    private fun next() {
        unit = listOf("g", "unit", "cup").firstOrNull { it in free } ?: free.firstOrNull() ?: return
        amount = startAmount()
    }

    private fun startAmount(): Double = if (unit == "g" || unit == "ml") 100.0 else 1.0
}

/** The amounts to list for a saved food, without those that only convert another one. */
internal fun Food.servingUnits(): List<UnitAmount> {
    val rows = linkedMapOf<String, Double>()
    units.forEach { (unit, amount) ->
        val converted = equalAmount(rows, unit)
        if (converted == null || kotlin.math.abs(converted - amount) > amount * 1e-6) rows[unit] = amount
    }
    return rows.map { UnitAmount(it.key, it.value) }
}

@Composable
fun ServingUnitsEditor(serving: ServingUnits) {
    Heading("Amount & units")
    val reference = serving.added.firstOrNull()
    Hint(
        if (reference == null)
            "Set the amount the nutrition values are for, such as 100 g or 1 cup, and add it. Other weights or volumes are added with it."
        else "The nutrition values are for " + reference.label +
            ". Units shown under an amount were worked out from it, and you can log with them too."
    )
    serving.added.forEachIndexed { i, row ->
        key(row.unit) {
            Liner {
                Column(Modifier.weight(1f)) {
                    Text(
                        (if (i == 0) "" else "= ") + row.label,
                        fontWeight = if (i == 0) FontWeight.Bold else FontWeight.Medium,
                    )
                    val converted = serving.converted(row)
                    if (converted.isNotEmpty())
                        Hint("= " + converted.joinToString(" · ") { it.amount.shown() + " " + displayUnit(it.unit) })
                }
                IconButton({ serving.remove(row) }) {
                    Icon(Icons.Default.Close, "Remove " + row.label, Modifier.size(19.dp))
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
    val free = serving.free
    if (free.isNotEmpty()) UnitEntry(serving, free)
}

@Composable
private fun UnitEntry(serving: ServingUnits, free: List<String>) {
    val turn = serving.unit to serving.added.size
    var typing by remember(turn) { mutableStateOf(false) }
    var text by remember(turn) { mutableStateOf("") }
    // The wheel keeps an odd number, such as a conversion, as one of its choices.
    var exact by remember(turn) { mutableDoubleStateOf(serving.amount) }
    val request = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    fun finish() {
        if (!serving.amount.positive()) return
        exact = serving.amount
        typing = false
        keyboard?.hide()
    }
    Row(
        Modifier.fillMaxWidth().semantics { testTag = "unit entry" },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (typing)
            Column(Modifier.weight(1f)) {
                Input(
                    "Amount (" + displayUnit(serving.unit) + ")",
                    text,
                    true,
                    Modifier.fillMaxWidth().focusRequester(request),
                ) {
                    text = it
                    serving.amount = it.toDoubleOrNull() ?: 0.0
                }
                TextButton(::finish, enabled = serving.amount.positive()) { Text("Done") }
                LaunchedEffect(Unit) {
                    request.requestFocus()
                    keyboard?.show()
                }
            }
        else
            PortionWheel(
                wheelAmounts(serving.unit, exact),
                serving.amount,
                "Amount",
                Modifier.weight(1f),
                reset = turn,
                format = ::wheelNumber,
                onCenterTap = {
                    text = precise(serving.amount)
                    typing = true
                },
            ) {
                serving.amount = it
            }
        PortionWheel(
            free,
            serving.unit,
            "Unit",
            Modifier.weight(1f),
            format = { if (it == "unit") "count / unit" else displayUnit(it) },
            onChoose = serving::choose,
        )
    }
    OutlinedButton(
        {
            finish()
            serving.add()
        },
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        enabled = serving.amount.positive(),
        shape = ControlShape,
    ) {
        Icon(Icons.Default.Add, null, Modifier.size(19.dp))
        Spacer(Modifier.width(6.dp))
        Text("Add " + UnitAmount(serving.unit, serving.amount).label)
    }
}
