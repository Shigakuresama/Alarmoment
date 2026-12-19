package app.bridgealarm

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Short description of the current look for the collapsed Customize row. */
internal fun BubbleRule.lookSummary() =
    listOf(color.label(), size.label(), direction.label()).joinToString(" · ")

/**
 * Four ready-made looks, then the full set of controls folded away underneath. The selected
 * preset is derived from the reminder's fields; changing any detail shows the Custom badge.
 */
@Composable
internal fun BubbleAppearance(
    draft: BubbleRule,
    customize: Boolean,
    toggle: (Boolean) -> Unit,
    pick: (BubblePreset) -> Unit,
) {
    val current = BubblePreset.of(draft)
    Panel {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            WholeWords(
                tr("Appearance", "Apariencia"),
                Modifier.align(Alignment.CenterVertically).semantics { heading() },
                style = type.titleLarge,
            )
            if (current == null)
                Surface(
                    Modifier.align(Alignment.CenterVertically),
                    shape = RoundedCornerShape(50),
                    color = colors.tertiaryContainer,
                    contentColor = colors.onTertiaryContainer,
                ) {
                    WholeWords(
                        tr("Custom", "Personalizado"),
                        Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        style = type.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
        }
        Hint(
            if (current == null)
                tr(
                    "Your own mix. Pick a style to start from it.",
                    "Tu propia combinación. Elige un estilo para partir de él.",
                )
            else
                tr(
                    "Styles change only the look, never the text, schedule or position.",
                    "Los estilos solo cambian el aspecto, nunca el texto, el horario ni la posición.",
                ),
        )
        // Two columns, never four. With very large text on a narrow phone one column keeps
        // long Spanish names from breaking in the middle of a word.
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = if (maxWidth / LocalDensity.current.fontScale >= 180.dp) 2 else 1
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BubblePreset.entries.chunked(columns).forEach { row ->
                    Row(
                        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        row.forEach { preset ->
                            PresetCard(
                                preset,
                                preset.applyTo(draft),
                                preset == current,
                                Modifier.weight(1f).fillMaxHeight(),
                            ) {
                                pick(preset)
                            }
                        }
                    }
                }
            }
        }
        val state = if (customize) tr("Expanded", "Abierto") else tr("Collapsed", "Cerrado")
        Row(
            Modifier.fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(14.dp))
                .clickable(
                    onClickLabel =
                        if (customize) tr("Hide details", "Ocultar detalles")
                        else tr("Show details", "Mostrar detalles"),
                ) {
                    toggle(!customize)
                }
                .semantics(mergeDescendants = true) { stateDescription = state }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f)) {
                WholeWords(tr("Customize", "Personalizar"), style = type.titleMedium)
                Hint(draft.lookSummary())
            }
            Icon(if (customize) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
        }
    }
}

@Composable
private fun PresetCard(
    preset: BubblePreset,
    look: BubbleRule,
    selected: Boolean,
    modifier: Modifier,
    choose: () -> Unit,
) {
    val name = preset.label()
    val about = preset.summary()
    Surface(
        modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(18.dp))
            .selectable(selected, role = Role.RadioButton, onClick = choose)
            .semantics { contentDescription = "$name. $about" },
        shape = RoundedCornerShape(18.dp),
        color = if (selected) colors.secondaryContainer else colors.surfaceVariant,
        contentColor = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
        border =
            if (selected) BorderStroke(2.dp, colors.primary)
            else BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(
            Modifier.clearAndSetSemantics {}.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PresetSample(look)
            Row(verticalAlignment = Alignment.Top) {
                WholeWords(
                    name,
                    Modifier.weight(1f),
                    style = type.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                if (selected)
                    Icon(
                        Icons.Outlined.CheckCircle,
                        null,
                        Modifier.size(20.dp),
                        tint = colors.primary,
                    )
            }
            WholeWords(about, style = type.bodySmall)
        }
    }
}

/** A small live bubble in the preset's look. Effects stop when Android animations are off. */
@Composable
private fun PresetSample(look: BubbleRule) {
    val phase = bubblePhase(look, true)
    Box(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF286166), Ink)))
            .padding(vertical = 8.dp, horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            color = look.surfaceTint(phase),
            contentColor = Color.White,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = .36f)),
        ) {
            BubbleText(
                look.copy(text = "Aa"),
                phase,
                Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                maxLines = 1,
            )
        }
    }
}
