package dev.mirafit

import androidx.compose.runtime.*

/**
 * The way to a new ingredient from inside Add food or a recipe: the scan of a package, or the empty form right away.
 * While one of them is open, it covers the page that it was opened from.
 */
@Stable
internal class NewIngredient(scanning: Boolean = false) {
    enum class Step { SCAN, FORM }

    var step by mutableStateOf(if (scanning) Step.SCAN else null)
        private set

    /** What a scan brought along for the form. */
    var scanned by mutableStateOf<Scanned?>(null)
        private set

    fun scan() {
        scanned = null
        step = Step.SCAN
    }

    fun fillIn() {
        scanned = null
        step = Step.FORM
    }

    fun fillIn(found: Scanned) {
        scanned = found
        step = Step.FORM
    }

    fun close() {
        step = null
    }

    internal companion object {
        private class Kept(val step: Step?, val scanned: Scanned?)

        val saver =
            keptAs<NewIngredient, Kept>(Kept::class.java, { Kept(it.step, it.scanned) }) { kept ->
                NewIngredient().apply {
                    step = kept.step
                    scanned = kept.scanned
                }
            }
    }
}
