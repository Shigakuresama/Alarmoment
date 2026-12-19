package app.bridgealarm

import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.content.Context
import android.media.AudioManager
import android.os.PowerManager
import android.view.View
import androidx.compose.animation.core.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull

/** The activity and the optional foreground service take turns with this one clock. */
class BubbleStore(private val app: Context) {
    private val saved = app.getSharedPreferences("gentle_reminders", Context.MODE_PRIVATE)
    private val archive = "reminders.v2"

    private fun load(): List<BubbleEntry> {
        saved.getString(archive, null)?.let { value ->
            return runCatching { BubbleCodec.read(value) }.getOrDefault(emptyList())
        }
        val legacy =
            BubbleRule(
                text = saved.getString("text", "").orEmpty().trim(),
                from = saved.getInt("from", 540),
                until = saved.getInt("until", 1080),
                font = BubbleFont.entries.getOrElse(saved.getInt("font", 0)) { BubbleFont.SYSTEM },
                opacity = saved.getInt("alpha", 85),
                direction =
                    BubbleDirection.entries.getOrElse(saved.getInt("direction", 0)) {
                        BubbleDirection.MIX
                    },
                frequency =
                    if (saved.getString("frequency", null) == "FIXED") BubbleFrequency.FIXED
                    else BubbleFrequency.RANDOM,
                every = saved.getInt("every", 30),
                minimum = saved.getInt("minimum", 30),
                maximum = saved.getInt("maximum", 60),
                enabled = saved.getBoolean("enabled", false),
            )
        if (!legacy.valid) return emptyList()
        val next = if (saved.contains("frequency")) saved.getLong("next", 0) else 0L
        val entry = BubbleEntry("beta10", legacy, BubbleHistory(next, saved.getLong("shown", 0)))
        val items = listOf(entry)
        saved.edit {
            putString(archive, BubbleCodec.write(items))
            for (old in
                listOf(
                    "text",
                    "from",
                    "until",
                    "font",
                    "alpha",
                    "direction",
                    "frequency",
                    "every",
                    "minimum",
                    "maximum",
                    "enabled",
                    "shown",
                    "next",
                    "limit",
                    "count",
                    "day",
                )) remove(old)
        }
        return items
    }

    private val entries = MutableStateFlow(load())
    internal val reminders = entries.asStateFlow()
    internal val firstActive
        get() = entries.value.firstOrNull { it.active }

    internal fun current(id: String) = entries.value.find { it.id == id }

    internal fun unchanged(item: BubbleEntry) = current(item.id)?.rule == item.rule

    val outside = MutableStateFlow(saved.getBoolean("outside", false))
    /** Games, videos and other views that hide the system bars pause bubbles unless allowed. */
    val pauseFullScreen = MutableStateFlow(saved.getBoolean("pauseFullScreen", true))
    private val todayKey = "shown.today"
    private val today = MutableStateFlow(BubbleDay.read(saved.getString(todayKey, null)))
    internal val shownToday = today.asStateFlow()
    private val pinKey = "dots.v1"
    private val pins =
        MutableStateFlow(
            BubblePins.read(saved.getString(pinKey, null)).filterKeys { id ->
                entries.value.any { it.id == id }
            },
        )
    /** Persistent bubbles on screen, with a dragged position when the person moved one. */
    internal val pinned = pins.asStateFlow()
    private val pausedKey = "paused.v1"
    private val pausedIds =
        MutableStateFlow(
            saved.getStringSet(pausedKey, null).orEmpty().filterTo(hashSetOf()) { id ->
                entries.value.any { it.id == id }
            }.toSet(),
        )
    /** Reminders that Pause reminders turned off, so the Quick Settings tile can resume them. */
    internal val paused = pausedIds.asStateFlow()
    val running = MutableStateFlow(false)
    val countdown = MutableStateFlow(0)
    val notice = MutableStateFlow<String?>(null)
    var inBridge = false

    private fun replace(next: List<BubbleEntry>) {
        if (next == entries.value) return
        saved.edit { putString(archive, BubbleCodec.write(next)) }
        entries.value = next
    }

    private fun savePaused(next: Set<String>) {
        if (next == pausedIds.value) return
        saved.edit { putStringSet(pausedKey, next) }
        pausedIds.value = next
    }

