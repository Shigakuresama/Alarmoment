package app.bridgealarm

import android.Manifest
import android.app.*
import android.content.*
import android.os.*
import android.provider.Settings
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    val bubbles get() = (application as BridgeApp).bubbles
    var bubbleOpens by mutableIntStateOf(0)
        private set
    var tick by mutableIntStateOf(0)
    var groupOpens by mutableIntStateOf(0)
        private set

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == GroupNotices.OPEN) groupOpens++
        if (intent.action == BubbleAccess.OPEN) bubbleOpens++
    }

    var powerRevision by mutableIntStateOf(0)
        private set

    var wallTime by mutableLongStateOf(System.currentTimeMillis())
        private set

    private val changes by lazy { VisibleCalendarChanges(applicationContext) }
    private val billing = lazy { runCatching { PlayStore(this) }.getOrNull() }
    val store
        get() = billing.value

    override fun onDestroy() {
        if (billing.isInitialized()) store?.close()
        super.onDestroy()
    }

    private val permission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            tick++
            changes.attach()
            engine().refresh(askAdapter = true)
        }

    fun ask(p: String) {
        val key = "requested:$p"
        if (engine().prefs.getBoolean(key, false) && !shouldShowRequestPermissionRationale(p))
            settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        else {
            engine().prefs.edit { putBoolean(key, true) }
            permission.launch(p)
        }
    }

    fun settings(action: String) {
        val uri = "package:$packageName".toUri()
        runCatching {
            startActivity(
                Intent(
                    action,
                    if (
                        action == Settings.ACTION_SYNC_SETTINGS ||
                            action == Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS ||
                            action == Settings.ACTION_SOUND_SETTINGS ||
                            action == Settings.ACTION_DATE_SETTINGS
                    )
                        null
                    else uri,
                ),
            )
        }
            .onFailure { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri)) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Notices.channels(this)
        if (intent.action == GroupNotices.OPEN && savedInstanceState == null) groupOpens++
        if (intent.action == BubbleAccess.OPEN && savedInstanceState == null) bubbleOpens++
        setContent { BridgeTheme { Box(Modifier.fillMaxSize()) { App(this@MainActivity) } } }
    }

    private val deviceChanges =
        object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context, intent: Intent) {
                if (intent.action == PowerManager.ACTION_POWER_SAVE_MODE_CHANGED) {
                    powerRevision++
                    if (!getSystemService(PowerManager::class.java).isPowerSaveMode)
                        changes.checkIfStale(System.currentTimeMillis())
                    return
                }
                wallTime = System.currentTimeMillis()
                if (intent.action == Intent.ACTION_TIME_TICK) {
                    changes.checkIfStale(wallTime)
                    return
                }
                tick++
            }
        }

    override fun onStart() {
        super.onStart()
        androidx.core.content.ContextCompat.registerReceiver(
            this,
            deviceChanges,
            android.content.IntentFilter().apply {
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_DATE_CHANGED)
                addAction(Intent.ACTION_TIME_TICK)
                addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            },
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onStop() {
        changes.detach()
        unregisterReceiver(deviceChanges)
        super.onStop()
    }

    override fun onPause() {
        bubbles.inBridge = false
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        bubbles.inBridge = true
        // Never replay a cue that fell due while Bridge was in the background.
        bubbles.tick(eligible = false)
        bubbles.syncService()
        BridgeLanguage.refresh(this)
        wallTime = System.currentTimeMillis()
        tick++
        changes.attach()
        engine().refresh(askAdapter = true)
    }
}

