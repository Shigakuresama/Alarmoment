package app.bridgealarm

import androidx.compose.runtime.Composable

// Practice is silent. It has no reference to alarm persistence or dismissal.
@Composable
fun ChallengePreview(
    a: MainActivity,
    phrase: String,
    task: Task = Task.PHRASE,
    categoryId: String = "",
    name: String? = null,
    close: () -> Unit,
) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = close,
        properties =
            androidx.compose.ui.window.DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
    ) {
        Challenge(
            task,
            phrase,
            a.time(System.currentTimeMillis().wholeMinute()),
            scene = a.engine().options.scene(categoryId),
            name = name,
            exit = close,
        ) {
            android.widget.Toast.makeText(
                    a,
                    tr("Challenge solved", "Reto superado"),
                    android.widget.Toast.LENGTH_SHORT,
                )
                .show()
            close()
        }
    }
}