    private fun savePins(next: Map<String, DotSpot?>) {
        if (next == pins.value) return
        saved.edit { putString(pinKey, BubblePins.write(next)) }
        pins.value = next
    }

    @Synchronized
    internal fun pin(id: String) {
        // A bubble finishing just after bubbles were turned off must not leave a circle behind.
        if (!outside.value) return
        if (current(id)?.let { it.active && it.rule.persistent } != true) return
        if (id !in pins.value) savePins(pins.value + (id to null))
    }

    @Synchronized
    internal fun unpin(id: String) = savePins(pins.value - id)

    @Synchronized
    internal fun moved(id: String, spot: DotSpot) {
        if (id in pins.value) savePins(pins.value + (id to spot))
    }

    @Synchronized
    fun update(id: String, next: BubbleRule) {
        if (id.isBlank() || !next.valid) return
        val existing = current(id)
        when {
            !next.enabled || !next.persistent -> savePins(pins.value - id)
            // A new position replaces where the person dragged the old one.
            existing != null && existing.rule.dock != next.dock && id in pins.value ->
                savePins(pins.value + (id to null))
        }
        val value = (existing ?: BubbleEntry(id, next)).updated(next, System.currentTimeMillis())
        replace(
            if (existing == null) entries.value + value
            else entries.value.map { if (it.id == id) value else it },
        )
        // Turning a reminder back on is the person's own choice; the tile no longer owns it.
        if (next.enabled) savePaused(pausedIds.value - id)
        notice.value = null
        syncService()
        AlarmWidget.refresh(app)
    }

    @Synchronized
    fun delete(id: String) {
        replace(entries.value.filterNot { it.id == id })
        savePins(pins.value - id)
        savePaused(pausedIds.value - id)
        val next = today.value.without(id)
        if (next != today.value) {
            saved.edit { putString(todayKey, next.write()) }
            today.value = next
        }
        syncService()
        AlarmWidget.refresh(app)
    }

    @Synchronized
    internal fun restorePaused(incoming: List<BubbleEntry>): Int {
        val known = entries.value.mapTo(hashSetOf()) { archiveId(it.id) }
        val added = incoming.filter {
            it.rule.valid && !it.rule.enabled && known.add(archiveId(it.id))
        }
        if (added.isNotEmpty()) {
            replace(entries.value + added)
            AlarmWidget.refresh(app)
        }
        return added.size
    }

    /**
     * The one pause used by the notification's Pause reminders and the Quick Settings tile. It
     * remembers which reminders it turned off so the tile can bring back exactly those.
     */
    @Synchronized
    fun pauseAll() {
        savePins(emptyMap())
        savePaused(pausedIds.value + entries.value.filter { it.active }.map { it.id })
        replace(
            entries.value.map {
                it.copy(
                    rule = it.rule.copy(enabled = false),
                    history = BubbleHistory(shown = it.history.shown),
                )
            },
        )
        syncService()
        AlarmWidget.refresh(app)
    }

    /**
     * Turns back on only the reminders the last pause turned off, through the same update as the
     * reminder's own switch. Returns false when there was nothing to resume.
     */
    @Synchronized
    internal fun resumePaused(): Boolean {
        val targets =
            entries.value.filter { it.id in pausedIds.value && !it.rule.enabled && it.rule.valid }
        savePaused(emptySet())
        targets.forEach { update(it.id, it.rule.copy(enabled = true)) }
        return targets.isNotEmpty()
    }

    @Synchronized
    internal fun record(id: String, history: BubbleHistory) {
        replace(entries.value.map { if (it.id == id) it.copy(history = history) else it })
    }

    @Synchronized
    internal fun tick(eligible: Boolean, now: Long = System.currentTimeMillis()): BubbleEntry? {
        val result = scheduleBubbles(entries.value, now, eligible)
        replace(result.entries)
        return result.show
    }

    suspend fun waitIfEarly(now: Long, maxWait: Long): Boolean {
        val previous = entries.value
        // A reserved slot needs a real foreground check at the original time.
        if (previous.any { it.active && it.history.checkAt <= now }) return false
        tick(eligible = false, now)
        val current = entries.value
        val next = current.filter { it.active }.minOfOrNull { it.history.checkAt } ?: return false
        if (next <= now) return false
        withTimeoutOrNull(minOf(next - now, maxWait)) { entries.first { it != current } }
        return true
    }

