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
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun DisplayPanel(a: MainActivity, options: WakeOptions, update: (WakeOptions) -> Unit) {
    val engine = a.engine()
    val view by engine.data.collectAsStateWithLifecycle()
    var owner by rememberSaveable { mutableStateOf("") }
    var show by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val revision by PersonalScene.revision.collectAsStateWithLifecycle()
    val library by SceneStore.items.collectAsStateWithLifecycle()
    val custom = owner.isNotEmpty()
    val valid = !custom || view.categories.any { it.id == owner }
    var chosen by remember(owner) { mutableStateOf(engine.options.faceOverride(owner)) }
    val scope = RingScene.resolve(options.face, owner, chosen)
    fun select(face: AlarmFace?) {
        if (!valid) return
        if (custom) {
            engine.options.setFaceOverride(owner, face)
            chosen = face
        } else update(options.copy(face = face ?: AlarmFace.DAWN))
    }

    if (show && valid)
        ChallengePreview(
            a,
            engine.phrase,
            categoryId = owner,
            // An invented name shows where it goes, and that it goes when the switch is off.
            name =
                tr("Morning walk", "Caminata de la mañana").takeIf { options.nameWhenLocked },
        ) {
            show = false
        }

    val defaultName =
        remember(options.face, revision, library) { RingScene(options.face).label(engine.options) }
    val chosenName = remember(scope, revision, library) { scope.label(engine.options) }
    Panel {
        Info(
            Artwork.SCENE,
            tr("Full-screen alarm", "Alarma a pantalla completa"),
            tr(
                "Choose a default or a different background for each category.",
                "Elige un fondo general o uno distinto para cada categoría.",
            ),
        )
        AlarmCategoryPicker(
            a,
            view,
            owner,
            label = tr("Apply to", "Aplicar a"),
            none = tr("Default background", "Fondo general"),
            enabled = !busy,
        ) {
            owner = it
        }
        if (!valid) {
            Hint(tr("Choose an available category.", "Elige una categoría disponible."))
            PlainButton({ owner = "" }) {
                Text(tr("Back to default", "Volver al fondo general"))
            }
        } else {
            if (custom) {
                PickRow(
                    tr("Use default", "Usar fondo general") + " · " + defaultName,
                    chosen == null,
                    enabled = !busy,
                    choose = { select(null) },
                ) {
                    Illustration(Artwork.SCENE, Modifier.size(34.dp))
                }
            }
            Text(
                chosenName + " · " + scope.face.description(),
                style = type.titleSmall,
                color = colors.onSurfaceVariant,
            )
            Action(
                tr("Preview full screen", "Ver a pantalla completa"),
                Artwork.SCENE,
            ) {
                show = true
            }
            key(owner) {
                SceneGallery(
                    a,
                    owner,
                    if (custom) chosen else options.face,
                    categories = view.categories,
                    onDeleted = { affected ->
                        if ("" in affected) update(options.copy(face = AlarmFace.DAWN))
                        if (custom && owner in affected) chosen = null
                    },
                    busy = busy,
                    onBusy = { busy = it },
                    select = ::select,
                )
            }
        }
    }
    Panel {
        Toggle(tr("Animate backgrounds", "Animar fondos"), options.backgroundMotion) {
            update(options.copy(backgroundMotion = it))
        }
        Hint(
            tr(
                "Your GIFs move even in Battery Saver. Aurora and Coast pause then, and with Android’s animations off.",
                "Tus GIF se mueven incluso con el ahorro de batería. Aurora y Costa se detienen entonces, y también sin las animaciones de Android.",
            ),
        )
        Toggle(
            tr("Show the name on a locked phone", "Mostrar el nombre con el teléfono bloqueado"),
            options.nameWhenLocked,
        ) {
            update(options.copy(nameWhenLocked = it))
        }
        Hint(
            tr(
                "The alarm screen says what the alarm is for. A locked phone never shows a name that may hold a code, or the name of an alarm whose phrase is Private or By topic.",
                "La pantalla de alarma dice para qué es la alarma. Con el teléfono bloqueado nunca muestra un nombre que pueda tener un código, ni el de una alarma cuya frase sea Privada o Por tema.",
            ),
        )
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

private fun RingScene.label(options: OptionStore): String =
    if (face == AlarmFace.PHOTO && options.gifPlayback(owner) != null) tr("My GIF", "Mi GIF")
    else face.label()

@Composable
internal fun FaceOption(
    a: MainActivity,
    scene: RingScene,
    selected: Boolean,
    enabled: Boolean,
    caption: String? = null,
    pick: () -> Unit,
) {
    val face = scene.face
    val background =
        when (face) {
            AlarmFace.AURORA,
            AlarmFace.COAST,
            AlarmFace.DAWN,
            AlarmFace.PHOTO,
            AlarmFace.HORIZON -> Ink
            AlarmFace.MIDNIGHT -> Color.Black
            AlarmFace.FOCUS -> Color(0xffffd658)
            AlarmFace.CLASSIC -> colors.surfaceContainerHigh
        }
    val foreground =
        when (face) {
            AlarmFace.AURORA,
            AlarmFace.COAST,
            AlarmFace.DAWN,
            AlarmFace.PHOTO,
            AlarmFace.HORIZON -> Color.White
            AlarmFace.MIDNIGHT -> Peach
            AlarmFace.FOCUS -> Color.Black
            AlarmFace.CLASSIC -> colors.onSurface
        }
    val label = caption ?: scene.label(a.engine().options)
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth()
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = pick)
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
                // The chosen GIF moves here too, so one that is held still gets noticed early.
                if (face.fullImage)
                    SceneImage(
                        scene,
                        Modifier.matchParentSize(),
                        thumbnail = true,
                        clip = selected && scene.playGif && scene.motion,
                    )
                if (face == AlarmFace.HORIZON) {
                    Image(
                        androidx.compose.ui.res.painterResource(R.drawable.sunrise),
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
                // The same moon and stars as on the alarm itself.
                if (face == AlarmFace.MIDNIGHT)
                    Constellation(
                        Modifier.align(Alignment.TopCenter)
                            .padding(top = 3.dp)
                            .fillMaxWidth()
                            .height(36.dp),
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
