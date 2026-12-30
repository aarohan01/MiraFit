package dev.mirafit

// TESTING ONLY. This model has no reference to a real diary, network client or credential.
internal val exampleProfiles = listOf("Read only", "Nutrition assistant", "Fitness coach", "Trusted assistant", "Custom")
internal val exampleReads = listOf("Meals", "Ingredients", "Recipes", "Nutrition goals", "Steps", "Active calories", "Total calories burned", "Sleep", "Weight")
internal val exampleWrites = listOf(
    "Log a meal", "Log several meals", "Create ingredients", "Create recipes", "Edit ingredients",
    "Edit recipes", "Correct entries", "Delete entries", "Adjust goals",
)

internal data class ExampleAccess(
    val preset: Int = 0,
    val reads: Set<String> = exampleReads.take(3).toSet(),
    val actions: List<String> = List(exampleWrites.size) { "Block" },
    val range: String = "30 days",
    val expiry: String = "90 days",
) {
    fun choose(index: Int): ExampleAccess {
        if (index == 4) return copy(preset = index)
        return copy(
            preset = index,
            reads = exampleReads.take(if (index == 0) 3 else 4).toSet(),
            actions = exampleWrites.indices.map { i ->
                when {
                    index == 0 || (index == 2 && i != 8) -> "Block"
                    index == 3 && i in listOf(0, 2, 3) -> "Auto"
                    else -> "Ask"
                }
            },
        )
    }
}

internal data class ExampleEvent(
    val key: String, val agent: String, val title: String, val time: String, val how: String,
    val kind: String, val label: String, val values: List<Triple<String, String, String>>,
    val impact: Int = 0,
) {
    val reversible get() = values.isNotEmpty()
}

internal val exampleEvents = listOf(
    ExampleEvent("gravy", "Luma", "Added chicken gravy", "12:42 PM", "Approved", "Meal", "Chicken gravy · Lunch",
        listOf(Triple("Portion", "—", "200 g"), Triple("Calories", "0 kcal", "340 kcal")), 340),
    ExampleEvent("rice", "Mira", "Changed rice portion", "12:35 PM", "Automatic", "Correction", "Cooked rice · Lunch",
        listOf(Triple("Portion", "150 g", "200 g"), Triple("Calories", "195 kcal", "260 kcal"),
            Triple("Protein", "4.1 g", "5.4 g"), Triple("Carbs", "42 g", "56 g"), Triple("Fat", "0.5 g", "0.6 g")), 65),
    ExampleEvent("breakfast", "Mira", "Added 3 breakfast items", "8:12 AM", "Automatic", "Meal", "Breakfast",
        listOf(Triple("Coffee", "—", "1 cup"), Triple("Eggs", "—", "2 boiled"), Triple("Apple", "—", "1 medium"),
            Triple("Calories", "0 kcal", "360 kcal")), 360),
    ExampleEvent("recipe", "Luma", "Edited chicken gravy", "7:50 AM", "Approved", "Recipe", "Chicken gravy · Kitchen",
        listOf(Triple("Oil", "30 g", "15 g"), Triple("Onion", "150 g", "120 g"), Triple("Calories", "1,020 kcal", "873 kcal"))),
    ExampleEvent("coffee", "Mira", "Changed coffee portion", "Yesterday", "Newer edit", "Correction", "Coffee", emptyList()),
    ExampleEvent("read", "Luma", "Read meal totals", "Yesterday", "7 days", "Read", "Meal totals", emptyList()),
)

internal data class AgentExamples(
    val connected: Boolean = true,
    val enabled: Boolean = true,
    val indicators: Boolean = true,
    val showOnToday: Boolean = false,
    val seen: Boolean = false,
    val synced: String = "2 min ago",
    val retention: String = "90 days",
    val status: String = "Waiting",
    val grants: Map<String, ExampleAccess> = mapOf("Mira" to ExampleAccess().choose(3), "Luma" to ExampleAccess().choose(1)),
    val name: String = "Mira",
    val draft: ExampleAccess = ExampleAccess(),
    val selected: String = "rice",
    val undone: Set<String> = emptySet(),
    val picked: Set<String> = emptySet(),
    val filter: String = "All",
    val period: String = "All dates",
    val kind: String = "All actions",
) {
    val access get() = grants[name] ?: draft
    val waiting get() = connected && status == "Waiting" && "Luma" in grants
    val allowed get() = waiting && enabled && grants.getValue("Luma").actions.first() != "Block"
    val events get() = exampleEvents.filter { it.key != "gravy" || status == "Added" }
    val visible get() = events.filter {
        (filter == "All" || it.agent == filter) &&
            (period == "All dates" || (period == "Yesterday") == (it.time == "Yesterday")) &&
            (kind == "All actions" || it.kind == kind)
    }
    val total get() = 745 + events.filterNot { it.key in undone }.sumOf { it.impact }
    val recent get() = events.filter { it.how == "Automatic" && it.key !in undone }.map { it.key }.toSet()

    fun decide(accept: Boolean): AgentExamples = when {
        !waiting || (accept && !allowed) -> this
        else -> copy(status = if (accept) "Added" else "Declined")
    }

    fun grant(next: ExampleAccess) =
        if (name in grants) copy(grants = grants + (name to next)) else copy(draft = next)

    fun remove(who: String) = copy(grants = grants - who,
        status = if (who == "Luma" && waiting) "Cancelled" else status)

    // A protected or stale selection fails as a unit.
    fun reverse(keys: Set<String>, redo: Boolean = false): AgentExamples {
        val eligible = events.filter { it.reversible && (it.key in undone) == redo }.map { it.key }
        if (keys.isEmpty() || !eligible.containsAll(keys)) return this
        return copy(undone = if (redo) undone - keys else undone + keys, picked = emptySet())
    }
}
