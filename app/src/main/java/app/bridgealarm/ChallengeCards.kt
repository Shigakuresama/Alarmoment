package app.bridgealarm

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal val Task.art: Artwork
    get() =
        when (this) {
            Task.PHRASE -> Artwork.WRITE
            Task.CODE -> Artwork.LOCK
            Task.MATH -> Artwork.NUMBERS
            Task.RANDOM -> Artwork.DICE
            Task.COMBO -> Artwork.PUZZLE
            Task.PHOTO -> Artwork.CAMERA
            Task.QR -> Artwork.QR
            Task.MEMORY -> Artwork.PAIRS
        }

internal fun Task.description(): String =
    when (this) {
        Task.PHRASE -> tr("Type a phrase exactly.", "Escribe una frase tal cual.")
        Task.CODE -> tr("Copy six letters and digits.", "Copia seis letras y cifras.")
        Task.MATH -> tr("Add, subtract, multiply or divide.", "Suma, resta, multiplica o divide.")
        Task.RANDOM ->
            tr(
                "A different phrase, code or calculation each time.",
                "Una frase, código u operación en cada ocasión.",
            )
        Task.COMBO ->
            tr(
                "Copy a code, then solve a calculation.",
                "Copia un código y luego resuelve una operación.",
            )
        Task.PHOTO ->
            tr(
                "Take a new photo. It’s discarded immediately.",
                "Toma una foto. Se descarta al instante.",
            )
        Task.QR ->
            tr(
                "Scan any QR code. Links never open.",
                "Escanea cualquier código QR. No se abren enlaces.",
            )
        Task.MEMORY ->
            tr(
                "Match three pairs of capybaras and red pandas.",
                "Encuentra tres parejas de capibaras y pandas rojos.",
            )
    }

@Composable
internal fun ChallengeInfo(task: Task, phrase: String) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Illustration(task.art, Modifier.size(80.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(task.label(), style = type.titleLarge, fontWeight = FontWeight.SemiBold)
            Hint(task.description())
            if (task == Task.PHRASE) Text(phrase, style = type.bodyMedium, color = colors.primary)
        }
    }
}

@Composable
internal fun TaskPicker(tasks: List<Task>, selected: Task, choose: (Task) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        FlowRow(
            Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (task in tasks) {
                val active = selected == task
                val fill by
                    animateColorAsState(
                        if (active) colors.secondaryContainer else colors.surfaceContainer,
                        label = "Challenge choice",
                    )
                val shape = RoundedCornerShape(17.dp)
                Row(
                    Modifier.clip(shape)
                        .background(fill)
                        .then(
                            if (active) Modifier.border(1.5.dp, colors.primary, shape)
                            else Modifier,
                        )
                        .selectable(active, role = Role.RadioButton) { choose(task) }
                        .heightIn(min = 50.dp)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Illustration(task.art, Modifier.size(34.dp))
                    Text(
                        task.label(),
                        style = type.labelLarge,
                        color = if (active) colors.onSecondaryContainer else colors.onSurface,
                    )
                }
            }
        }
        Hint(selected.description())
    }
}
