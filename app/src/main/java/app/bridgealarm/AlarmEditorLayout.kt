package app.bridgealarm

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Keep the actions reachable as the keyboard, orientation and type size change. */
@Composable
internal fun AlarmEditorLayout(
    saving: Boolean,
    valid: Boolean,
    error: Boolean,
    saveLabel: String,
    confirm: () -> Unit,
    close: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = { if (!saving) close() },
        properties =
            DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        MatchSystemBars()
        Surface(Modifier.fillMaxSize(), color = colors.background) {
            Box(
                Modifier.safeDrawingPadding().imePadding(),
                contentAlignment = Alignment.TopCenter,
            ) {
                val scroll = rememberScrollState()
                Column(Modifier.widthIn(max = 660.dp).fillMaxSize()) {
                    Column(
                        Modifier.weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(scroll)
                            .padding(horizontal = 16.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            WholeWords(
                                tr("Personal alarm", "Alarma personal"),
                                Modifier.weight(1f).semantics { heading() },
                                style = type.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            HelpButton(alarmEditorHelp)
                        }
                        content()
                    }
                    Surface(color = colors.surface) {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (error)
                                Text(
                                    tr(
                                        "Couldn’t save. Your edits are here. Try again.",
                                        "No se guardó. Tus cambios siguen aquí. Reintenta.",
                                    ),
                                    color = colors.error,
                                    modifier =
                                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                )
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                PlainButton(
                                    close,
                                    Modifier.heightIn(min = 52.dp),
                                    enabled = !saving,
                                ) {
                                    Text(tr("Cancel", "Cancelar"))
                                }
                                MainButton(
                                    confirm,
                                    Modifier.weight(1f).heightIn(min = 52.dp),
                                    enabled = valid && !saving,
                                    contentPadding =
                                        PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                ) {
                                    Text(
                                        if (saving) tr("Saving…", "Guardando…") else saveLabel,
                                        modifier = Modifier.fillMaxWidth(),
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun EditorSection(title: String) {
    Text(
        title,
        style = type.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.semantics { heading() },
    )
}

/** The editor keeps a footer above the IME. Recheck the whole field after the viewport shrinks. */
@Composable
internal fun Modifier.revealEditorInput(): Modifier {
    val request = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    val bottom = if (focused) WindowInsets.ime.getBottom(LocalDensity.current) else 0
    LaunchedEffect(focused, bottom) {
        if (focused && bottom > 0) {
            withFrameNanos {}
            request.bringIntoView()
        }
    }
    return bringIntoViewRequester(request).onFocusChanged { focused = it.hasFocus }
}

/**
 * Call the result when something other than a text field is chosen. Otherwise the keyboard stays over
 * what was chosen, and the page jumps back to the field when a window it opened closes again. Someone
 * moving around with a physical keyboard keeps their place.
 */
@Composable
internal fun stopTyping(): () -> Unit {
    val focus = LocalFocusManager.current
    val input = LocalInputModeManager.current
    return { if (input.inputMode == InputMode.Touch) focus.clearFocus() }
}