@Composable
fun App(a: MainActivity) {
    val e = a.engine()
    val view by e.data.collectAsStateWithLifecycle()
    var showRepeats by rememberSaveable { mutableStateOf(false) }
    var agenda by rememberSaveable { mutableStateOf(false) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    val sharing by a.groups().state.collectAsStateWithLifecycle()
    LaunchedEffect(a.bubbleOpens) { if (a.bubbleOpens > 0) page = 4 }
    LaunchedEffect(a.groupOpens) { if (a.groupOpens > 0) page = 2 }
    WhileVisible(a, page == 2)
    var practice by rememberSaveable { mutableStateOf<Task?>(null) }
    var rehearsal by rememberSaveable { mutableStateOf<String?>(null) }
    var showAdd by rememberSaveable { mutableStateOf(false) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    // A fold moves the calendar card to another column or off screen. The event
    // browser belongs to the destination, not to a transient lazy-list item.
    var eventSource by rememberSaveable { mutableStateOf<String?>(null) }
    val tasks =
        listOf(
            tr("Alarms", "Alarmas"),
            tr("Calendars", "Calendarios"),
            tr("Groups", "Grupos"),
            tr("Practice", "Retos"),
            tr("Settings", "Ajustes"),
        )
    val icons =
        listOf(
            Icons.Outlined.Alarm,
            Icons.Outlined.DateRange,
            Icons.Outlined.Group,
            Icons.Outlined.Extension,
            Icons.Outlined.Settings,
        )
    val snackbar = remember { SnackbarHostState() }
    var success by remember { mutableIntStateOf(0) }
    LaunchedEffect(success) {
        if (success > 0) snackbar.showSnackbar(tr("Challenge solved", "Reto superado"))
    }
    if (view.ringing.isNotEmpty()) {
        LaunchedEffect(Unit) {
            rehearsal = null
            practice = null
            a.startActivity(Intent(a, RingActivity::class.java))
        }
        Box(Modifier.fillMaxSize().background(Ink), Alignment.Center) {
            Button({ a.startActivity(Intent(a, RingActivity::class.java)) }) {
                Text(tr("Open challenge", "Abrir reto"))
            }
        }
        return
    }
    val resumed = a.tick
    LaunchedEffect(resumed, view.ready) {
        if (BuildConfig.PLAY_KEY.isNotBlank() && view.ready && view.ringing.isEmpty())
            a.store?.restore()
    }
    // The selected alarm can change position or be cancelled during practice.
    // Resolve the saved row again without scheduling, silencing or solving it.
    if (view.ready)
        rehearsal?.let { id ->
            val saved = view.alarms.firstOrNull { it.id == id && it.active }
            if (saved == null) LaunchedEffect(id) { rehearsal = null }
            else
                key(saved.id, saved.start, saved.challenge(), saved.phrase) {
                    ChallengePreview(a, saved.phrase, saved.challenge()) { rehearsal = null }
                }
        }
    val testing = practice
    if (testing != null) {
        BackHandler { practice = null }
        Challenge(
            testing,
            e.phrase,
            a.time(System.currentTimeMillis()),
            exit = { practice = null },
        ) {
            practice = null
            success++
        }
        return
    }
    BackHandler(page != 0) { page = 0 }
    val device = remember(a, a.tick, a.powerRevision) { a.readDeviceStatus() }
    val browse: (String) -> Unit = { eventSource = it }
    if (view.ready && view.calendarReady) {
        eventSource?.let { id ->
            val source = view.sources.find { it.id == id }
            val calendar = view.choices.find { it.id == id }
            if (device.calendar && source != null && calendar != null) {
                EventsSheet(a, view, calendar, source, device.background) { eventSource = null }
            } else {
                LaunchedEffect(id) { eventSource = null }
            }
        }
    }
    if (showAdd && view.ready) {
        val edit =
            view.alarms.find {
                it.id == editId && it.manual && (it.active || it.state == State.PAUSED)
            }
        if (editId == null || edit != null) {
            ManualDialog(a, edit) {
                showAdd = false
                editId = null
            }
        } else
            LaunchedEffect(editId) {
                showAdd = false
                editId = null
            }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val large = maxWidth >= 720.dp
        val compact = maxWidth < 370.dp || LocalDensity.current.fontScale > 1.2f
        Scaffold(
            containerColor = colors.background,
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (!large)
                    NavigationBar(containerColor = colors.surface) {
                        tasks.forEachIndexed { index, label ->
                            NavigationBarItem(
                                index == page,
                                { page = index },
                                icon = {
                                    val count = sharing.view?.pending() ?: 0
                                    if (index == 2 && count > 0)
                                        BadgedBox(
                                            badge = {
                                                androidx.compose.material3.Badge {
                                                    Text(count.toString())
                                                }
                                            },
                                        ) {
                                            Icon(icons[index], if (compact) label else null)
                                        }
                                    else Icon(icons[index], if (compact) label else null)
                                },
                                label = if (compact) null else ({ Text(label, fontSize = 11.sp) }),
                                colors =
                                    NavigationBarItemDefaults.colors(
                                        indicatorColor = colors.secondaryContainer,
                                        selectedIconColor = colors.onSecondaryContainer,
                                    ),
                            )
                        }
                    }
            },
        ) { insets ->
            Row(Modifier.padding(insets).fillMaxSize()) {
                if (large)
                    NavigationRail(containerColor = colors.background) {
                        Spacer(Modifier.height(32.dp))
                        tasks.forEachIndexed { index, label ->
                            NavigationRailItem(
                                index == page,
                                { page = index },
                                icon = { Icon(icons[index], null) },
                                label = { Text(label) },
                            )
                        }
                    }
                AnimatedContent(
                    page,
                    Modifier.weight(1f),
                    label = "Destination",
                    transitionSpec = {
                        (fadeIn(androidx.compose.animation.core.tween(160)) +
                            slideInVertically(androidx.compose.animation.core.tween(205)) {
                                it / 45
                            }) togetherWith fadeOut(androidx.compose.animation.core.tween(110))
                    },
                ) { p ->
                    if (p == 2) GroupPage(a, view, device)
                    else {
                        val list = rememberLazyListState()
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                            LazyColumn(
                                Modifier.widthIn(max = if (large && p == 0) 1020.dp else 620.dp)
                                    .fillMaxSize(),
                                state = list,
                                contentPadding =
                                    PaddingValues(horizontal = 20.dp, vertical = 18.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                when (p) {
                                    0 ->
                                        home(
                                            a,
                                            view,
                                            large,
                                            device,
                                            {
                                                showAdd = true
                                                editId = it?.id
                                            },
                                            { page = 1 },
                                            { page = 3 },
                                            browse,
                                            { rehearsal = it },
                                            showRepeats,
                                            { showRepeats = !showRepeats },
                                        )
                                    1 -> calendars(a, view, device, browse, agenda) { agenda = it }
                                    3 -> challenges(a) { practice = it }
                                    4 -> preferences(a, view, device) { page = 1 }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (!showAdd && rehearsal == null && eventSource == null) BubbleHost(a)
}

@Composable
fun Requirements(a: MainActivity, device: DeviceStatus) {
    val missingCalendar = !device.calendar
    val missingNotify = !device.notifications
    val missingExact = !device.exact
    val missingFull = !device.full
    val next =
        when {
            missingNotify -> tr("Allow notifications", "Permitir notificaciones")
            device.disabledChannel -> tr("Enable alarm alerts", "Activar avisos de alarma")
            missingExact -> tr("Allow exact alarms", "Permitir alarmas exactas")
            missingFull -> tr("Allow full-screen alarms", "Permitir pantalla completa")
            missingCalendar -> tr("Allow calendar access", "Permitir acceso al calendario")
            else -> return
        }
    Panel {
        Info(
            Icons.Outlined.Tune,
            tr("Finish setup", "Completar ajustes"),
            when {
                missingNotify ->
                    tr(
                        "See confirmations and open the ringing alarm.",
                        "Recibe avisos y abre la alarma.",
                    )
                device.disabledChannel ->
                    tr(
                        "Set alarm alerts to high priority.",
                        "Selecciona prioridad alta para las alarmas.",
                    )
                missingExact ->
                    tr("Let Android ring at the exact minute.", "Permite sonar a la hora exacta.")
                missingFull ->
                    tr(
                        "Show the challenge over your lock screen.",
                        "Muestra el reto en la pantalla bloqueada.",
                    )
                else ->
                    tr(
                        "Read Google Calendar events on this phone. Your events stay unchanged.",
                        "Lee eventos de Google en este teléfono sin modificarlos.",
                    )
            },
            true,
        )
        Action(next) {
            when {
                missingNotify && Build.VERSION.SDK_INT >= 33 ->
                    a.ask(Manifest.permission.POST_NOTIFICATIONS)
                missingNotify -> a.settings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                device.disabledChannel -> a.openAlarmChannel()
                missingExact && Build.VERSION.SDK_INT >= 31 ->
                    a.settings(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                missingFull && Build.VERSION.SDK_INT >= 34 ->
                    a.settings(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
                missingCalendar -> a.ask(Manifest.permission.READ_CALENDAR)
            }
        }
    }
}
