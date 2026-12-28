package app.bridgealarm

/** Pair of English and natural Latin American Spanish strings kept together. */
internal data class BilingualText(val en: String, val es: String) {
    val text: String
        get() = tr(en, es)
}

internal data class HelpFeature(val art: Artwork, val text: BilingualText)

internal data class HelpExample(val title: BilingualText, val detail: BilingualText)

internal data class HelpExtraTip(val title: BilingualText, val body: BilingualText)

internal data class PageHelp(
    val page: Destination,
    val summary: BilingualText,
    val features: List<HelpFeature>,
    val examples: List<HelpExample>,
    val tipKeys: List<String>,
    val extraTips: List<HelpExtraTip> = emptyList(),
    val extraLessons: List<() -> Lesson> = emptyList(),
    val fallbackSteps: List<BilingualText> = emptyList(),
    /** Named only when the help is about an editor rather than the page behind it. */
    val title: BilingualText? = null,
)

/** Reused tips looked up from [tipTopics] so copy is never maintained twice. */
internal fun PageHelp.resolveTips(topics: List<TipTopic> = tipTopics()): List<Tip> {
    val byKey = topics.flatMap { it.tips }.associateBy { it.key }
    return tipKeys.mapNotNull { byKey[it] }
}

/** Reused step-by-step lessons from [Tutorials] and [GuideCatalog], or fallback steps when needed. */
internal fun PageHelp.resolveLessons(): List<Lesson> =
    buildList {
        if (title == null && page.hasGuide) add(page.lesson())
        for (make in extraLessons) add(make())
    }

internal fun PageHelp.allStepTexts(): List<String> {
    val lessonSteps = resolveLessons().flatMap { it.steps }
    return if (lessonSteps.isNotEmpty()) lessonSteps else fallbackSteps.map { it.text }
}

