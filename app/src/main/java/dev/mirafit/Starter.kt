package dev.mirafit

// Per 100 g unless the last field specifies another basis. Estimates, not brand label claims.
private val starter =
    """
thigh|Chicken thigh • raw skinless meat|121|19.7|0|4.1|0
roast|Chicken thigh • cooked skinless|179|24.8|0|8.2|0
breast|Chicken breast • raw|120|22.5|0|2.6|0
egg|Egg • boiled|78|6.3|0.6|5.3|0|egg|1|50
rice|Rice • white cooked|130|2.7|28.2|0.3|0.4
dry|Basmati rice • dry|360|8|79|0.7|1
oats|Rolled oats|379|13.2|67.7|6.5|10.1
atta|Whole wheat atta|340|13.2|72|2.5|10.7
toor|Toor dal • dry|343|21.7|62.8|1.5|15
matar|Safed matar • dry|341|24.6|60.4|1.2|25.5
chana|Chana • dry|378|20.5|63|6|12.2
chick|Chickpeas • cooked|164|8.9|27.4|2.6|7.6
moong|Moong dal • dry|347|23.9|62.6|1.2|16.3
greek|Greek yogurt • nonfat|59|10.2|3.6|0.4|0
dahi|Dahi • whole milk|61|3.5|4.7|3.3|0
milk|Whole milk|62|3.2|4.8|3.3|0|ml|100
choc|Chocolate milk|83|3.3|10.3|3.4|0.8|ml|100
skim|Skim milk powder|362|36|52|0.8|0
whey|Whey isolate • check ISO100 label|120|25|2|1|0|scoop|1|32
coffee|Brewed coffee|1|0.1|0|0|0|ml|100
apple|Apple • with skin|52|0.3|13.8|0.2|2.4
pine|Pineapple in juice • drained|60|0.5|15.6|0.1|1.3
banana|Banana • peeled|89|1.1|22.8|0.3|2.6
oil|Cooking oil|119|0|0|13.5|0|tbsp|1|13.5
ghee|Ghee|900|0|0|100|0
nut|Cashews • raw|553|18.2|30.2|43.9|3.3
onion|Red onion|40|1.1|9.3|0.1|1.7
tomato|Tomato|18|0.9|3.9|0.2|1.2
potato|Potato • raw|77|2|17.5|0.1|2.1
garlic|Garlic|149|6.4|33.1|0.5|2.1
ginger|Ginger|80|1.8|17.8|0.8|2
gg|Ginger garlic paste|115|4|25|0.7|2
lemon|Lemon juice|22|0.4|6.9|0.2|0.3
chilli|Red chilli powder|318|12|57|17|27
fresh|Green chilli|40|2|9|0.2|1.5
cumin|Cumin powder|375|17.8|44|22|10.5
coriander|Coriander powder|298|12|55|18|42
turmeric|Turmeric|312|9.7|67|3.3|22.7
masala|Garam masala • generic|350|12|54|13|23
pepper|Black pepper|251|10|64|3.3|25
sugar|Sugar|400|0|100|0|0
salt|Salt|0|0|0|0|0
water|Water|0|0|0|0|0|ml|100
"""
        .trimIndent()

fun seed(): Diary {
    var d =
        Diary(
            foods =
                starter.lines().map { line ->
                    val a = line.split('|')
                    val units =
                        linkedMapOf(
                            (a.getOrNull(7) ?: "g") to (a.getOrNull(8)?.toDouble() ?: 100.0)
                        )
                    a.getOrNull(9)?.let { units["g"] = it.toDouble() }
                    Food(
                        a[0],
                        a[1],
                        Nutrition(
                            a[2].toDouble(),
                            a[3].toDouble(),
                            a[4].toDouble(),
                            a[5].toDouble(),
                            a[6].toDouble(),
                        ),
                        units,
                    )
                }
        )
    fun add(
        key: String,
        name: String,
        count: Int,
        vararg items: Pair<String, Int>,
        g: Int? = null,
        unit: String = "serving",
    ) {
        val parts =
            items.map { (k, a) ->
                val u = d.food(k).units
                Portion(k, a.toDouble(), if ("g" in u && !d.food(k).recipe) "g" else u.keys.first())
            }
        d =
            d.copy(
                foods = d.foods + d.recipe(name, parts, count.toDouble(), unit, g?.toDouble(), key)
            )
    }
    add(
        "cup",
        "Usual coffee • estimate",
        1,
        "coffee" to 100,
        "milk" to 120,
        "skim" to 6,
        unit = "cup",
    )
    add("bowl", "Protein oats", 1, "oats" to 30, "choc" to 70, "whey" to 10, "greek" to 120)
    add(
        "tikka",
        "Tikka • example",
        4,
        "thigh" to 1600,
        "dahi" to 240,
        "gg" to 60,
        "lemon" to 35,
        "masala" to 12,
        "chilli" to 15,
        "oil" to 27,
        unit = "pack",
    )
    add(
        "gravy",
        "Chicken gravy • example",
        2,
        "tikka" to 1,
        "onion" to 125,
        "nut" to 15,
        "oil" to 14,
        g = 600,
    )
    add("plate", "Gravy & rice • example", 1, "gravy" to 1, "rice" to 150, unit = "plate")
    return d.copy(favorites = setOf("cup", "bowl", "rice", "egg")).validate()
}
