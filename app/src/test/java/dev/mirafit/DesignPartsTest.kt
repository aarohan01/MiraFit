package dev.mirafit

import java.io.File
import org.junit.Assert.*
import org.junit.Test

/** Keeps pages from drawing their own copy of a shared part, and docs/DESIGN.md from missing one. */
class DesignPartsTest {
    private val sources = File("src/main/java/dev/mirafit").listFiles { f -> f.extension == "kt" }!!.associate { it.name to it.readText() }
    private val guide = File("../docs/DESIGN.md").readText()

    /** Fails when [what] stands in any file but those that are [allowed] to have it. */
    private fun only(what: String, use: String, vararg allowed: String) {
        val found = Regex(what)
        val wrong = sources.filter { (name, text) ->
            name !in allowed && text.lines().any { !it.startsWith("import ") && found.containsMatchIn(it) }
        }.keys
        assertTrue("$wrong: use $use instead. See docs/DESIGN.md", wrong.isEmpty())
    }

    @Test
    fun iconsAreFromOneSet() {
        val wrong = sources.filterValues { "compose.material.icons" in it }.keys
        assertTrue("$wrong: use Glyph with R.drawable.ic_* instead. See docs/DESIGN.md", wrong.isEmpty())
    }

    @Test
    fun pagesUseTheSharedParts() {
        only("""R\.drawable\.ic_check\b""", "PickTick", "Parts.kt")
        only("""R\.drawable\.ic_x\b""", "Cross", "Parts.kt")
        only("""R\.drawable\.ic_chevron""", "LeadsOn, Unfolds or Arrow", "Parts.kt")
        only("""R\.drawable\.ic_arrowleft\b""", "PageHeader", "Controls.kt")
        only("""R\.drawable\.ic_dots\b""", "FoodMenu", "Parts.kt")
        only("""\bDropdownMenu""", "ChoiceButton or FoodMenu", "Parts.kt")
        only("""\bHorizontalDivider\b""", "CardLine or InnerLine", "Parts.kt")
        only("""shape = CardShape\b""", "Panel, RowCard, ListCard or CardShell", "Pieces.kt")
        only("""\b(ModalBottomSheet|BottomCard)\(""", "AskSheet", "SettingsParts.kt")
        only("""\b(colorScheme|c|colors)\.error\b""", "Removes, or Problem for a warning", "Parts.kt", "Controls.kt", "SwipeToDelete.kt")
    }

    @Test
    fun theGuideHasEverySharedPart() {
        val part = Regex("""@Composable\n(?:@.*\n)*(?:internal )?fun (?:<[^>]*> )?(?:\w+\.)?(\w+)\(""")
        for (file in listOf("Parts.kt", "Controls.kt", "Pieces.kt", "SettingsParts.kt")) {
            val parts = part.findAll(sources.getValue(file)).map { it.groupValues[1] }.toList()
            assertTrue("$file has parts", parts.size > 5)
            assertEquals("$file: add these to docs/DESIGN.md", emptyList<String>(), parts.filter { "`$it`" !in guide })
        }
    }
}
