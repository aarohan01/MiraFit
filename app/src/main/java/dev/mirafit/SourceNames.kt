package dev.mirafit

import android.content.Context
import java.util.concurrent.ConcurrentHashMap

/**
 * Readable names for the apps and devices that wrote a health reading. Health Connect names them by
 * package, such as com.huami.watch.hmwatchmanager. Readings that were saved with a package name are
 * translated when they are shown.
 */
internal object SourceNames {
    private val known =
        mapOf(
            "com.huami.watch.hmwatchmanager" to "Zepp",
            "com.xiaomi.hm.health" to "Zepp Life",
            "com.etekcity.vesyncplatform" to "VeSync",
            "com.sec.android.app.shealth" to "Samsung Health",
            "com.google.android.apps.fitness" to "Google Fit",
            "com.google.android.apps.healthdata" to "Health Connect",
            "com.fitbit.FitbitMobile" to "Fitbit",
            "com.garmin.android.apps.connectmobile" to "Garmin Connect",
            "com.withings.wiscale2" to "Withings",
            "com.ouraring.oura" to "Oura",
            "com.whoop.android" to "WHOOP",
            "com.strava" to "Strava",
            "com.myfitnesspal.android" to "MyFitnessPal",
            "dev.mirafit.colorcheck" to "MiraFit",
        )

    // Android records some readings itself, under names such as com.android.healthconnect.phone.jd5b...
    private val devices =
        listOf("phone" to "This phone", "watch" to "Watch", "ring" to "Ring", "scale" to "Scale", "band" to "Band")

    /** Parts of a package name that say nothing about the app. */
    private val filler =
        setOf(
            "com", "org", "net", "io", "co", "de", "uk", "in", "eu", "me", "app", "apps", "android",
            "mobile", "client", "google", "health", "fitness", "wear", "www",
        )
    private val packageName = Regex("\\b[a-z][a-z0-9_]*(?:\\.[A-Za-z0-9_]+){2,}|\\b(?:com|org|net|io|app|dev)\\.[A-Za-z0-9_]+")
    private val labels = ConcurrentHashMap<String, String>()
    @Volatile private var installed: (String) -> String? = { null }

    fun connect(context: Context) {
        val manager = context.applicationContext.packageManager
        installed = { name ->
            runCatching { manager.getApplicationLabel(manager.getApplicationInfo(name, 0)).toString() }
                .getOrNull()
        }
    }

    fun app(name: String): String =
        known[name]
            ?: device(name)
            ?: labels[name]
            ?: installed(name)?.takeIf { it.isNotBlank() && it != name }?.also { labels[name] = it }
            ?: readable(name)

    private fun device(name: String): String? {
        val parts = name.lowercase().split('.', '_')
        if ("healthconnect" !in parts) return null
        return devices.firstOrNull { (kind, _) -> kind in parts }?.second ?: "Health Connect"
    }

    /** com.example.tracker becomes Example. */
    private fun readable(name: String): String {
        val parts = name.split('.')
        val word = parts.firstOrNull { it.isNotBlank() && it.lowercase() !in filler } ?: parts.last { it.isNotBlank() }
        return word.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }

    /** Replaces every package name in a text, which can list several sources. */
    fun inText(text: String): String {
        if ('.' !in text) return text
        return text.split(", ")
            .map { part -> packageName.replace(part) { app(it.value) } }
            .distinct()
            .joinToString()
    }
}

internal fun healthSource(context: Context, packages: Set<String>): String {
    SourceNames.connect(context)
    return packages.map(SourceNames::app).distinct().sorted().joinToString().ifEmpty { "Health Connect" }
}
