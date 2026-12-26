package dev.mirafit

// TESTING ONLY. Never merge.
internal object Counts {
    val hits = java.util.concurrent.ConcurrentHashMap<String, Int>()
    fun hit(name: String) { hits.merge(name, 1, Int::plus) }
}
