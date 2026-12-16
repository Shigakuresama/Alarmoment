package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.core.content.edit

@Composable
fun PersonalPhraseSetting(a: MainActivity) {
    val e = a.engine()
    var phrase by rememberSaveable { mutableStateOf(e.phrase) }
    OutlinedTextField(
        phrase,
        { phrase = it.take(60) },
        Modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text(tr("New alarm phrase", "Frase para nuevas alarmas")) },
    )
    Button(
        {
            e.prefs.edit { putString("phrase", phrase.trim()) }
            a.tick++
        },
        enabled = phrase.isNotBlank() && phrase.trim() != e.phrase,
    ) {
        Text(tr("Save phrase", "Guardar frase"))
    }
}
