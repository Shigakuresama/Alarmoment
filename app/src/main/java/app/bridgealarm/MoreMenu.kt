package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal fun LazyListScope.toolMenu(a: MainActivity, open: (Destination) -> Unit) {
    val tools =
        listOf(
            Destination.BUBBLES,
            Destination.ASSISTANT,
            Destination.CHALLENGES,
            Destination.FACE,
            Destination.SOUNDS,
            Destination.BACKUP,
            Destination.SETUP,
            Destination.GUIDES,
        )
    item {
        BoxWithConstraints {
            val count =
                when {
                    maxWidth < 270.dp || LocalDensity.current.fontScale > 1.55f -> 1
                    maxWidth >= 540.dp -> 3
                    else -> 2
                }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for (line in tools.chunked(count)) Row(
                    Modifier.height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    for (item in line) ToolTile(item, Modifier.weight(1f).fillMaxHeight()) {
                        open(item)
                    }
                    repeat(count - line.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
    item { LanguageSetting(a) }
}

@Composable
private fun ToolTile(page: Destination, modifier: Modifier, open: () -> Unit) {
    Surface(open, modifier, color = colors.surface, shape = Shell) {
        Column(
            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Illustration(page.art, Modifier.size(58.dp))
            Text(page.label, style = type.titleMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}
