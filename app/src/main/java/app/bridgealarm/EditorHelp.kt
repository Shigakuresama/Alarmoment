package app.bridgealarm

internal val alarmEditorHelp =
    PageHelp(
        page = Destination.ALARMS,
        title = BilingualText("Personal alarm", "Alarma personal"),
        summary =
            BilingualText(
                "Choose the time, the days and what happens when it rings. Nothing changes until you tap Save.",
                "Elige la hora, los días y qué pasa cuando suena. Nada cambia hasta que tocas Guardar.",
            ),
        features =
            listOf(
                HelpFeature(
                    Artwork.REPEAT,
                    BilingualText(
                        "Ring once, on the days you pick or every hour, with a last date if you want one.",
                        "Suena una vez, los días que elijas o cada hora, con una fecha final si quieres.",
                    ),
                ),
                HelpFeature(
                    Artwork.HOURGLASS,
                    BilingualText(
                        "Ring early sounds before the time you set, so 8:00 AM can wake you at 7:45 AM.",
                        "Aviso previo suena antes de la hora elegida: una alarma de las 8:00 puede sonar a las 7:45.",
                    ),
                ),
                HelpFeature(
                    Artwork.DISMISS,
                    BilingualText(
                        "Simple dismiss stops with a long press. Pick Phrase, Math or another challenge if you tend to fall asleep again.",
                        "Apagado simple se detiene manteniendo pulsado. Elige Frase, Cálculo u otro reto si sueles volver a dormirte.",
                    ),
                ),
                HelpFeature(
                    Artwork.AI_PEN,
                    BilingualText(
                        "With Phrase, use your own words, take them from the name or, on premium accounts, let AI write a new one for each ring.",
                        "En Frase puedes escribir tu texto, tomarlo del nombre o, en cuentas premium, dejar que la IA escriba uno nuevo cada vez.",
                    ),
                ),
                HelpFeature(
                    Artwork.ROUTINE,
                    BilingualText(
                        "After the alarm runs once you turn it off: open an app or a website, say the time or turn on the flashlight.",
                        "Después de la alarma actúa cuando la apagas: abre una app o una web, dice la hora o prende la linterna.",
                    ),
                ),
                HelpFeature(
                    Artwork.PADLOCK,
                    BilingualText(
                        "Prevent last-minute edits stops you from changing or deleting the alarm shortly before it rings.",
                        "Impedir cambios de último minuto evita que la edites o la borres poco antes de sonar.",
                    ),
                ),
            ),
        examples =
            listOf(
                HelpExample(
                    BilingualText("Weekday mornings", "Mañanas entre semana"),
                    BilingualText(
                        "Choose 6:30 AM, Mon–Fri and Math. Tap the sound, pick Spotify and paste the link of your morning playlist.",
                        "Elige las 6:30, Lun–vie y Cálculo. Toca el sonido, elige Spotify y pega el enlace de tu playlist de la mañana.",
                    ),
                ),
                HelpExample(
                    BilingualText("Time to leave", "Hora de salir"),
                    BilingualText(
                        "Set the bus for 8:00 AM and Ring early to 15 minutes. The card shows both times.",
                        "Pon el autobús a las 8:00 y Aviso previo a 15 minutos. La tarjeta muestra las dos horas.",
                    ),
                ),
                HelpExample(
                    BilingualText("Every hour while you study", "Cada hora mientras estudias"),
                    BilingualText(
                        "Turn on Repeat hourly and choose how many times it rings. Quiet hours in Settings keep nights silent.",
                        "Activa Repetir por hora y elige cuántas veces suena. Las horas de silencio de Ajustes cuidan tu noche.",
                    ),
                ),
            ),
        tipKeys = listOf("challenges", "awake"),
        extraLessons = listOf(::manualLesson),
    )

internal val bubbleEditorHelp =
    PageHelp(
        page = Destination.BUBBLES,
        title = BilingualText("Bubble reminder", "Recordatorio flotante"),
        summary =
            BilingualText(
                "Write a short note, then choose how it looks, how it moves and how often it appears.",
                "Escribe una nota corta y elige cómo se ve, cómo se mueve y cada cuánto aparece.",
            ),
        features =
            listOf(
                HelpFeature(
                    Artwork.SHAPES,
                    BilingualText(
                        "Start from a ready-made look. Customize then changes its shape, color, size and letters.",
                        "Empieza con un estilo listo. Personalizar cambia después la forma, el color, el tamaño y la letra.",
                    ),
                ),
                HelpFeature(
                    Artwork.SUN,
                    BilingualText(
                        "Light up brightens the bubble, its text or both for a moment, every 0.4 to 10 seconds.",
                        "Iluminar aclara por un momento la burbuja, su texto o ambos, cada 0.4 a 10 segundos.",
                    ),
                ),
                HelpFeature(
                    Artwork.PLAY,
                    BilingualText(
                        "It can stay still or cross the screen in eight directions, diagonals included. Any direction picks one each time.",
                        "Puede quedarse quieta o cruzar la pantalla en ocho direcciones, también en diagonal. Cualquier dirección elige una cada vez.",
                    ),
                ),
                HelpFeature(
                    Artwork.CLOCK,
                    BilingualText(
                        "Choose a fixed or random wait between reminders and the hours when they may appear.",
                        "Elige una espera fija o aleatoria entre avisos y las horas en que pueden aparecer.",
                    ),
                ),
            ),
        examples =
            listOf(
                HelpExample(
                    BilingualText("Water at work", "Agua en el trabajo"),
                    BilingualText(
                        "Write “Drink water”, choose Fixed every 60 minutes and active hours from 9:00 AM to 6:00 PM.",
                        "Escribe «Toma agua», elige Fija cada 60 minutos y un horario de 9:00 a 18:00.",
                    ),
                ),
                HelpExample(
                    BilingualText("A nudge you can't miss", "Un aviso difícil de ignorar"),
                    BilingualText(
                        "Write “Sit up straight”, choose Light up · Both and an interval of 1 second.",
                        "Escribe «Endereza la espalda», elige Iluminar · Ambos y un intervalo de 1 segundo.",
                    ),
                ),
            ),
        tipKeys = listOf("bubble-styles", "persistent"),
        fallbackSteps =
            listOf(
                BilingualText(
                    "Write the reminder and pick a look. The sample at the top follows every change.",
                    "Escribe el aviso y elige un estilo. La muestra de arriba refleja cada cambio.",
                ),
                BilingualText(
                    "Tap Test to see it cross the screen. A test doesn't change the schedule.",
                    "Toca Probar para verlo cruzar la pantalla. La prueba no cambia el horario.",
                ),
                BilingualText(
                    "Choose the frequency and the active hours, then tap Save and enable.",
                    "Elige la frecuencia y el horario, y toca Guardar y activar.",
                ),
            ),
    )
