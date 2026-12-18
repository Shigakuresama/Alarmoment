package app.bridgealarm

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** One circle per bubble reminder, in its own color, with how often it appeared today. */
internal data class BubbleTallyItem(val id: String, val letter: String, val color: BubbleColor, val count: Int, val text: String)

internal fun bubbleTally(entries: List<BubbleEntry>, counts: Map<String, Int>) =
    entries
        .filter { it.rule.enabled || (counts[it.id] ?: 0) > 0 }
        .map {
            val text = it.rule.text.trim()
            BubbleTallyItem(
                it.id,
                text.firstOrNull { c -> c.isLetterOrDigit() }?.uppercase() ?: "•",
                it.rule.color,
                counts[it.id] ?: 0,
                text,
            )
        }

@Composable
internal fun BubbleTally(a: MainActivity) {
    val store = a.bubbles
    val entries by store.reminders.collectAsStateWithLifecycle()
    val day by store.shownToday.collectAsStateWithLifecycle()
    val items = remember(entries, day, a.wallTime) { bubbleTally(entries, day.on(a.wallTime)) }
    if (items.isEmpty()) return
    FlowRow(
        Modifier.fillMaxWidth().padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(tr("Today", "Hoy"), style = type.labelLarge, color = colors.onSurfaceVariant)
        items.forEach { item ->
            val description =
                tr(
                    "${item.text}: ${item.count} ${if (item.count == 1) "time" else "times"} today",
                    "${item.text}: ${item.count} ${if (item.count == 1) "vez" else "veces"} hoy",
                )
            Box(
                Modifier.size(52.dp)
                    .clickable(role = Role.Button, onClickLabel = tr("Open bubbles", "Abrir burbujas")) {
                        a.destination = Destination.BUBBLES
                    }
                    .semantics { contentDescription = description },
            ) {
                Box(
                    Modifier.size(40.dp).align(Alignment.TopStart).background(item.color.tint(), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(item.letter, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }
                Text(
                    "×${item.count}",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier =
                        Modifier.align(Alignment.BottomEnd)
                            .background(Ink, RoundedCornerShape(8.dp))
                            .border(1.5.dp, colors.surface, RoundedCornerShape(8.dp))
                            .padding(horizontal = 4.dp),
                )
            }
        }
    }
}
