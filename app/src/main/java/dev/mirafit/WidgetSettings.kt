package dev.mirafit

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.util.SizeF
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.ZonedDateTime
import kotlinx.coroutines.*

/** The choices for one widget. Android opens it from the widget itself, after a long press. */
class WidgetSettings : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        // Every choice is saved at once, so the widget stays however this page is left.
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        val kind = Widgets.placed(this)[id]
        if (kind == null) {
            finish()
            return
        }
        enableEdgeToEdge()
        loadCorners(this)
        setContent { MiraTheme(Color.Transparent) { WidgetPage(id, kind, ::finish) } }
    }
}

/** The names of the widgets, as in Android's list. */
internal val WidgetKind.title: Int
    get() =
        when (this) {
            WidgetKind.TODAY -> R.string.widget_today
            WidgetKind.FOODS -> R.string.widget_foods
            WidgetKind.ADD -> R.string.widget_add
            WidgetKind.MEALS -> R.string.widget_meals
            WidgetKind.MACROS -> R.string.widget_macros
            WidgetKind.ACTIVITY -> R.string.widget_activity
            WidgetKind.WEEK -> R.string.widget_week
            WidgetKind.WEIGHT -> R.string.widget_weight
        }

/** Whether a widget shows something that comes from Health Connect, or a goal that follows it. */
private val WidgetKind.reads: Boolean
    get() = this != WidgetKind.ADD && this != WidgetKind.MEALS

@Composable
internal fun WidgetPage(id: Int, kind: WidgetKind, close: () -> Unit) {
    val c = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var look by remember { mutableStateOf(Widgets.look(c, id)) }
    fun choose(next: WidgetLook) {
        look = next
        Widgets.saveLook(c, id, next)
    }
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxWidth()
                .background(colors.background)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(start = 16.dp, end = 16.dp, top = 9.dp, bottom = 8.dp)
        ) {
            PageHeader(c.getString(kind.title)) {
                EdgeIcon(close, Edge.END, 5.dp) { Icon(Icons.Default.Close, "Close") }
            }
        }
        WidgetPreview(id, kind, look)
        Column(
            Modifier.weight(1f)
                .fillMaxWidth()
                .background(colors.background)
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            WidgetChoices(kind, look, ::choose)
        }
    }
}

/** The widget as it will stand on the home screen. The wallpaper behind it is the real one. */
@Composable
private fun WidgetPreview(id: Int, kind: WidgetKind, look: WidgetLook) {
    val c = LocalContext.current
    val configuration = LocalConfiguration.current
    val night = configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    val size = remember(configuration) { shownSize(c, id, configuration.orientation) }
    val facts by produceState<WidgetFacts?>(null) {
        value =
            withContext(Dispatchers.Default) {
                runCatching {
                    val d = DiaryStore.read(c)
                    WidgetFacts(d, widgetReadings(c, d, setOf(kind), read = false), ZonedDateTime.now())
                }.getOrElse { widgetSample() }
            }
    }
    val picture by produceState<WidgetPicture?>(null, facts, look, size, night) {
        val shown = facts ?: return@produceState
        value = withContext(Dispatchers.Default) { WidgetPainter(c).paint(kind, shown, look, size, night) }
    }
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(minOf(size.height.dp + 40.dp, MOST_PREVIEW)),
        contentAlignment = Alignment.Center,
    ) {
        val scale = minOf(1f, (maxWidth - 32.dp) / size.width.dp, (maxHeight - 32.dp) / size.height.dp)
        picture?.let {
            Image(it.image.asImageBitmap(), it.label, Modifier.size(size.width.dp * scale, size.height.dp * scale))
        }
    }
}

private val MOST_PREVIEW = 240.dp

/** The size that the widget has now, for the way the phone is held. */
private fun shownSize(c: Context, id: Int, orientation: Int): SizeF {
    val manager = AppWidgetManager.getInstance(c)
    val sizes = widgetSizes(manager.getAppWidgetOptions(id), Widgets.usualSize(c, manager, id))
    return if (orientation == Configuration.ORIENTATION_LANDSCAPE) sizes.maxBy { it.width } else sizes.minBy { it.width }
}

@Composable
private fun WidgetChoices(kind: WidgetKind, look: WidgetLook, choose: (WidgetLook) -> Unit) {
    val app = palettes[LocalLook.current.selected]
    ListCard {
        add {
            SwitchRow(
                "Theme of the app",
                if (look.theme == null) "Changes together with MiraFit" else "This widget has its own theme",
                look.theme == null,
            ) { on ->
                choose(look.copy(theme = if (on) null else palettes.indexOf(app)))
            }
        }
        add {
            SwitchRow(
                "Corners of the app",
                if (look.phoneCorners) "As round as this phone makes its widgets" else "Change together with MiraFit",
                !look.phoneCorners,
            ) { on ->
                choose(look.copy(phoneCorners = !on))
            }
        }
        add {
            SwitchRow("See-through", "Your wallpaper shows through", look.seeThrough) { choose(look.copy(seeThrough = it)) }
        }
        if (kind.reads) add { FreshReadings() }
    }
    look.theme?.let { theme ->
        Panel {
            Subheading("Dark themes")
            Themes(palettes.indices.filter { !palettes[it].light }, theme) { choose(look.copy(theme = it)) }
            Subheading("Light themes")
            Themes(palettes.indices.filter { palettes[it].light }, theme) { choose(look.copy(theme = it)) }
        }
    }
}

/** Lets all widgets read Health Connect while the app is closed. Without that they show what the app read last. */
@Composable
private fun FreshReadings() {
    val c = LocalContext.current
    var allowed by remember { mutableStateOf(hasHealthBackgroundAccess(c)) }
    var connected by remember { mutableStateOf(healthAccess(c).granted.isNotEmpty()) }
    fun check() {
        allowed = hasHealthBackgroundAccess(c)
        connected = healthAccess(c).granted.isNotEmpty()
    }
    LifecycleResumeEffect(Unit) {
        check()
        onPauseOrDispose {}
    }
    val scope = rememberCoroutineScope()
    val ask = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        check()
        // After two refusals Android no longer shows its question.
        if (granted) scope.launch { Widgets.refresh(c, open = true) } else openHealthPermissions(c)
    }
    val available = remember { healthBackgroundAvailable(c) }
    SettingRow(
        "Readings while MiraFit is closed",
        when {
            !available -> "This phone shares them only while MiraFit is open"
            !connected -> "Connect Health Connect in MiraFit first"
            allowed -> "On, for all widgets"
            else -> "Off. Tap to allow it for all widgets."
        },
        enabled = available && connected,
    ) {
        if (allowed) openHealthPermissions(c) else ask.launch(BACKGROUND_PERMISSION)
    }
}
