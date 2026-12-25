package app.bridgealarm

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Guides are local, dismissible, and never grant access or change the feature they explain. */
internal val Destination.hasGuide
    get() = this != Destination.GUIDES && this != Destination.TIPS

private fun Destination.steps(): List<String> =
    when (this) {
        Destination.ALARMS ->
            listOf(
                tr(
                    "Tap + for an alarm. Challenges lets you practice in silence, and Assistant turns a sentence into a draft.",
                    "Pulsa + para crear una alarma. En Retos practicas en silencio y Asistente convierte una frase en un borrador.",
                ),
                tr(
                    "Pick a time, days and a challenge. Check the next ring time before saving.",
                    "Elige hora, días y reto. Revisa cuándo sonará antes de guardar.",
                ),
                tr(
                    "“Scheduled on this phone” means your next alarm is ready. Tap an alarm to edit, skip, pause, copy or delete it, or to practice in silence.",
                    "«Programada en este teléfono» indica que tu próxima alarma está lista. Toca una alarma para editarla, omitirla, pausarla, duplicarla o eliminarla, o para practicar en silencio.",
                ),
            )
        Destination.CALENDARS ->
            listOf(
                tr(
                    "Allow calendar access to see the accounts on this phone. Connect each calendar separately.",
                    "Permite el acceso para ver las cuentas del teléfono. Conecta cada calendario por separado.",
                ),
                tr(
                    "Choose events and how early to ring. Review the times in Agenda.",
                    "Elige los eventos y con cuánta antelación sonará la alarma. Revisa las horas en Agenda.",
                ),
                tr(
                    "Manage calendars hides a calendar from this tab. Its alarms will still ring. Disconnect to stop them.",
                    "Usa Ver calendarios para ocultar uno de esta pestaña. Sus alarmas siguen sonando. Desconéctalo para detenerlas.",
                ),
            )
        Destination.GROUPS ->
            listOf(
                tr(
                    "Personal alarms work without an account. You can always choose to keep using them on this phone.",
                    "Las alarmas personales funcionan sin cuenta. Siempre puedes seguir usándolas en este teléfono.",
                ),
                tr(
                    "Create a group and add up to nine people. Check who joined and which phones have scheduled the alarm.",
                    "Crea un grupo y añade hasta nueve personas. Comprueba quién se unió y qué teléfonos programaron la alarma.",
                ),
                tr(
                    "Only share codes with people you know. Check the group and permissions before accepting.",
                    "Comparte códigos solo con personas conocidas. Revisa el grupo y los permisos antes de aceptar.",
                ),
                tr(
                    "Open Account to control sharing, report a problem or delete your account.",
                    "Abre Cuenta para gestionar lo que compartes, avisar de un problema o eliminar tu cuenta.",
                ),
            )
        Destination.SETTINGS ->
            listOf(
                tr(
                    "Use Alarm setup to review permissions, Do Not Disturb and the sound test.",
                    "En Configurar alarmas puedes revisar los permisos, No molestar y la prueba de sonido.",
                ),
                tr(
                    "Language follows your device. Choose English or Spanish here to override it.",
                    "El idioma sigue al dispositivo. Aquí puedes elegir español o inglés.",
                ),
            )
        Destination.SETUP ->
            listOf(
                tr(
                    "Repeat the setup guide to check Android access. Every step can be skipped.",
                    "Repite la guía para revisar los permisos de Android. Puedes omitir cualquier paso.",
                ),
                tr(
                    "In Do Not Disturb, allow alarms. Then tap Test in 15 seconds and lock your phone.",
                    "En No molestar, permite las alarmas. Luego pulsa Probar en 15 segundos y bloquea el teléfono.",
                ),
            )
        Destination.SOUNDS ->
            listOf(
                tr(
                    "Preview a tone, check the alarm volume and choose vibration.",
                    "Escucha un tono, comprueba el volumen de alarma y elige si quieres vibración.",
                ),
                tr(
                    "Set the snooze length and choose whether to pause sound while solving a challenge.",
                    "Elige cuánto tiempo posponer la alarma y si quieres pausar el sonido al resolver un reto.",
                ),
            )
        Destination.FACE ->
            listOf(
                tr(
                    "Choose the default background or select a category. Personal alarms and calendars in that category share its background.",
                    "Elige el fondo general o una categoría. Sus alarmas y calendarios usarán el mismo fondo.",
                ),
                tr(
                    "Choose a style, photo or short GIF. It can appear on the lock screen. A new GIF plays by itself. Turn off Play this GIF to keep it still.",
                    "Elige un estilo, una foto o un GIF corto. Podrá verse en la pantalla bloqueada. Un GIF nuevo se anima solo. Desactiva Animar este GIF para dejarlo fijo.",
                ),
                tr(
                    "Preview the time, the name and the challenge. To remove a category’s override, choose Use default.",
                    "Prueba cómo se ven la hora, el nombre y el reto. Para quitar el fondo de una categoría, pulsa Usar fondo general.",
                ),
            )
        Destination.CHALLENGES ->
            listOf(
                tr(
                    "Tap a card to practice silently. Tap its star to use it for new alarms.",
                    "Toca una tarjeta para practicar en silencio. Marca la estrella para usar ese reto en nuevas alarmas.",
                ),
                tr(
                    "In Memory, turn over two cards at a time to find three pairs. In My phrases, try your calendar text.",
                    "En Memoria, busca tres parejas volteando dos cartas a la vez. En Mis frases, prueba el texto de tus calendarios.",
                ),
                tr(
                    "For photo and QR challenges, use the camera or choose math instead. No images are saved.",
                    "En los retos de foto y QR, usa la cámara o cambia a cálculo. No se guardan imágenes.",
                ),
            )
        Destination.BUBBLES ->
            listOf(
                tr(
                    "Give each reminder a message, an interval and active hours. You can keep several.",
                    "Dale a cada recordatorio un mensaje, un intervalo y un horario. Puedes crear varios.",
                ),
                tr(
                    "Set text and background opacity separately. Tap Test to preview the speed and effects.",
                    "Ajusta por separado la opacidad del texto y del fondo. Pulsa Probar para ver la velocidad y los efectos.",
                ),
                tr(
                    "Pause one without affecting the others. Missed reminders are skipped.",
                    "Pausa uno sin cambiar los demás. Los avisos perdidos se omiten.",
                ),
            )
        Destination.ASSISTANT ->
            listOf(
                tr(
                    "Describe an alarm with a time and optional days, like “Weekdays at 7 am for work”.",
                    "Describe una alarma con hora y días, como «De lunes a viernes a las 7 para trabajar».",
                ),
                tr(
                    "Try “45 seconds early” to keep your target time and ring ahead of it. You can also choose a different challenge.",
                    "Prueba «45 segundos antes» para adelantar el aviso y mantener la hora elegida. También puedes cambiar el reto.",
                ),
                tr(
                    "Check for another alarm at the same time. Review the draft and tap Save to schedule it.",
                    "Comprueba si ya hay otra alarma a esa hora. Revisa el borrador y pulsa Guardar para programarla.",
                ),
                tr(
                    "With AI suggestions on (Premium), also ask for a bubble reminder, or ask how something works.",
                    "Con las sugerencias de IA (Premium), pide también una burbuja o pregunta cómo funciona algo.",
                ),
            )
        Destination.BACKUP ->
            listOf(
                tr(
                    "Backups are optional. A copy includes personal alarms and reminder text, even for paused reminders.",
                    "Las copias son opcionales. Incluyen alarmas personales y el texto de los recordatorios, incluso los pausados.",
                ),
                tr(
                    "Keep the passphrase. Select a saved file to review and restore paused copies.",
                    "Conserva la contraseña. Elige un archivo guardado para revisar y restaurar copias en pausa.",
                ),
            )
        Destination.ABOUT ->
            listOf(
                tr(
                    "Check your app version and read how personal and shared alarms use your information.",
                    "Consulta tu versión y cómo se usa tu información en alarmas personales y compartidas.",
                ),
                tr(
                    "For help, email alarmomentapp@gmail.com. Do not send passwords or private codes.",
                    "Escribe a alarmomentapp@gmail.com si necesitas ayuda. No envíes contraseñas ni códigos privados.",
                ),
            )
        Destination.GUIDES,
        Destination.TIPS -> emptyList()
    }

