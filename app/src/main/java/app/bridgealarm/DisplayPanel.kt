package app.bridgealarm

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
fun DisplayPanel(a: MainActivity, options: WakeOptions, update: (WakeOptions) -> Unit) {
    var show by rememberSaveable { mutableStateOf(false) }
    if (show)
        Dialog(
            onDismissRequest = { show = false },
            properties =
                DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            Challenge(
                Task.PHRASE,
                a.engine().phrase,
                a.time(System.currentTimeMillis()),
                face = options.face,
                exit = { show = false },
            ) {
                show = false
                android.widget.Toast.makeText(
                        a,
                        tr("Challenge solved", "Reto superado"),
                        android.widget.Toast.LENGTH_SHORT,
                    )
                    .show()
            }
        }
    Panel {
        Info(
            Icons.Outlined.Fullscreen,
            tr("Full-screen alarm", "Alarma a pantalla completa"),
            options.face.description(),
        )
        for (pair in AlarmFace.entries.chunked(2)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (face in pair) {
                    Box(Modifier.weight(1f)) {
                        FaceOption(a, face, face == options.face) {
                            update(options.copy(face = face))
                        }
                    }
                }
            }
        }
        Action(tr("Preview full screen", "Ver a pantalla completa"), Icons.Outlined.Visibility) {
            show = true
        }
        Toggle(
            tr("Keep screen on while ringing", "Mantener la pantalla encendida al sonar"),
            options.keepScreenOn,
        ) {
            update(options.copy(keepScreenOn = it))
        }
        Hint(
            tr(
                "When unlocked, Android may show a notification instead. Tap it to open the challenge.",
                "Si el teléfono está desbloqueado, Android puede mostrar un aviso. Tócalo para abrir el reto.",
            ),
        )
    }
}

@Composable
private fun FaceOption(a: MainActivity, face: AlarmFace, selected: Boolean, pick: () -> Unit) {
    val background =
        when (face) {
            AlarmFace.HORIZON -> Ink
            AlarmFace.MIDNIGHT -> Color.Black
            AlarmFace.FOCUS -> Color(0xffffd658)
            AlarmFace.CLASSIC -> colors.surfaceContainerHigh
        }
    val foreground =
        when (face) {
            AlarmFace.HORIZON -> Color.White
            AlarmFace.MIDNIGHT -> Peach
            AlarmFace.FOCUS -> Color.Black
            AlarmFace.CLASSIC -> colors.onSurface
        }
    val label = face.label()
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth()
            .selectable(selected, role = Role.RadioButton, onClick = pick)
            .border(
                if (selected) 2.dp else 1.dp,
                if (selected) colors.primary else colors.outlineVariant,
                shape,
            )
            .padding(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            Modifier.fillMaxWidth().height(86.dp).clearAndSetSemantics {},
            shape = RoundedCornerShape(14.dp),
            color = background,
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (face == AlarmFace.HORIZON) {
                    Image(
                        androidx.compose.ui.res.painterResource(R.drawable.horizon),
                        null,
                        Modifier.fillMaxWidth().height(57.dp).align(Alignment.BottomCenter),
                        contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
                    )
                    Box(
                        Modifier.matchParentSize()
                            .background(
                                androidx.compose.ui.graphics.Brush.verticalGradient(
                                    0f to Ink,
                                    .30f to Ink,
                                    .61f to Color.Transparent,
                                ),
                            ),
                    )
                }
                if (face == AlarmFace.MIDNIGHT)
                    Icon(
                        Icons.Outlined.DarkMode,
                        null,
                        Modifier.align(Alignment.TopCenter).padding(top = 10.dp).size(17.dp),
                        tint = Peach,
                    )
                if (face == AlarmFace.FOCUS)
                    Box(
                        Modifier.align(Alignment.BottomCenter)
                            .padding(bottom = 18.dp)
                            .fillMaxWidth(.47f)
                            .height(4.dp)
                            .background(Color.Black),
                    )
                AlarmTime(
                    a.time(nextDayTime("07:30", System.currentTimeMillis())),
                    21,
                    Modifier.padding(horizontal = 8.dp)
                        .offset(
                            y =
                                when (face) {
                                    AlarmFace.HORIZON -> (-14).dp
                                    AlarmFace.MIDNIGHT -> 8.dp
                                    else -> 0.dp
                                },
                        ),
                    if (face == AlarmFace.FOCUS) FontWeight.Black else FontWeight.Medium,
                    color = foreground,
                )
            }
        }
        Row(
            Modifier.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (selected)
                Icon(
                    Icons.Outlined.Check,
                    null,
                    tint = colors.primary,
                    modifier = Modifier.size(17.dp),
                )
            Text(label, style = type.labelLarge, textAlign = TextAlign.Center)
        }
    }
}
