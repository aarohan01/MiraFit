package dev.mirafit
class Privacy : android.app.Activity() {
    override fun onCreate(state: android.os.Bundle?) {
        super.onCreate(state)
        setContentView(
            android.widget.TextView(this).apply {
                setPadding(60, 140, 60, 60)
                textSize = 18f
                text =
                    "MiraFit • Health privacy\n\nWith your permission, MiraFit reads steps, weight, active and total calories, sleep, and workouts from Health Connect, including older history if you allow it. Connect and import saves the days you are missing. It keeps the readings you already saved or entered. The widgets on your home screen show some of these readings. If you allow it in the settings of a widget, they are also read while MiraFit is closed. These readings remain on your device, except in the encrypted backups that you save or turn on, which hold the readings saved in MiraFit. They are left out of the spreadsheet and of Export all data. You can also save them to an encrypted health file of their own. Revoke access in Health Connect. Clearing app storage removes this diary and local readings. Back up your diary first."
            }
        )
    }
}