internal fun Destination.lesson() = Lesson(name, label, art, steps())

/** The numbers stay on one line: "1 /" and "3" below it is hard to read. */
internal fun guideStep(step: Int, all: Int) =
    tr("Quick guide", "Guía rápida") + "  ·  $step\u00a0/\u00a0$all"

internal fun LazyListScope.guideItem(a: MainActivity, feature: Destination) {
    if (feature.hasGuide) guideItem(a, feature.lesson())
}

internal fun LazyListScope.guideItem(a: MainActivity, lesson: Lesson) {
    if (!a.engine().prefs.getBoolean(lesson.key, false))
        item(key = lesson.key) { GuideCard(a, lesson) }
}

@Composable
internal fun FeatureGuide(a: MainActivity, feature: Destination) = GuideCard(a, feature.lesson())

@Composable
internal fun GuideCard(a: MainActivity, lesson: Lesson, onClose: (() -> Unit)? = null) {
    val prefs = a.engine().prefs
    var visible by
        remember(lesson.key) {
            mutableStateOf(onClose != null || !prefs.getBoolean(lesson.key, false))
        }
    if (!visible || lesson.steps.isEmpty()) return
    var index by rememberSaveable(lesson.key) { mutableIntStateOf(0) }
    val steps = lesson.steps
    fun finish() {
        lesson.acknowledge(a)
        visible = false
        onClose?.invoke()
    }
    // Alarm scenes can use the same color for primary and the guide surface.
    val foreground = colors.onSecondaryContainer
    val actions = ButtonDefaults.textButtonColors(contentColor = foreground)
    Surface(
        color = colors.secondaryContainer,
        contentColor = foreground,
        shape = RoundedCornerShape(23.dp),
    ) {
        Column(
            Modifier.fillMaxWidth()
                .animateContentSize()
                .padding(start = 15.dp, end = 12.dp, top = 13.dp, bottom = 3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Illustration(lesson.art, Modifier.size(48.dp))
                Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
                    Text(
                        guideStep(index + 1, steps.size),
                        style = type.labelLarge,
                        color = foreground,
                        fontWeight = FontWeight.Bold,
                    )
                    AnimatedContent(steps[index], label = "Guide step") {
                        Text(it, style = type.bodyMedium)
                    }
                }
            }
            // At a large text size the last two take their own line instead of breaking their words.
            FlowRow(Modifier.fillMaxWidth()) {
                PlainButton({ finish() }, colors = actions) { Text(tr("Skip", "Omitir")) }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                    if (index > 0)
                        PlainButton({ index-- }, colors = actions) { Text(tr("Back", "Atrás")) }
                    PlainButton(
                        { if (index == steps.lastIndex) finish() else index++ },
                        colors = actions,
                    ) {
                        Text(
                            if (index == steps.lastIndex) tr("Got it", "Entendido")
                            else tr("Next", "Siguiente"),
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}
