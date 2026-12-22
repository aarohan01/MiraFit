package dev.mirafit

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*

/** Asks before Back or Close drops something that was filled in but not saved. */
@Stable
class LeaveGuard {
    var filled by mutableStateOf(false)
        private set

    private var leaving by mutableStateOf<(() -> Unit)?>(null)

    fun leave(action: () -> Unit) {
        if (filled) leaving = action else action()
    }

    /** Watches one page. The guard is open again once that page is gone. */
    @Composable
    fun Watch(unsaved: Boolean) {
        SideEffect { filled = unsaved }
        DisposableEffect(this) { onDispose { filled = false } }
    }

    @Composable
    fun Question(text: String) {
        val action = leaving ?: return
        AlertDialog(
            onDismissRequest = { leaving = null },
            title = { Text("Leave without saving?") },
            text = { Text(text) },
            confirmButton = {
                TextButton({
                    leaving = null
                    action()
                }) {
                    Text("Discard", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton({ leaving = null }) { Text("Keep editing") } },
        )
    }
}
