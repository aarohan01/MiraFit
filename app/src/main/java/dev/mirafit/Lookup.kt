package dev.mirafit

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

/** A line of usda.tsv: FDC ID, name, the nutrition of 100 g, and units with their grams. See catalog.py. */
fun fromUSDA(line: String): Food {
    val row = line.split('\t')
    require(row.size == 8)
    val n =
        Nutrition(
            row[2].toDouble(),
            row[3].toDouble(),
            row[4].toDouble(),
            row[5].toDouble(),
            row[6].toDoubleOrNull(),
        )
    return Food(
            "fdc_" + row[0],
            usdaTitle(row[1]).stored(),
            n,
            mapOf("g" to 100.0) + unitsOf(row[7]),
            note = "USDA SR Legacy · FDC " + row[0],
            catalogOnly = true,
        )
        .withPortions()
        .also { it.check() }
}

@Composable
fun Lookup(d: Diary, place: KitchenPlace, change: ((Diary) -> Diary) -> Unit, view: (Food) -> Unit) {
    val query = place.usda
    InlineSearch(query, { place.usda = it }, label = "Search USDA foods")
    Column(
        Modifier.fillMaxWidth().verticalScroll(place.scroll),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Hint("7,793 USDA foods and 221 Indian dishes, offline. Search by name or FoodData Central ID.")
        if (tokens(query).isEmpty()) return@Column
        val results = sharedFoodSearch(emptyList(), query)
        GroupedFoodResults(results, query) { f, _ ->
            val existing = d.foods.firstOrNull { it.key == f.key }
            CatalogSearchRow(existing ?: f, { view(existing ?: f) }) {
                SaveCatalogFood(d, existing ?: f, change)
            }
        }
    }
}

fun Diary.saveCatalogFood(food: Food): Diary {
    val stored = foods.firstOrNull { it.key == food.key }
    val saved = (stored ?: food).copy(catalogOnly = false)
    return copy(
        foods =
            if (stored == null) foods + saved
            else foods.map { if (it.key == saved.key) saved else it }
    )
}

@Composable
fun SaveCatalogFood(d: Diary, food: Food, change: ((Diary) -> Diary) -> Unit) {
    if (d.foods.any { it.key == food.key && !it.catalogOnly }) Hint("In kitchen")
    else TextAction({ change { it.saveCatalogFood(food) } }, edge = Edge.END) { Text("Save to kitchen") }
}
