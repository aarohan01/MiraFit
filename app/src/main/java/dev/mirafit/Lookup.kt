package dev.mirafit

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

fun fromUSDA(line: String): Food {
    val row = line.split('\t')
    require(row.size == 7)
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
            mapOf("g" to 100.0),
            note = "USDA SR Legacy · FDC " + row[0],
            catalogOnly = true,
        )
        .withPortions()
        .also { it.check() }
}

@Composable
fun Lookup(d: Diary, save: (Diary) -> Unit, view: (Food) -> Unit) {
    var query by remember { mutableStateOf("") }
    InlineSearch(query, { query = it }, placeholder = "Search USDA foods")
    val scroll = rememberScrollState()
    LaunchedEffect(query) { scroll.scrollTo(0) }
    Column(
        Modifier.fillMaxWidth().verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Hint("7,793 offline USDA foods · Search by name or FoodData Central ID.")
        if (tokens(query).isEmpty()) return@Column
        val results = sharedFoodSearch(emptyList(), query)
        GroupedFoodResults(results, query) { f, _ ->
            val existing = d.foods.firstOrNull { it.key == f.key }
            CatalogSearchRow(existing ?: f, { view(existing ?: f) }) {
                SaveCatalogFood(d, existing ?: f, save)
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
fun SaveCatalogFood(d: Diary, food: Food, save: (Diary) -> Unit) {
    if (d.foods.any { it.key == food.key && !it.catalogOnly }) Hint("In kitchen")
    else TextAction({ save(d.saveCatalogFood(food)) }, edge = Edge.END) { Text("Save to kitchen") }
}
