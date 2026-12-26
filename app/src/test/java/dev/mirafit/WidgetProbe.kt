package dev.mirafit

// TESTING ONLY. Draws the widgets and their settings the way Android puts them together. Never merge.

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.os.Looper
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import java.io.File
import kotlinx.coroutines.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetProbe {
    @get:Rule val ui = createEmptyComposeRule()
    private val app = RuntimeEnvironment.getApplication()
    private val manager = AppWidgetManager.getInstance(app)

    private fun <T> wait(task: suspend () -> T): T {
        val work = CoroutineScope(Dispatchers.Default).async { task() }
        while (!work.isCompleted) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5) }
        @OptIn(ExperimentalCoroutinesApi::class)
        return work.getCompleted()
    }

    private fun save(name: String, image: Bitmap) =
        File("build/previews/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }

    private val all = listOf(
        Triple(TodayWidget::class.java, 360, 280), Triple(FoodsWidget::class.java, 360, 184), Triple(AddWidget::class.java, 176, 184),
        Triple(MacrosWidget::class.java, 176, 184), Triple(MealsWidget::class.java, 360, 88), Triple(ActivityWidget::class.java, 176, 184),
        Triple(AddWidget::class.java, 176, 88), Triple(WeekWidget::class.java, 360, 184), Triple(WeightWidget::class.java, 360, 184),
    )

    private fun run(name: String, theme: Int, settings: Boolean = true, looks: (Int) -> WidgetLook = { WidgetLook() }) {
        app.getSharedPreferences("appearance", 0).edit().putInt("theme", if (palettes[theme].light) 0 else 1)
            .putInt(if (palettes[theme].light) "dayPalette" else "nightPalette", theme).commit()
        runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().save(Snapshot(json = encode(widgetSample().d))) }
        shadowOf(manager).setAllowedToBindAppWidgets(true)
        all.forEachIndexed { i, (widget, w, h) ->
            manager.bindAppWidgetIdIfAllowed(i + 1, ComponentName(app, widget))
            manager.updateAppWidgetOptions(i + 1, Bundle().apply { putParcelableArrayList("appWidgetSizes", arrayListOf(SizeF(w.toFloat(), h.toFloat()))) })
            Widgets.saveLook(app, i + 1, looks(i))
        }
        wait { Widgets.draw(app) }
        val density = app.resources.displayMetrics.density
        val gap = 12
        val sheet = Bitmap.createBitmap((760 * density).toInt(), (1100 * density).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet).apply { drawColor(Color.rgb(120, 150, 170)); scale(1f, 1f) }
        var x = gap; var y = gap; var row = 0
        val edge = Paint().apply { style = Paint.Style.STROKE; color = Color.MAGENTA }
        all.forEachIndexed { i, (_, w, h) ->
            if (x + w + gap > 760) { x = gap; y += row + gap; row = 0 }
            val view: View = shadowOf(manager).getViewFor(i + 1)
            val pw = (w * density).toInt(); val ph = (h * density).toInt()
            view.measure(View.MeasureSpec.makeMeasureSpec(pw, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(ph, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, pw, ph)
            canvas.save(); canvas.translate(x * density, y * density); view.draw(canvas)
            if (name == "dark") view.findViewById<ViewGroup>(R.id.widget_presses).let { p ->
                for (k in 0 until p.childCount) p.getChildAt(k).run { canvas.drawRect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat(), edge) }
            }
            canvas.restore()
            x += w + gap; row = maxOf(row, h)
        }
        save("widgets-$name", sheet)
        if (!settings) return
        ActivityScenario.launch<WidgetSettings>(Intent(app, WidgetSettings::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 2)).use { screen ->
            ui.waitUntil(20000) { ui.onAllNodesWithText("Theme of the app").fetchSemanticsNodes().isNotEmpty() }
            fun snap(part: String) {
                repeat(60) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
                ui.waitForIdle()
                screen.onActivity {
                    val v = it.window.decorView
                    save("widgets-$name-$part", Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { b -> Canvas(b).apply { drawColor(Color.rgb(120, 150, 170)) }.let(v::draw) })
                }
            }
            snap("settings")
            ui.onNodeWithText("See-through").performClick()
            ui.onNodeWithText("Theme of the app").performClick()
            snap("settings-own")
        }
    }

    /** Every theme, only the widgets themselves. */
    @Test fun themes() { phoneContext = app; palettes.indices.forEach { run("theme-%02d".format(it), it, settings = false) } }

    @Test fun dark() = run("dark", 1)
    @Test fun light() = run("light", 6) { WidgetLook(seeThrough = it % 2 == 0, phoneCorners = it % 3 == 0) }
    @Test @Config(fontScale = 1.3f) fun large() = run("large", 0)
}
