package dev.mirafit
class Privacy : android.app.Activity() {
    override fun onCreate(state: android.os.Bundle?) {
        super.onCreate(state)
        setContentView(
            android.widget.TextView(this).apply {
                setPadding(60, 140, 60, 60)
                textSize = 18f
                text =
                    "MiraFit • Health privacy\n\nWith your permission, MiraFit reads steps, weight, active and total calories, sleep, and workouts from Health Connect, including older history if you allow it. Connect and import saves the days you are missing. It keeps the readings you already saved or entered. The widgets on your home screen show some of these readings. If you allow it in the settings of a widget, they are also read while MiraFit is closed. These readings remain on your device and are excluded from meal exports and meal backups. You can separately export an encrypted health file. Revoke access in Health Connect. Clearing app storage removes this diary and local readings. Back up meals first."
            }
        )
    }
}
