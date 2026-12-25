package dev.mirafit

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect

/** The installed apps, by package. The manifest names both, so Android lets each one see the other. */
internal const val STANDARD_APP = "dev.mirafit.colorcheck"
internal const val PREVIEW_APP = "dev.mirafit.debug"

private val previewName = Regex("(.+)-preview\\.(\\d+)")

/** A version name the way it is shown, so that "0.6.15-preview.1" from the build reads "0.6.15 · Preview 1". */
internal fun versionLabel(name: String): String =
    previewName.matchEntire(name)?.destructured?.let { (version, preview) -> "$version · Preview $preview" } ?: name

/** The version of an app on this phone, or null when it isn't installed. */
internal fun installedVersion(c: Context, app: String): String? =
    try {
        c.packageManager.getPackageInfo(app, PackageManager.PackageInfoFlags.of(0)).versionName?.let(::versionLabel)
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

/** This app first, then the other one of MiraFit and MiraFit Debug. */
private fun versions(c: Context): List<Pair<String, String>> {
    val preview = c.packageName == PREVIEW_APP
    val here = if (preview) "MiraFit Debug" else "MiraFit"
    val other = if (preview) "MiraFit" else "MiraFit Debug"
    return listOf(
        "$here (this app)" to installedVersion(c, c.packageName).orEmpty(),
        other to (installedVersion(c, if (preview) STANDARD_APP else PREVIEW_APP) ?: "Not installed"),
    )
}

/** The page behind Version in Settings. */
@Composable
fun Versions() {
    val c = LocalContext.current
    var apps by remember { mutableStateOf(versions(c)) }
    // The other app can be installed or updated while this page is open.
    LifecycleResumeEffect(Unit) {
        apps = versions(c)
        onPauseOrDispose {}
    }
    Panel {
        apps.forEachIndexed { i, (app, version) ->
            if (i > 0) HorizontalDivider()
            Column(
                Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Hint(app)
                Text(version)
            }
        }
    }
}
