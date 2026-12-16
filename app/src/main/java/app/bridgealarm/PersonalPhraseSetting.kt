package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.core.content.edit

@Composable
fun PersonalPhraseSetting(a: MainActivity) {
    val engine = a.engine()
    val focus = LocalFocusManager.current
    var draft by rememberSaveable { mutableStateOf<String?>(null) }
    var practicing by rememberSaveable { mutableStateOf<String?>(null) }
    practicing?.let { text -> ChallengePreview(a, text) { practicing = null } }

    val saved = engine.phrase
    val value = draft ?: saved
    val text = TypedPhrase.custom(value)
    Hint(
        tr(
            "Choose Fixed phrase when you set a new alarm. Existing alarms keep their words.",
            "Elige Frase fija al crear una alarma. Las alarmas que ya tienes conservan su texto.",
        ),
    )
    PhraseField(value, tr("New alarm phrase", "Frase para nuevas alarmas")) { draft = it }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedButton(
            {
                focus.clearFocus()
                practicing = text
            },
            enabled = text != null,
        ) {
            Text(tr("Practice phrase", "Practicar frase"))
        }
        Button(
            {
                if (text != null) {
                    focus.clearFocus()
                    engine.prefs.edit { putString("phrase", text) }
                    draft = null
                    a.tick++
                }
            },
            enabled = text != null && text != saved,
        ) {
            Text(tr("Save phrase", "Guardar frase"))
        }
    }
}

@Composable
internal fun PhraseField(value: String, label: String, update: (String) -> Unit) {
    val invalid = TypedPhrase.custom(value) == null
    OutlinedTextField(
        value,
        { if (it.length <= 60 || it.length < value.length) update(it) },
        Modifier.fillMaxWidth(),
        singleLine = true,
        isError = invalid,
        label = { Text(label) },
        supportingText = {
            Text(
                if (invalid)
                    tr(
                        "Enter visible text on one line.",
                        "Escribe texto visible en una sola línea.",
                    )
                else "${value.length}/60",
            )
        },
    )
}
