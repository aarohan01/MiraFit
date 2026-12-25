package dev.mirafit

// TESTING ONLY. Lets the emulator fill the diary, put widgets on its home screen, and change the look. Never merge.

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Bundle
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class PinWidgets : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = applicationContext
        intent.getStringExtra("pin")?.let {
            val asked = AppWidgetManager.getInstance(this)
                .requestPinAppWidget(ComponentName(packageName, "dev.mirafit.${it}Widget"), null, null)
            Log.i("TRY", "pin $it $asked")
        }
        if (intent.hasExtra("corners")) intent.getIntExtra("corners", 3).let { chooseCorners(app, Corners(it, it)) }
        if (intent.hasExtra("mode")) {
            app.getSharedPreferences("appearance", 0).edit().putInt("theme", intent.getIntExtra("mode", 1))
                .putInt("dayPalette", intent.getIntExtra("day", 6)).putInt("nightPalette", intent.getIntExtra("night", 0)).commit()
            Widgets.changed(app)
        }
        if (intent.hasExtra("seed"))
            CoroutineScope(Dispatchers.Default).launch {
                DiaryStore.change(app) { widgetSample().d }
                Widgets.draw(app)
                Log.i("TRY", "filled")
            }
        if (!intent.hasExtra("pin")) finish()
    }

    override fun onResume() {
        super.onResume()
        if (intent.hasExtra("pin") && !isFinishing) window.decorView.postDelayed({ finish() }, 6000)
    }
}
