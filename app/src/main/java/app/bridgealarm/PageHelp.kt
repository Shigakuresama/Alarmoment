package app.bridgealarm

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * Circular help button placed in every page header. Tapping opens a full-height sheet explaining
 * that page with everyday examples, reused tips and step-by-step guides.
 */
@Composable
internal fun HelpButton(
    a: MainActivity,
    page: Destination,
    modifier: Modifier = Modifier,
) {
    HelpButton(pageHelp(page), modifier) { a.destination = it }
}

/** An editor passes no [navigate], because leaving it would lose the draft. */
@Composable
internal fun HelpButton(
    help: PageHelp,
    modifier: Modifier = Modifier,
    navigate: ((Destination) -> Unit)? = null,
) {
    var open by rememberSaveable(help.page) { mutableStateOf(false) }
    val label = tr("Help for this page", "Ayuda de esta página")
    FilledTonalIconButton(
        onClick = { open = true },
        modifier = modifier.size(48.dp).semantics { contentDescription = label },
        shape = CircleShape,
        colors =
            IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = colors.surfaceContainerHigh,
            ),
    ) {
        Illustration(Artwork.QUESTION, Modifier.size(32.dp))
    }
    if (open) {
        PageHelpSheet(
            help = help,
            navigate =
                navigate?.let { go ->
                    { target ->
                        open = false
                        go(target)
                    }
                },
            close = { open = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PageHelpSheet(
    help: PageHelp,
    navigate: ((Destination) -> Unit)?,
    close: () -> Unit,
) {
    val page = help.page
    val tips = remember(help, BridgeLanguage.locale) { help.resolveTips() }
    val lessons = remember(help, BridgeLanguage.locale) { help.resolveLessons() }
    val compact = LocalDensity.current.fontScale > 1.55f

    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.background,
        contentColor = colors.onBackground,
        dragHandle = null,
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!compact) Illustration(page.art, Modifier.size(40.dp))
                WholeWords(
                    help.title?.text ?: page.label,
                    Modifier.weight(1f).semantics { heading() },
                    style = type.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                IconButton(close, Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Close, tr("Close", "Cerrar"))
                }
            }
            HorizontalDivider(color = colors.outlineVariant)
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "summary") {
                    Surface(
                        color = colors.secondaryContainer,
                        contentColor = colors.onSecondaryContainer,
                        shape = Shell,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            help.summary.text,
                            Modifier.padding(18.dp),
                            style = type.bodyLarge,
                        )
                    }
                }
                item(key = "features-heading") {
                    HelpSectionHeading(tr("What you can do", "Qué puedes hacer"))
                }
                item(key = "features-card") {
                    Panel {
                        help.features.forEachIndexed { index, feature ->
                            if (index > 0) HorizontalDivider(color = colors.outlineVariant)
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Illustration(feature.art, Modifier.size(40.dp))
                                WholeWords(
                                    feature.text.text,
                                    Modifier.weight(1f),
                                    style = type.bodyMedium,
                                )
                            }
                        }
                    }
                }
                item(key = "examples-heading") {
                    HelpSectionHeading(tr("Try this", "Prueba esto"))
                }
                items(help.examples.indices.toList(), key = { "example-$it" }) { index ->
                    val example = help.examples[index]
                    HelpExampleCard(example)
                }
                if (tips.isNotEmpty() || help.extraTips.isNotEmpty()) {
                    item(key = "tips-heading") {
                        HelpSectionHeading(tr("Tips", "Consejos"))
                    }
                    items(tips, key = { "reused-tip-${it.key}" }) { tip ->
                        HelpTipCard(tip)
                    }
                    items(help.extraTips.indices.toList(), key = { "extra-tip-$it" }) { index ->
                        val extra = help.extraTips[index]
                        Panel {
                            WholeWords(
                                extra.title.text,
                                Modifier.semantics { heading() },
                                style = type.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(extra.body.text, style = type.bodyMedium)
                        }
                    }
                }
                if (navigate != null && page != Destination.TIPS) {
                    item(key = "open-tips") {
                        SoftButton(
                            { navigate(Destination.TIPS) },
                            Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text(tr("Open all tips", "Ver todos los consejos"))
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                Icons.AutoMirrored.Outlined.ArrowForward,
                                null,
                                Modifier.size(ButtonDefaults.IconSize),
                            )
                        }
                    }
                }
                item(key = "steps-heading") {
                    HelpSectionHeading(tr("Step by step", "Paso a paso"))
                }
                item(key = "steps-card") {
                    Panel {
                        if (lessons.isNotEmpty()) {
                            lessons.forEachIndexed { lessonIndex, lesson ->
                                if (lessonIndex > 0) HorizontalDivider(color = colors.outlineVariant)
                                if (lessons.size > 1) {
                                    Text(
                                        lesson.title,
                                        style = type.titleSmall,
                                        color = colors.primary,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                lesson.steps.forEachIndexed { stepIndex, step ->
                                    NumberedStep(stepIndex + 1, step)
                                }
                            }
                        } else {
                            help.fallbackSteps.forEachIndexed { index, step ->
                                NumberedStep(index + 1, step.text)
                            }
                        }
                    }
                }
                if (navigate != null && page != Destination.GUIDES) {
                    item(key = "open-guides") {
                        SoftButton(
                            { navigate(Destination.GUIDES) },
                            Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text(tr("Open Tutorials", "Abrir Tutoriales"))
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                Icons.AutoMirrored.Outlined.ArrowForward,
                                null,
                                Modifier.size(ButtonDefaults.IconSize),
                            )
                        }
                    }
                }
                item(key = "bottom-space") {
                    Spacer(Modifier.navigationBarsPadding().height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun HelpSectionHeading(title: String) {
    WholeWords(
        title,
        Modifier.padding(top = 4.dp).semantics { heading() },
        style = type.titleLarge,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun HelpExampleCard(example: HelpExample) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = colors.surface,
    ) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(Modifier.width(4.dp).fillMaxHeight().background(colors.primary))
            Column(
                Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                WholeWords(
                    example.title.text,
                    style = type.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    example.detail.text,
                    style = type.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun HelpTipCard(tip: Tip) {
    Panel {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Illustration(tip.art, Modifier.size(46.dp))
            WholeWords(
                tip.title,
                Modifier.weight(1f).semantics { heading() },
                style = type.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
        Text(tip.body, style = type.bodyMedium)
        tip.example?.let { sample ->
            Row(
                Modifier.fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surfaceVariant),
            ) {
                Box(Modifier.width(4.dp).fillMaxHeight().background(colors.primary))
                Text(
                    sample,
                    Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    style = type.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        if (tip.bullets.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (line in tip.bullets) {
                    Text("•  $line", style = type.bodyMedium, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun NumberedStep(number: Int, text: String) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.sizeIn(minWidth = 28.dp, minHeight = 28.dp)
                .background(colors.secondaryContainer, CircleShape)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                number.toString(),
                style = type.labelLarge,
                color = colors.onSecondaryContainer,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
        Text(text, Modifier.weight(1f), style = type.bodyMedium)
    }
}
