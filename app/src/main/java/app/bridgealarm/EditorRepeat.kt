package app.bridgealarm

import android.app.DatePickerDialog
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle

@Composable
internal fun EditorRepeat(
    a: MainActivity,
    repeat: Pattern,
    custom: Int,
    selectedDay: Long,
    nextTarget: Long,
    selectRepeat: (Pattern) -> Unit,
    selectCustom: (Int) -> Unit,
    selectDay: (Long) -> Unit,
) {
    EditorSection(tr("Repeat", "Repetir"))
    ChoiceRows(Pattern.entries, repeat, selectRepeat) { pattern, selected ->
        Icon(
            if (selected) Icons.Outlined.RadioButtonChecked
            else Icons.Outlined.RadioButtonUnchecked,
            contentDescription = null,
            modifier = Modifier.size(19.dp),
            tint = if (selected) colors.primary else colors.outline,
        )
        Text(pattern.label(), style = type.labelLarge)
    }
    if (repeat == Pattern.ONCE) {
        val date =
            if (selectedDay == 0L) LocalDate.ofEpochDay(nextTarget.localDay())
            else LocalDate.ofEpochDay(selectedDay)
        val stopTyping = stopTyping()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SoftButton({
                stopTyping()
                DatePickerDialog(
                        a,
                        { _, y, m, d ->
                            selectDay(LocalDate.of(y, m + 1, d).toEpochDay())
                        },
                        date.year,
                        date.monthValue - 1,
                        date.dayOfMonth,
                    )
                    .apply {
                        datePicker.minDate = System.currentTimeMillis()
                    }
                    .show()
            }) {
                Text(
                    if (selectedDay == 0L) tr("Choose date", "Elegir fecha")
                    else
                        date.format(
                            java.time.format.DateTimeFormatter.ofLocalizedDate(
                                    java.time.format.FormatStyle.MEDIUM,
                                )
                                .withLocale(BridgeLanguage.locale),
                        ),
                )
            }
            if (selectedDay != 0L)
                PlainButton({ selectDay(0L) }) {
                    Text(tr("Next occurrence", "Próxima vez"))
                }
        }
    }
    AnimatedVisibility(repeat == Pattern.CUSTOM) { RepeatDays(custom, selectCustom) }
}

@Composable
internal fun RepeatDays(selected: Int, change: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val columns =
            when {
                maxWidth >= 336.dp * scale -> 7
                maxWidth >= 206.dp * scale -> 4
                else -> 2
            }
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            DayOfWeek.entries.chunked(columns).forEach { line ->
                Row(Modifier.fillMaxWidth()) {
                    for (day in line) {
                        val active = selected and day.bit() != 0
                        val name = day.getDisplayName(TextStyle.FULL, BridgeLanguage.locale)
                        val background =
                            animateColorAsState(
                                if (active) colors.primary else colors.surface,
                                label = "Repeat day",
                            )
                        Box(
                            Modifier.weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(background.value)
                                .toggleable(value = active, role = Role.Checkbox) {
                                    change(selected xor day.bit())
                                }
                                .semantics { contentDescription = name }
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                day.shortName(),
                                style = type.labelLarge,
                                color = if (active) colors.onPrimary else colors.onSurface,
                                textDecoration = if (active) TextDecoration.Underline else null,
                            )
                        }
                    }
                }
            }
        }
    }
}