    fun setPauseFullScreen(on: Boolean) {
        saved.edit { putBoolean("pauseFullScreen", on) }
        pauseFullScreen.value = on
    }

    /** Counts a bubble the person could actually see. Tests and previews never count. */
    @Synchronized
    internal fun counted(id: String, now: Long = System.currentTimeMillis()) {
        val next = today.value.plus(id, now)
        saved.edit { putString(todayKey, next.write()) }
        today.value = next
        AlarmWidget.refresh(app)
    }

    @Synchronized
    fun setOutside(on: Boolean) {
        if (on && !BubbleAccess.ready(app)) return
        // Turning phone-screen bubbles off also clears the circles they left.
        if (!on) savePins(emptyMap())
        saved.edit { putBoolean("outside", on) }
        outside.value = on
        notice.value = null
        syncService()
    }

    fun syncService() {
        if (!outside.value || firstActive == null || !BubbleAccess.ready(app)) {
            if (running.value)
                app.stopService(android.content.Intent(app, BubbleOverlayService::class.java))
            return
        }
        if (!running.value && inBridge) BubbleAccess.start(app, this)
    }
}

internal fun Context.canDisplayBubble(barsVisible: Boolean = true, typing: Boolean = false) =
    BubbleScreen(
            pauseFullScreen =
                (applicationContext as BridgeApp).bubbles.pauseFullScreen.value,
            interactive = getSystemService(PowerManager::class.java).isInteractive,
            unlocked =
                unlocked() && !getSystemService(KeyguardManager::class.java).isKeyguardLocked,
            inCall = getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL,
            ringing = engine().data.value.ringing.isNotEmpty(),
            barsVisible = barsVisible,
            typing = typing,
        )
        .safe

private fun safeForCue(a: MainActivity, v: View): Boolean {
    val bars = ViewCompat.getRootWindowInsets(v) ?: return false
    return a.hasWindowFocus() &&
        v.isShown &&
        !a.isInMultiWindowMode &&
        !a.isInPictureInPictureMode &&
        a.canDisplayBubble(
            barsVisible =
                bars.isVisible(WindowInsetsCompat.Type.statusBars()) &&
                    bars.isVisible(WindowInsetsCompat.Type.navigationBars()),
            typing = bars.isVisible(WindowInsetsCompat.Type.ime()),
        )
}

internal fun BubbleFont.family() =
    when (this) {
        BubbleFont.SYSTEM -> FontFamily.SansSerif
        BubbleFont.BOOK -> FontFamily.Serif
        BubbleFont.MONO -> FontFamily.Monospace
    }

@Composable
internal fun BubbleHost(a: MainActivity) {
    val v = LocalView.current
    val store = a.bubbles
    val entries by store.reminders.collectAsStateWithLifecycle()
    var current by remember { mutableStateOf<BubbleEntry?>(null) }
    val active = entries.any { it.active }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        a.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                while (isActive) {
                    val now = System.currentTimeMillis()
                    if (current == null && store.waitIfEarly(now, 15000L)) continue
                    // Android 11+ shows bubbles on the phone screen, never inside Alarmoment.
                    // Older phones cannot draw them over other apps and keep the in-app bubble.
                    val eligible = !BubbleAccess.supported && safeForCue(a, v)
                    if (!eligible || current?.let { !store.unchanged(it) } == true) current = null
                    if (current == null) current = store.tick(eligible, now)
                    delay(if (current == null) 500 else 200)
                }
            } finally {
                current = null
            }
        }
    }
    current?.let { message ->
        key(message.id) {
            // Count once the bubble has drawn its first frame, on the day it appeared.
            LaunchedEffect(Unit) {
                withFrameNanos {}
                store.counted(message.id)
            }
            DriftingBubble(
                message.rule,
                sample = false,
                pause = {
                    if (store.unchanged(message))
                        store.update(message.id, message.rule.copy(enabled = false))
                    current = null
                },
                done = { current = null },
            )
        }
    }
}

