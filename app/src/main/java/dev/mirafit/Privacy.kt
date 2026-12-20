package dev.mirafit
class Privacy : android.app.Activity() {
    override fun onCreate(state: android.os.Bundle?) {
        super.onCreate(state)
        setContentView(
            android.widget.TextView(this).apply {
                setPadding(60, 140, 60, 60)
                textSize = 18f
                text =
                    "MiraFit • Health privacy\n\nWith your permission, MiraFit reads daily steps, weight, active and total calories when you request a preview. You choose what to save. These readings remain on your device and are excluded from meal exports and meal backups. You can separately export an encrypted health file. Revoke access in Health Connect. Clearing app storage removes this diary and local readings. Back up meals first."
            }
        )
    }
}
