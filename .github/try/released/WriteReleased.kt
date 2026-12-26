package dev.mirafit

// TESTING ONLY. Runs in the released 0.7.1 and writes a diary with its own code.

import java.io.File
import java.time.LocalDate
import org.junit.Test

class WriteReleased {
    @Test
    fun write() {
        val today = LocalDate.of(2026, 12, 26)
        val pass = "fixture-only"
        val old = decode(javaClass.getResourceAsStream("/diary0618.json")!!.bufferedReader().readText()).catalogUpdate()
        val product = readProduct("8901234567890", """{"product":{"product_name":"Masala Oats","brands":"Acme","quantity":"400 g","serving_quantity":40,
            "nutriments":{"energy-kcal_100g":390,"proteins_100g":11.5,"carbohydrates_100g":65,"fat_100g":8.2}}}""")!!.food!!
        val dish = File("src/main/assets/dishes.tsv").readLines().map { fromDish(it).first }.first { "Dal" in it.name || "dal" in it.name }
        var d = old.include(listOf(product, dish), listOf(Portion(product.key, 1.0, SERVING), dish.standard()))
        d = d.put("2026-12-25", 0, Portion(product.key, 1.0, SERVING)).put("2026-12-26", 2, dish.standard())
            .recordWeight(today.minusDays(1), 81.6)
            .withFixedGoal(today.minusDays(1))
        d = d.withGoalByWeight(today, 81.6).copy(favorites = d.favorites + product.key).validate()
        val json = encode(d)
        val out = File("build/released").apply { mkdirs() }
        File(out, "diary0701.json").writeText(json)
        File(out, "diary0701.mfit").writeBytes(backup(d, pass, mapOf("photo" to byteArrayOf(7, 8, 9))))
        File(out, "diary0701.mfr").writeBytes(encryptedRecoveryCopy(json, pass))
        File(out, "diary0701.mfh").writeBytes(healthFile(d, pass))
    }
}
