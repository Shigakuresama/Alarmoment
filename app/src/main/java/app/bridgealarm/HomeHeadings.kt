package app.bridgealarm

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

private val HeadingShape = RoundedCornerShape(18.dp)

@Composable
internal fun CategoryControls(
    count: Int,
    allCollapsed: Boolean,
    hint: Boolean,
    toggle: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth / LocalDensity.current.fontScale < 276.dp
        val summary = tr("$count categories", "$count categorías")
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (compact) Arrangement.Center else Arrangement.SpaceBetween,
        ) {
            if (!compact)
                Column(Modifier.weight(1f)) {
                    Text(summary, style = type.labelLarge, color = colors.onSurfaceVariant)
                    if (hint)
                        Text(
                            tr("Hold one to move it", "Mantén una para moverla"),
                            style = type.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                }
            PlainButton(
                onClick = toggle,
                modifier = Modifier.semantics { if (compact) stateDescription = summary },
            ) {
                Icon(
                    if (allCollapsed) Icons.Outlined.UnfoldMore else Icons.Outlined.UnfoldLess,
                    null,
                    Modifier.size(19.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    if (allCollapsed) tr("Expand all", "Desplegar todas")
                    else tr("Collapse all", "Plegar todas"),
                )
            }
        }
    }
}

/** A category heading. Tap to fold it, hold it to move it, or use the named actions. */
@Composable
internal fun LazyItemScope.CategoryHeading(
    a: MainActivity,
    section: AlarmSection,
    folded: Boolean,
    drag: CategoryDrag,
    list: LazyListState,
    places: List<String>,
    rows: Map<String, Int>,
    toggle: () -> Unit,
) {
    val id = section.id
    val held = drag.id == id
    val shown = rows.keys.toList()
    val place = shown.indexOf(id)
    val saved = { a.engine().categoriesMoved() }
    fun step(name: String, by: Int) =
        CustomAccessibilityAction(name) {
            drag.step(id, places, shown, by)
            saved()
            true
        }
    val moves = buildList {
        if (place > 0) add(step(tr("Move up", "Subir"), -1))
        if (place in 0 until shown.lastIndex) add(step(tr("Move down", "Bajar"), 1))
    }
    if (held) {
        val edge = with(LocalDensity.current) { 64.dp.toPx() }
        LaunchedEffect(drag, edge) { drag.follow(edge) }
    }
    val category = section.category
    Box(
        (if (drag.id != null && !held) Modifier.animateItem(null, tween(170), null) else Modifier)
            .zIndex(if (held) 1f else 0f)
            .graphicsLayer {
                translationY = drag.lift(id)
                shape = HeadingShape
                shadowElevation = if (held) 9.dp.toPx() else 0f
            },
    ) {
        FoldHeading(
            category?.name ?: tr("No category", "Sin categoría"),
            section.rows.size,
            folded,
            action =
                if (folded) tr("Expand category", "Desplegar categoría")
                else tr("Collapse category", "Plegar categoría"),
            toggle = toggle,
            detail = a.stamp(remember(section.rows) { section.rows.minOf { it.fire } }),
            raised = held,
            modifier =
                Modifier.movableCategory(
                        drag,
                        id,
                        start = { drag.start(id, list, places, rows) },
                        dropped = saved,
                    )
                    .semantics { customActions = moves },
        ) {
            if (category != null) CategoryBadge(category) else HeadingPicture(Artwork.CLOCK)
        }
    }
}

/** A drawing on the same tile as a category's picture. */
@Composable
internal fun HeadingPicture(art: Artwork) {
    Box(
        Modifier.size(46.dp).background(colors.surface, RoundedCornerShape(16.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Illustration(art, Modifier.size(38.dp))
    }
}

/** A heading that folds its rows. The count stays, and [detail] shows while it is folded. */
@Composable
internal fun FoldHeading(
    title: String,
    count: Int,
    folded: Boolean,
    action: String,
    toggle: () -> Unit,
    detail: String,
    modifier: Modifier = Modifier,
    raised: Boolean = false,
    picture: @Composable () -> Unit,
) {
    val state = if (folded) tr("Collapsed", "Plegada") else tr("Expanded", "Desplegada")
    val angle by
        animateFloatAsState(if (folded) -90f else 0f, tween(180), label = "Heading disclosure")
    BoxWithConstraints(
        Modifier.fillMaxWidth()
            .background(
                if (raised) colors.surface else colors.background,
                if (raised) HeadingShape else RoundedCornerShape(0.dp),
            )
            .clip(HeadingShape)
            .clickable(role = Role.Button, onClickLabel = action, onClick = toggle)
            .then(modifier)
            .semantics {
                heading()
                stateDescription = state
            }
            .heightIn(min = 56.dp)
            .padding(vertical = 5.dp, horizontal = 2.dp),
    ) {
        // A sticky header must leave room for the count and still show the next time.
        val stacked = maxWidth / LocalDensity.current.fontScale < 268.dp
        val note: @Composable () -> Unit = {
            Text(detail, color = colors.onSurfaceVariant, style = type.bodySmall)
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                picture()
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = type.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (folded && !stacked) note()
                }
                Text(
                    count.toString(),
                    Modifier.background(colors.secondaryContainer, RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                    color = colors.onSecondaryContainer,
                    style = type.labelLarge,
                )
                Icon(
                    Icons.Outlined.ExpandMore,
                    null,
                    Modifier.graphicsLayer { rotationZ = angle },
                    tint = colors.primary,
                )
            }
            if (folded && stacked) note()
        }
    }
}