/** A test is explicit, runs in its own dialog and never consumes or reschedules a real cue. */
@Composable
internal fun BubblePreview(rule: BubbleRule, close: () -> Unit) {
    var run by remember { mutableIntStateOf(0) }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = close,
        properties =
            androidx.compose.ui.window.DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
    ) {
        MatchSystemBars()
        Column(
            Modifier.fillMaxSize()
                .background(colors.background)
                .safeDrawingPadding()
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    tr("Bubble preview", "Vista previa"),
                    style = type.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Hint(tr("Test only · Schedule unchanged", "Solo prueba · Sin cambiar el horario"))
            }
            Box(
                Modifier.weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(30.dp))
                    .background(
                        Brush.verticalGradient(
                            0f to Color(0xFF103E52),
                            .45f to Color(0xFF286166),
                            .74f to Ink,
                            1f to Ink,
                        ),
                    ),
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val stars = kotlin.random.Random(37)
                    repeat(52) {
                        val center =
                            Offset(
                                stars.nextFloat() * size.width,
                                stars.nextFloat() * size.height * .74f,
                            )
                        drawCircle(
                            Color.White.copy(alpha = .25f + stars.nextFloat() * .48f),
                            (.35f + stars.nextFloat() * .7f).dp.toPx(),
                            center,
                        )
                    }
                }
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                    Landscape(Modifier.fillMaxWidth())
                    Box(
                        Modifier.matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Ink,
                                    .15f to Color.Transparent,
                                    1f to Color.Transparent,
                                ),
                            ),
                    )
                }
                key(run) { DriftingBubble(rule, sample = true, pause = {}, done = close) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton({ run++ }, Modifier.weight(1f).heightIn(min = 50.dp)) {
                    Icon(Icons.Outlined.Replay, null, Modifier.size(19.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(tr("Replay", "Repetir"))
                }
                Button(close, Modifier.weight(1f).heightIn(min = 50.dp)) {
                    Text(tr("Done", "Listo"))
                }
            }
        }
    }
}

@Composable
internal fun DriftingBubble(
    rule: BubbleRule,
    sample: Boolean,
    pause: () -> Unit,
    done: () -> Unit,
) {
    val motion = remember(rule) { rule.direction.pick(!ValueAnimator.areAnimatorsEnabled()) }
    val progress = remember(rule) { Animatable(0f) }
    val finish by rememberUpdatedState(done)
    val phase = bubblePhase(rule, true)
    LaunchedEffect(rule) {
        if (motion == BubbleDirection.STILL) delay(rule.travelMillis.toLong())
        else {
            progress.animateTo(1f, tween(rule.travelMillis, easing = LinearEasing))
            if (!sample) delay(650)
        }
        if (!sample) finish()
    }
    BoxWithConstraints(
        if (sample) Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 22.dp)
        else
            Modifier.fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 12.dp, vertical = 84.dp),
        contentAlignment = Alignment.Center,
    ) {
        val h = with(LocalDensity.current) { maxHeight.toPx() }
        val w = with(LocalDensity.current) { maxWidth.toPx() }
        Surface(
            color = rule.surfaceTint(phase),
            contentColor = Color.White,
            shape = RoundedCornerShape(27.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = .36f)),
            modifier =
                Modifier.widthIn(max = 350.dp).graphicsLayer {
                    val position = progress.value - .5f
                    translationY =
                        when (motion) {
                            BubbleDirection.UP -> -position * (h - size.height).coerceAtLeast(0f)
                            BubbleDirection.DOWN -> position * (h - size.height).coerceAtLeast(0f)
                            else -> 0f
                        }
                    translationX =
                        when (motion) {
                            BubbleDirection.RIGHT -> position * maxOf(w - size.width, 0f)
                            BubbleDirection.LEFT -> -position * maxOf(w - size.width, 0f)
                            else -> 0f
                        }
                },
        ) {
            Row(
                Modifier.padding(start = 16.dp, end = 5.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BubbleText(
                    rule,
                    phase,
                    Modifier.weight(1f, fill = false).semantics {
                        liveRegion = LiveRegionMode.Polite
                    },
                )
                if (!sample)
                    IconButton(pause) {
                        Icon(Icons.Outlined.Pause, tr("Pause reminders", "Pausar recordatorios"))
                    }
                IconButton(done) {
                    Icon(Icons.Outlined.Close, tr("Dismiss reminder", "Ocultar recordatorio"))
                }
            }
        }
    }
}
