package app.bridgealarm

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

// The initial Play build offers no checkout, ads or test purchase controls.
@Composable
fun StorePanel(a: MainActivity) {
    Panel {
        Text(tr("Personal alarms", "Alarmas personales"), style = type.titleMedium)
        PersonalPhraseSetting(a)
    }
}