internal val pageHelpCatalog: Map<Destination, PageHelp> =
    listOf(
        PageHelp(
            page = Destination.ALARMS,
            summary =
                BilingualText(
                    "See your upcoming alarms, turn them on or off, and add new ones fast.",
                    "Mira tus próximas alarmas, actívalas o páusalas y crea nuevas en segundos.",
                ),
            features =
                listOf(
                    HelpFeature(
                        Artwork.DISMISS,
                        BilingualText(
                            "New alarms start with Simple dismiss (hold to stop, no puzzle) until you star another challenge.",
                            "Las alarmas nuevas empiezan con Apagado simple (mantén pulsado para parar, sin reto) hasta que marques otro reto con estrella.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.STARS,
                        BilingualText(
                            "Each card shows its challenge picture in the top right corner, with small moving stars when AI phrasing is on.",
                            "Cada tarjeta muestra el dibujo de su reto arriba a la derecha, con estrellitas en movimiento cuando las frases de IA están activas.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.WORK,
                        BilingualText(
                            "Group alarms by category, use emoji as category pictures, hold a category to drag it in your own order, and fold Recent when you want a cleaner list.",
                            "Agrupa tus alarmas por categoría, usa emojis como imagen, mantén pulsada una categoría para arrastrarla y pliega Recientes cuando quieras ver menos.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.CLOCK,
                        BilingualText(
                            "After the alarm can open an app or a website, say the time, turn on the flashlight, set the volume or start a phone routine.",
                            "Después de la alarma puede abrir una app o un sitio web, decir la hora, prender la linterna, ajustar el volumen o iniciar una rutina del teléfono.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.BUBBLES,
                        BilingualText(
                            "See today’s bubble tally at the top, or add the Bubbles today widget to your home screen.",
                            "Mira el conteo de burbujas de hoy arriba o añade el widget Burbujas de hoy a tu pantalla de inicio.",
                        ),
                    ),
                ),
            examples =
                listOf(
                    HelpExample(
                        BilingualText("Quick laundry timer", "Aviso rápido para la ropa"),
                        BilingualText(
                            "Tap + and pick +30 min for a one-time reminder without changing your daily alarms.",
                            "Toca + y elige +30 min para un aviso único sin mover tus alarmas diarias.",
                        ),
                    ),
                    HelpExample(
                        BilingualText("Morning order your way", "Tu mañana en tu orden"),
                        BilingualText(
                            "Group by category, then hold Morning and drag it above Work. Fold Recent after clearing yesterday’s list.",
                            "Agrupa por categoría, mantén pulsada Mañana y arrástrala arriba de Trabajo. Pliega Recientes para despejar la lista.",
                        ),
                    ),
                    HelpExample(
                        BilingualText("Wake up to your music", "Despierta con tu música"),
                        BilingualText(
                            "Edit your 7:00 AM alarm, tap its sound, pick Spotify and paste the link of a playlist.",
                            "Edita tu alarma de las 7:00, toca su sonido, elige Spotify y pega el enlace de una playlist.",
                        ),
                    ),
                ),
            tipKeys = listOf("quick", "pause", "awake"),
            extraLessons = listOf(::manualLesson),
        ),
        PageHelp(
            page = Destination.BUBBLES,
            summary =
                BilingualText(
                    "Send gentle floating notes across your phone screen with no alarm sound.",
                    "Muestra notas suaves flotando en la pantalla del teléfono, sin sonido de alarma.",
                ),
            features =
                listOf(
                    HelpFeature(
                        Artwork.BUBBLES,
                        BilingualText(
                            "Create several floating reminders, each with its own message, schedule and active hours.",
                            "Crea varios recordatorios flotantes, cada uno con su mensaje, horario y frecuencia.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.PAINT,
                        BilingualText(
                            "Pick a ready-made look, bubble shapes, diagonal paths, colors, text opacity and a light-up mode.",
                            "Elige un estilo listo, formas de burbuja, recorridos en diagonal, colores, opacidad del texto y modo luminoso.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.NAP,
                        BilingualText(
                            "Pause one reminder without touching the others, or preview how it moves with Test bubble.",
                            "Pausa un recordatorio sin afectar los demás o mira cómo se mueve con Probar burbuja.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.SUN,
                        BilingualText(
                            "Keep track of your day with the Bubbles today home-screen widget and the Quick Settings tile.",
                            "Lleva la cuenta del día con el widget Burbujas de hoy en tu inicio y el botón de Ajustes rápidos.",
                        ),
                    ),
                ),
            examples =
                listOf(
                    HelpExample(
                        BilingualText("Drink water while working", "Tomar agua mientras trabajas"),
                        BilingualText(
                            "Set “Drink water” every 60 minutes from 9:00 AM to 6:00 PM with a soft pill shape.",
                            "Programa «Toma agua» cada 60 minutos de 9:00 a 18:00 con una forma de píldora suave.",
                        ),
                    ),
                    HelpExample(
                        BilingualText("Keep a gentle cue handy", "Ten una señal suave a la vista"),
                        BilingualText(
                            "Turn on Persistent bubble so a small movable circle stays on screen showing how many times it popped up today.",
                            "Activa Burbuja persistente para dejar un círculo pequeño y movible que muestra cuántas veces apareció hoy.",
                        ),
                    ),
                ),
            tipKeys = listOf("bubble-styles", "persistent", "widget"),
        ),
        PageHelp(
            page = Destination.CALENDARS,
            summary =
                BilingualText(
                    "Turn events from your synced calendars and contact birthdays into alarms automatically.",
                    "Convierte citas de tus calendarios sincronizados y cumpleaños de contactos en alarmas automáticas.",
                ),
            features =
                listOf(
                    HelpFeature(
                        Artwork.CALENDAR,
                        BilingualText(
                            "Connect each calendar separately and pick Prefix, All timed or Pick events, plus optional all-day events.",
                            "Conecta cada calendario por separado y elige Prefijo, Con hora o Elegir eventos, además de eventos de todo el día si quieres.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.DISMISS,
                        BilingualText(
                            "New calendars start with Simple dismiss unless you star a different default challenge or change the rule.",
                            "Los calendarios nuevos empiezan con Apagado simple, salvo que marques otro reto con estrella o cambies la regla.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.WORK,
                        BilingualText(
                            "Create a category at the top of the page. It can hold your own alarms, calendars or both, with a picture or an emoji.",
                            "Crea una categoría en la parte de arriba. Puede tener tus alarmas, calendarios o ambos, con un dibujo o un emoji.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.GIFT,
                        BilingualText(
                            "Turn on birthday alarms from your phone contacts, even without granting calendar access.",
                            "Activa alarmas para los cumpleaños de tus contactos, incluso sin dar permiso de calendario.",
                        ),
                    ),
                ),
            examples =
                listOf(
                    HelpExample(
                        BilingualText("Add an alarm by voice", "Crea una alarma por voz"),
                        BilingualText(
                            "Connect your Google calendar with Prefix, then ask your assistant to add “Alarmoment Pick up the cake” at 5:00 PM.",
                            "Conecta tu calendario de Google con Prefijo y pide a tu asistente añadir «Alarmoment Recoger el pastel» a las 17:00.",
                        ),
                    ),
                    HelpExample(
                        BilingualText("Leave early for appointments", "Salir con tiempo a citas"),
                        BilingualText(
                            "Open Edit rules on your Work calendar and ring 15 minutes before each meeting.",
                            "Abre Editar reglas en tu calendario de Trabajo y hazlo sonar 15 minutos antes de cada reunión.",
                        ),
                    ),
                    HelpExample(
                        BilingualText("Check your next days", "Revisar tus próximos días"),
                        BilingualText(
                            "Switch to Agenda to see upcoming calendar alarms in order, or to By event to adjust one event at a time.",
                            "Cambia a Agenda para ver las próximas alarmas en orden o a Por evento para ajustar una cita puntual.",
                        ),
                    ),
                ),
            tipKeys = listOf("gemini", "prefixes", "which-events"),
            extraLessons = listOf(::agendaLesson, ::eventsLesson),
        ),
        PageHelp(
            page = Destination.GROUPS,
            summary =
                BilingualText(
                    "Share alarms with people you trust and keep optional strict check-ins together.",
                    "Comparte alarmas con personas de confianza y activa comprobaciones estrictas opcionales.",
                ),
            features =
                listOf(
                    HelpFeature(
                        Artwork.PEOPLE,
                        BilingualText(
                            "Create a group for up to nine people and see whose phone has scheduled each shared alarm.",
                            "Crea un grupo de hasta nueve personas y mira qué teléfonos ya programaron cada alarma compartida.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.LOCK,
                        BilingualText(
                            "Add local names, photos and encrypted private notes that stay only on your phones.",
                            "Añade nombres locales, fotos y notas privadas cifradas que se quedan solo en sus teléfonos.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.CLOCK,
                        BilingualText(
                            "Each person snoozes or stops the alarm on their own phone and can leave a group anytime.",
                            "Cada persona pospone o detiene la alarma en su propio teléfono y puede salir cuando quiera.",
                        ),
                    ),
                ),
            examples =
                listOf(
                    HelpExample(
                        BilingualText("Morning run with a friend", "Salir a correr con un amigo"),
                        BilingualText(
                            "Create a group for your 6:30 AM run so both phones ring and show when each alarm is scheduled.",
                            "Crea un grupo para correr a las 6:30 y ver en ambos teléfonos que la alarma quedó programada.",
                        ),
                    ),
                    HelpExample(
                        BilingualText("Family trip wakeup", "Despertar para un viaje familiar"),
                        BilingualText(
                            "Invite family members for an early airport alarm. Everyone can see their own local time zone.",
                            "Invita a tu familia para la alarma del aeropuerto. Cada quien ve su propia zona horaria.",
                        ),
                    ),
                ),
            tipKeys = listOf("groups", "accountability", "private-profile"),
        ),
        PageHelp(
            page = Destination.SETTINGS,
            summary =
                BilingualText(
                    "Set up how Alarmoment looks, sounds, checks permissions and helps you.",
                    "Configura cómo se ve y suena Alarmoment, revisa los permisos y encuentra ayuda.",
                ),
            features =
                listOf(
                    HelpFeature(
                        Artwork.GEAR,
                        BilingualText(
                            "Open Alarm setup to check permissions, Do Not Disturb, full-screen ringing and sound tests.",
                            "Abre Configurar alarmas para revisar permisos, No molestar, pantalla completa y pruebas de sonido.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.MOON,
                        BilingualText(
                            "Choose light or dark mode and pick English or Spanish right here.",
                            "Elige modo claro u oscuro y selecciona español o inglés desde aquí.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.NOTES,
                        BilingualText(
                            "Adjust sounds, alarm screens, challenges, the alarm assistant and optional encrypted backups.",
                            "Ajusta sonidos, pantallas de alarma, retos, el asistente y las copias cifradas opcionales.",
                        ),
                    ),
                ),
            examples =
                listOf(
                    HelpExample(
                        BilingualText("Switch to dark mode at night", "Cambiar a modo oscuro"),
                        BilingualText(
                            "Choose Light or Dark in Settings so the screens feel comfortable in bed.",
                            "Elige Claro u Oscuro en Ajustes para que la pantalla sea cómoda de noche.",
                        ),
                    ),
                    HelpExample(
                        BilingualText("Check your alarm before a trip", "Revisar antes de viajar"),
                        BilingualText(
                            "Open Alarm setup to run a quick test alarm and make sure Android allows exact alarms.",
                            "Abre Configurar alarmas para hacer una prueba rápida y confirmar que Android permite alarmas exactas.",
                        ),
                    ),
                ),
            tipKeys = listOf("full-screen", "audio-output"),
            extraTips =
                listOf(
                    HelpExtraTip(
                        BilingualText("Occasional tips", "Consejos ocasionales"),
                        BilingualText(
                            "Turn off Occasional tips at the bottom of Settings if you prefer not to see a weekly idea when opening the app.",
                            "Desactiva Consejos ocasionales al final de Ajustes si prefieres no ver una idea semanal al abrir la app.",
                        ),
                    ),
                ),
        ),
        PageHelp(
            page = Destination.SETUP,
            summary =
                BilingualText(
                    "Check every Android permission that helps your alarms ring loud and on time.",
                    "Revisa los permisos de Android que ayudan a que tus alarmas suenen a tiempo y a la vista.",
                ),
            features =
                listOf(
                    HelpFeature(
                        Artwork.LOCK,
                        BilingualText(
                            "Review exact alarms, notifications, lock-screen alerts and Open over other apps.",
                            "Revisa alarmas exactas, notificaciones, pantalla bloqueada y Abrir sobre otras apps.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.MOON,
                        BilingualText(
                            "Check Do Not Disturb so silent phone modes still let alarms ring through.",
                            "Comprueba No molestar para que el silencio del teléfono siga dejando sonar las alarmas.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.CLOCK,
                        BilingualText(
                            "Run a 15-second sound test and check your time zone before important mornings.",
                            "Haz una prueba de sonido de 15 segundos y revisa tu zona horaria antes de un día importante.",
                        ),
                    ),
                ),
            examples =
                listOf(
                    HelpExample(
                        BilingualText("Alarm while watching a video", "Alarma mientras ves un video"),
                        BilingualText(
                            "Turn on Open over other apps so the challenge covers the app you’re using instead of showing a small banner.",
                            "Activa Abrir sobre otras apps para que el reto cubra la app que usas en lugar de mostrar solo un aviso pequeño.",
                        ),
                    ),
                    HelpExample(
                        BilingualText("Quick bedtime check", "Revisión rápida antes de dormir"),
                        BilingualText(
                            "Tap Test in 15 seconds, lock your phone, and confirm the alarm screen wakes it up.",
                            "Toca Probar en 15 segundos, bloquea el teléfono y confirma que la alarma enciende la pantalla.",
                        ),
                    ),
                ),
            tipKeys = listOf("full-screen"),
            extraTips =
                listOf(
                    HelpExtraTip(
                        BilingualText("Do Not Disturb & Samsung", "No molestar y Samsung"),
                        BilingualText(
                            "Allow Alarms inside Do Not Disturb or Bedtime mode. On Galaxy phones, add Alarmoment to Never sleeping apps.",
                            "Permite Alarmas dentro de No molestar o Descanso. En teléfonos Galaxy, añade Alarmoment a Aplicaciones sin suspensión.",
                        ),
                    ),
                ),
        ),
        PageHelp(
            page = Destination.SOUNDS,
            summary =
                BilingualText(
                    "Choose how alarms sound, where they play, how snooze works and quiet hours for hourly alarms.",
                    "Elige cómo suenan las alarmas, por dónde se escuchan, cómo posponer y las horas de silencio.",
                ),
            features =
                listOf(
                    HelpFeature(
                        Artwork.NOTES,
                        BilingualText(
                            "Preview built-in tones or add your own audio file saved privately on this phone.",
                            "Escucha tonos integrados o añade tu propio audio guardado de forma privada en este teléfono.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.HEADPHONES,
                        BilingualText(
                            "Wake up to Spotify: paste the link of a song, playlist or podcast. If it doesn’t start, your backup sound rings. To play Spotify on the phone speaker with Bluetooth connected, choose Speaker or System under Alarm output and open the optional routine section (ready-to-import files for Samsung, or Tasker/MacroDroid and manual options for other Android phones).",
                            "Despierta con Spotify: pega el enlace de una canción, playlist o podcast. Si no empieza, suena tu sonido de respaldo. Para que Spotify suene por el altavoz con Bluetooth conectado, elige Altavoz o Sistema en Salida de audio de la alarma y abre la rutina opcional (archivos para importar en Samsung, o Tasker/MacroDroid y opciones manuales para otros Android).",
                        ),
                    ),
                    HelpFeature(
                        Artwork.SUN,
                        BilingualText(
                            "Start gently with gradual volume that rises from a lower level to your phone’s alarm volume.",
                            "Empieza suave con volumen gradual que sube poco a poco hasta el volumen de alarma del teléfono.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.MOON,
                        BilingualText(
                            "Set quiet hours for hourly alarms, pick snooze minutes and pause sound while you solve a challenge.",
                            "Define horas de silencio para alarmas por hora, elige los minutos de posponer y pausa el sonido al resolver un reto.",
                        ),
                    ),
                ),
            examples =
                listOf(
                    HelpExample(
                        BilingualText("Wake up gradually", "Despertar poco a poco"),
                        BilingualText(
                            "Turn on Gradual volume starting at 10% over 60 seconds so the morning feels calmer.",
                            "Activa Volumen gradual empezando al 10 % durante 60 segundos para despertar con más calma.",
                        ),
                    ),
                    HelpExample(
                        BilingualText("Sleep without hourly rings", "Dormir sin avisos por hora"),
                        BilingualText(
                            "Set hourly quiet hours from 10:00 PM to 7:00 AM. Your regular morning alarm still rings normally.",
                            "Pon horas de silencio de 22:00 a 7:00. Tu alarma normal de la mañana sigue sonando igual.",
                        ),
                    ),
                ),
            tipKeys = listOf("audio-output"),
            extraTips =
                listOf(
                    HelpExtraTip(
                        BilingualText("Pause sound during challenges", "Pausar el sonido durante el reto"),
                        BilingualText(
                            "With this switch on, the alarm quiets as soon as you start answering and comes back if you leave the challenge.",
                            "Con esta opción activa, el sonido se pausa en cuanto empiezas a responder y vuelve si sales del reto.",
                        ),
                    ),
                ),
        ),
        PageHelp(
            page = Destination.FACE,
            summary =
                BilingualText(
                    "Pick the background style, photo or moving GIF shown when your alarm rings.",
                    "Elige el fondo, foto o GIF en movimiento que se ve cuando suena tu alarma.",
                ),
            features =
                listOf(
                    HelpFeature(
                        Artwork.SCENE,
                        BilingualText(
                            "Set a default look for all alarms or give each category its own background.",
                            "Elige un diseño general para todas las alarmas o dale un fondo propio a cada categoría.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.STARS,
                        BilingualText(
                            "Add photos or short GIFs. Your GIFs play automatically, even in Battery Saver, unless you pause them.",
                            "Añade fotos o GIF cortos. Tus GIF se animan solos, incluso con ahorro de batería, salvo que los pauses.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.CLOCK,
                        BilingualText(
                            "Use Preview full screen to see the clock and challenge before morning.",
                            "Usa Ver a pantalla completa para comprobar cómo se ven la hora y el reto antes de mañana.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.NAME_TAG,
                        BilingualText(
                            "The alarm’s name appears under the time. Turn off Show the name on a locked phone if nobody else should read it. It then shows once you unlock.",
                            "El nombre de la alarma aparece debajo de la hora. Desactiva Mostrar el nombre con el teléfono bloqueado si nadie más debe leerlo. Entonces se ve al desbloquear.",
                        ),
                    ),
                ),
            examples =
                listOf(
                    HelpExample(
                        BilingualText("A calm sunrise for Work", "Un amanecer tranquilo para Trabajo"),
                        BilingualText(
                            "Pick your Work category under Apply to and choose a softer theme just for work mornings.",
                            "Elige tu categoría Trabajo en Aplicar a y selecciona un fondo más suave solo para días laborales.",
                        ),
                    ),
                    HelpExample(
                        BilingualText("Keep a favorite GIF still", "Dejar quieto un GIF favorito"),
                        BilingualText(
                            "Turn off Play this GIF or Animate backgrounds if you prefer a calm still picture when waking.",
                            "Desactiva Animar este GIF o Animar fondos si prefieres una imagen fija al despertar.",
                        ),
                    ),
                ),
            tipKeys = emptyList(),
            extraTips =
                listOf(
                    HelpExtraTip(
                        BilingualText("Private on your phone", "Privado en tu teléfono"),
                        BilingualText(
                            "Photos and GIFs you pick stay on this phone and are not included in cloud backups.",
                            "Las fotos y los GIF que eliges se quedan en este teléfono y no entran en las copias en la nube.",
                        ),
                    ),
                    HelpExtraTip(
                        BilingualText("Clear a category look", "Quitar el fondo de una categoría"),
                        BilingualText(
                            "Choose a category and tap Use default to bring it back to your main alarm background.",
                            "Elige una categoría y toca Usar fondo general para volver al fondo principal de tus alarmas.",
                        ),
                    ),
                ),
        ),
        PageHelp(
            page = Destination.CHALLENGES,
            summary =
                BilingualText(
                    "Practice every challenge silently and pick the default used for new alarms and calendars.",
                    "Practica cada reto en silencio y elige cuál usarán por defecto tus alarmas y calendarios nuevos.",
                ),
            features =
                listOf(
                    HelpFeature(
                        Artwork.DISMISS,
                        BilingualText(
                            "Simple dismiss (hold to stop, no puzzle) is the default until you star another challenge.",
                            "Apagado simple (mantén pulsado para parar, sin reto) es la opción inicial hasta que marques otro reto con estrella.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.PAIRS,
                        BilingualText(
                            "Tap any card to practice code, phrase, math, combo, random, photo, QR or memory without sound.",
                            "Toca cualquier tarjeta para practicar código, frase, cálculo, combinado, aleatorio, foto, QR o memoria sin sonido.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.AI_PEN,
                        BilingualText(
                            "With AI phrasing (Premium), the AI writes a new phrase from the title for every ring. Its cards have small moving stars.",
                            "Con las frases con IA (Premium), la IA escribe una frase nueva según el título cada vez que suena. Sus tarjetas tienen estrellitas que se mueven.",
                        ),
                    ),
                ),
            examples =
                listOf(
                    HelpExample(
                        BilingualText("Switch default to Math", "Cambiar el reto inicial a Cálculo"),
                        BilingualText(
                            "Tap the star on Math so every new alarm and calendar starts with a quick math problem instead of Simple dismiss.",
                            "Toca la estrella en Cálculo para que cada alarma y calendario nuevo use un cálculo rápido en vez de Apagado simple.",
                        ),
                    ),
                    HelpExample(
                        BilingualText("Test a calendar phrase", "Probar una frase del calendario"),
                        BilingualText(
                            "Open My phrases to practice the exact line a typing alarm will ask for when it rings.",
                            "Abre Mis frases para practicar el texto exacto que te pedirá una alarma de escritura al sonar.",
                        ),
                    ),
                ),
            tipKeys = listOf("challenges"),
            extraTips =
                listOf(
                    HelpExtraTip(
                        BilingualText("Photo, QR and Random", "Foto, QR y Aleatorio"),
                        BilingualText(
                            "Random chooses only phrase, code or math, never photo or QR. For photo and QR, you can always fall back to math.",
                            "Aleatorio solo elige frase, código o cálculo, nunca foto ni QR. En foto y QR siempre puedes cambiar a cálculo.",
                        ),
                    ),
                ),
        ),
        PageHelp(
            page = Destination.ASSISTANT,
            summary =
                BilingualText(
                    "Say what you need in your own words. You review every draft before it is saved.",
                    "Di lo que necesitas con tus palabras. Revisas cada borrador antes de guardarlo.",
                ),
            features =
                listOf(
                    HelpFeature(
                        Artwork.STARS,
                        BilingualText(
                            "Turn one sentence into one alarm or a full set of alarms with times, days and challenges.",
                            "Convierte una frase en una alarma o en varias con horas, días y retos distintos.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.BUBBLES,
                        BilingualText(
                            "With AI suggestions (Premium), ask for a bubble reminder too, such as “Remind me to drink water every hour”.",
                            "Con las sugerencias de IA (Premium), pide también una burbuja, como «Recuérdame beber agua cada hora».",
                        ),
                    ),
                    HelpFeature(
                        Artwork.NOTEBOOK,
                        BilingualText(
                            "Ask it how something works, or what you have saved, such as “What alarms do I have tomorrow?”",
                            "Pregúntale cómo funciona algo o qué tienes guardado, como «¿Qué alarmas tengo mañana?»",
                        ),
                    ),
                    HelpFeature(
                        Artwork.AI_PEN,
                        BilingualText(
                            "With AI phrasing (Premium), get a fresh phrase written from the alarm title for every ring.",
                            "Con las frases con IA (Premium), recibe una frase nueva según el título cada vez que suena la alarma.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.CLOCK,
                        BilingualText(
                            "Spot conflicts and undo an entire batch right away if you change your mind.",
                            "Detecta choques de horario y deshaz todo el grupo al instante si cambias de idea.",
                        ),
                    ),
                ),
            examples =
                listOf(
                    HelpExample(
                        BilingualText("One weekday alarm", "Una alarma entre semana"),
                        BilingualText(
                            "Type “Weekdays at 7 am for work” and check the next ring before tapping Save.",
                            "Escribe «De lunes a viernes a las 7 para trabajar» y revisa cuándo sonará antes de Guardar.",
                        ),
                    ),
                    HelpExample(
                        BilingualText("Three wake-ups at once", "Tres avisos de una vez"),
                        BilingualText(
                            "Type “Weekdays 6:00 math, 6:15 QR and 6:30 memory” to review and create all three together.",
                            "Escribe «De lunes a viernes 6:00 cálculo, 6:15 QR y 6:30 memoria» para crear las tres juntas.",
                        ),
                    ),
                    HelpExample(
                        BilingualText("Ask a question", "Haz una pregunta"),
                        BilingualText(
                            "With AI suggestions on, type “How do I skip an alarm just once?” The answer can take you to the right page.",
                            "Con las sugerencias de IA, escribe «¿Cómo omito una alarma solo una vez?». La respuesta puede llevarte a la página.",
                        ),
                    ),
                ),
            tipKeys = listOf("batch"),
            extraTips =
                listOf(
                    HelpExtraTip(
                        BilingualText("Safe drafts, offline too", "Borradores seguros, incluso sin conexión"),
                        BilingualText(
                            "Basic alarm text works right on this phone without internet. Nothing is scheduled until you confirm.",
                            "El texto básico funciona en este teléfono sin internet. No se programa nada hasta que lo confirmes.",
                        ),
                    ),
                    HelpExtraTip(
                        BilingualText("What Premium includes", "Qué incluye Premium"),
                        BilingualText(
                            "The AI alarm assistant, AI phrasing for alarms and calendars, your own calendar phrases and wake-up planning. Alarms ring without it.",
                            "El asistente de alarmas con IA, las frases con IA para alarmas y calendarios, tus propias frases de calendario y la ayuda para planear cuándo despertar. Las alarmas suenan sin Premium.",
                        ),
                    ),
                    HelpExtraTip(
                        BilingualText("Your list stays here", "Tu lista se queda aquí"),
                        BilingualText(
                            "When you ask what you have saved, this phone makes the list. The AI only gets your question and your next calendar events.",
                            "Cuando preguntas qué tienes guardado, este teléfono hace la lista. La IA solo recibe tu pregunta y tus próximas citas del calendario.",
                        ),
                    ),
                ),
        ),
        PageHelp(
            page = Destination.BACKUP,
            summary =
                BilingualText(
                    "Save a private encrypted copy of your personal alarms and bubble reminders whenever you choose.",
                    "Guarda cuando quieras una copia privada cifrada de tus alarmas personales y burbujas.",
                ),
            features =
                listOf(
                    HelpFeature(
                        Artwork.CLOUD,
                        BilingualText(
                            "Save an encrypted file to Google Drive or this phone, or store one copy on your Alarmoment account.",
                            "Guarda un archivo cifrado en Google Drive o en el teléfono, o guarda una copia en tu cuenta de Alarmoment.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.LOCK,
                        BilingualText(
                            "Lock backups with a passphrase of at least 12 characters that never leaves your phone.",
                            "Protege tus copias con una contraseña de al menos 12 caracteres que nunca sale de tu teléfono.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.CALENDAR,
                        BilingualText(
                            "Restored items come back paused and never overwrite alarms you already have.",
                            "Los elementos restaurados llegan en pausa y nunca reemplazan tus alarmas actuales.",
                        ),
                    ),
                ),
            examples =
                listOf(
                    HelpExample(
                        BilingualText("Moving to a new phone", "Cambio a un teléfono nuevo"),
                        BilingualText(
                            "Save an encrypted file to Drive on your old phone, then pick Restore from file on the new one.",
                            "Guarda un archivo cifrado en Drive en tu teléfono anterior y elige Restaurar desde archivo en el nuevo.",
                        ),
                    ),
                    HelpExample(
                        BilingualText("Double-check before enabling", "Revisar lo restaurado"),
                        BilingualText(
                            "After restoring, review the paused alarms and turn on only the ones you want right now.",
                            "Después de restaurar, revisa las alarmas en pausa y activa solo las que necesites ahora.",
                        ),
                    ),
                ),
            tipKeys = emptyList(),
            extraTips =
                listOf(
                    HelpExtraTip(
                        BilingualText("What’s inside a backup", "Qué incluye una copia"),
                        BilingualText(
                            "Includes personal alarms and bubble reminders (even paused ones). Excludes calendars, groups, sign-in details, photos, GIFs and audio files.",
                            "Incluye alarmas personales y burbujas (incluso en pausa). Excluye calendarios, grupos, datos de acceso, fotos, GIF y archivos de audio.",
                        ),
                    ),
                    HelpExtraTip(
                        BilingualText("Keep your passphrase safe", "Cuida tu contraseña"),
                        BilingualText(
                            "Backups are manual only and Alarmoment cannot recover a lost passphrase.",
                            "Las copias son manuales y Alarmoment no puede recuperar una contraseña perdida.",
                        ),
                    ),
                ),
        ),
        PageHelp(
            page = Destination.GUIDES,
            summary =
                BilingualText(
                    "Replay any quick walkthrough for Alarmoment features or challenges whenever you need a refresher.",
                    "Repite cualquier guía rápida de funciones o retos cuando necesites refrescar la memoria.",
                ),
            features =
                listOf(
                    HelpFeature(
                        Artwork.WRITE,
                        BilingualText(
                            "Search tutorials by word and open the matching feature right after reading the steps.",
                            "Busca tutoriales por palabra y abre la función correspondiente justo después de leer los pasos.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.PUZZLE,
                        BilingualText(
                            "Walk through every challenge type, including Memory, Photo and QR, before practicing.",
                            "Repasa cada tipo de reto, incluidos Memoria, Foto y QR, antes de practicar.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.CALENDAR,
                        BilingualText(
                            "Run the optional voice-assistant check to confirm a synced event turned into an alarm.",
                            "Usa la comprobación opcional de asistente de voz para confirmar que una cita se volvió alarma.",
                        ),
                    ),
                ),
            examples =
                listOf(
                    HelpExample(
                        BilingualText("Skipped a guide too soon", "Omitiste una guía por error"),
                        BilingualText(
                            "Search “bubbles” or “agenda” to replay its quick guide right here.",
                            "Busca «burbujas» o «agenda» para volver a ver su guía rápida aquí mismo.",
                        ),
                    ),
                    HelpExample(
                        BilingualText("Confirm a voice-created event", "Confirmar una cita por voz"),
                        BilingualText(
                            "After asking Gemini to add an event, scroll down to check that this phone found it.",
                            "Después de pedirle una cita a Gemini, baja para confirmar que este teléfono la encontró.",
                        ),
                    ),
                ),
            tipKeys = listOf("arrived"),
            extraTips =
                listOf(
                    HelpExtraTip(
                        BilingualText("Look freely", "Consulta sin cambiar nada"),
                        BilingualText(
                            "Replaying a tutorial never changes your alarms, permissions or saved settings.",
                            "Repetir un tutorial nunca cambia tus alarmas, permisos ni ajustes guardados.",
                        ),
                    ),
                ),
            fallbackSteps =
                listOf(
                    BilingualText(
                        "Type a short word in Search tutorials to filter the list.",
                        "Escribe una palabra corta en Buscar tutoriales para filtrar la lista.",
                    ),
                    BilingualText(
                        "Tap a feature or challenge to read its steps inside this screen.",
                        "Toca una función o un reto para leer sus pasos aquí mismo.",
                    ),
                    BilingualText(
                        "Tap Open at the bottom of the guide to jump straight to that feature and try it.",
                        "Toca Abrir al final de la guía para ir directo a esa función y probarla.",
                    ),
                ),
        ),
        PageHelp(
            page = Destination.TIPS,
            summary =
                BilingualText(
                    "Browse short everyday ideas and jump straight to the screen that uses each one.",
                    "Explora ideas breves para el día a día y salta directo a la pantalla de cada una.",
                ),
            features =
                listOf(
                    HelpFeature(
                        Artwork.SUN,
                        BilingualText(
                            "Filter tips by topic (Calendars, Alarms, Bubbles or Friends) or browse All together.",
                            "Filtra los consejos por tema (Calendarios, Alarmas, Burbujas o Amigos) o míralos todos juntos.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.STARS,
                        BilingualText(
                            "Copy example voice phrases and quick ideas you can try right away.",
                            "Mira frases de ejemplo y trucos rápidos que puedes probar en el momento.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.CLOCK,
                        BilingualText(
                            "Each tip with a button opens the exact tab or editor it talks about.",
                            "Cada consejo con botón abre la pestaña o el editor exacto del que habla.",
                        ),
                    ),
                ),
            examples =
                listOf(
                    HelpExample(
                        BilingualText("Try voice alarms", "Probar alarmas por voz"),
                        BilingualText(
                            "Pick the Calendars topic to read how prefixes let any assistant create Alarmoment alarms.",
                            "Elige el tema Calendarios para ver cómo los prefijos permiten crear alarmas con cualquier asistente.",
                        ),
                    ),
                    HelpExample(
                        BilingualText("Find a quieter reminder", "Buscar un aviso sin sonido"),
                        BilingualText(
                            "Open the Bubbles topic to compare floating note styles and add the home-screen widget.",
                            "Abre el tema Burbujas para comparar estilos de notas flotantes y usar el widget de inicio.",
                        ),
                    ),
                ),
            tipKeys = emptyList(),
            extraTips =
                listOf(
                    HelpExtraTip(
                        BilingualText("Read-only ideas", "Solo ideas, sin cambios"),
                        BilingualText(
                            "Reading Tips never turns on a setting or changes an alarm until you act on that screen.",
                            "Leer Consejos nunca activa una opción ni cambia una alarma hasta que tú decidas hacerlo.",
                        ),
                    ),
                    HelpExtraTip(
                        BilingualText("Weekly opening tips", "Consejos semanales al abrir"),
                        BilingualText(
                            "You can turn occasional tips on or off anytime under Settings.",
                            "Puedes activar o desactivar los consejos ocasionales cuando quieras en Ajustes.",
                        ),
                    ),
                ),
            fallbackSteps =
                listOf(
                    BilingualText(
                        "Pick a topic at the top, or leave All selected to browse everything.",
                        "Elige un tema arriba o deja Todas para ver la lista completa.",
                    ),
                    BilingualText(
                        "Read the short card and try the example wording if one is shown.",
                        "Lee la tarjeta breve y prueba la frase de ejemplo si aparece una.",
                    ),
                    BilingualText(
                        "Tap the card’s button to jump directly to that feature.",
                        "Toca el botón de la tarjeta para ir directo a esa función.",
                    ),
                ),
        ),
        PageHelp(
            page = Destination.ABOUT,
            summary =
                BilingualText(
                    "Check your Alarmoment version, read how your information is handled and find support.",
                    "Consulta tu versión de Alarmoment, revisa cómo se cuida tu información y encuentra soporte.",
                ),
            features =
                listOf(
                    HelpFeature(
                        Artwork.LOCK,
                        BilingualText(
                            "Read the Privacy policy, Group terms and bundled font licenses offline anytime.",
                            "Lee la Política de privacidad, las Condiciones de los grupos y las licencias sin internet.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.PEOPLE,
                        BilingualText(
                            "Copy the support email address in one tap to report a problem or ask a question.",
                            "Copia el correo de soporte con un toque para avisar de un problema o hacer una pregunta.",
                        ),
                    ),
                    HelpFeature(
                        Artwork.CLOCK,
                        BilingualText(
                            "Check the app version and remember that only Scheduled means Android accepted an alarm.",
                            "Revisa la versión de la app y recuerda que solo Programada indica que Android aceptó la alarma.",
                        ),
                    ),
                ),
            examples =
                listOf(
                    HelpExample(
                        BilingualText("Ask support for help", "Escribir a soporte"),
                        BilingualText(
                            "Tap the copy button beside the email address, and mention your version number without sending passwords or private codes.",
                            "Toca el botón de copiar junto al correo y menciona tu versión sin enviar contraseñas ni códigos privados.",
                        ),
                    ),
                    HelpExample(
                        BilingualText("Delete a group account", "Eliminar una cuenta de grupos"),
                        BilingualText(
                            "Open Groups → Account to remove your account; clearing app data on this phone doesn’t delete it.",
                            "Abre Grupos → Cuenta para borrar tu cuenta; limpiar los datos en este teléfono no la elimina.",
                        ),
                    ),
                ),
            tipKeys = emptyList(),
            extraTips =
                listOf(
                    HelpExtraTip(
                        BilingualText("No account needed for alarms", "Sin cuenta para tus alarmas"),
                        BilingualText(
                            "Personal alarms, calendar alarms and bubble reminders work without signing in.",
                            "Las alarmas personales, de calendario y las burbujas funcionan sin iniciar sesión.",
                        ),
                    ),
                    HelpExtraTip(
                        BilingualText("Keep private data private", "Cuida tus datos privados"),
                        BilingualText(
                            "Never email passwords, backup passphrases or private group codes when asking for help.",
                            "Nunca envíes contraseñas, claves de copia ni códigos privados al pedir ayuda.",
                        ),
                    ),
                ),
        ),
    )
        .associateBy { it.page }

internal fun pageHelp(page: Destination): PageHelp =
    checkNotNull(pageHelpCatalog[page]) { "Missing help content for $page" }
