package dev.mirafit

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class MainActivity : ComponentActivity() {
    private var asked by mutableStateOf<WidgetTap.Open?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        loadCorners(this)
        // An app that comes back, for example after a rotation, gets the same intent again.
        if (savedInstanceState == null) asked = intent.widgetTap()
        setContent { MiraTheme { Tracker(asked = asked, answered = { asked = null }) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        asked = intent.widgetTap() ?: asked
    }
}
