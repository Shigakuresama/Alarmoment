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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull

/** The activity and the optional foreground service take turns with this one clock. */
class BubbleStore(private val app: Context) {
    private val saved = app.getSharedPreferences("gentle_reminders", Context.MODE_PRIVATE)
    private val migrated = saved.contains("frequency")
    val rule =
        MutableStateFlow(
            BubbleRule(
                text = saved.getString("text", "").orEmpty(),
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
            ),
        )
    val schedule =
        MutableStateFlow(
            BubbleHistory(
                if (migrated) saved.getLong("next", 0) else 0,
                saved.getLong("shown", 0),
            ),
        )
    val history
        get() = schedule.value

    val outside = MutableStateFlow(saved.getBoolean("outside", false))
    val running = MutableStateFlow(false)
    val countdown = MutableStateFlow(0)
    val notice = MutableStateFlow<String?>(null)
    var inBridge = false

    init {
        if (!migrated) {
            // The old daily counter and future slot cannot suppress the upgraded schedule.
            saved.edit {
                putString("frequency", rule.value.frequency.name)
                remove("limit")
                remove("count")
                remove("day")
                remove("next")
            }
        }
    }

    fun update(next: BubbleRule) {
        if (next.enabled && !next.valid) return
        val clean = next.copy(text = next.text.trim())
        val old = rule.value
        val keepTime =
            old.enabled &&
                clean.enabled &&
                old.from == clean.from &&
                old.until == clean.until &&
                old.frequency == clean.frequency &&
                old.every == clean.every &&
                old.minimum == clean.minimum &&
                old.maximum == clean.maximum
        val timing = if (keepTime) history else BubbleHistory(shown = history.shown)
        val planned =
            BubblePolicy.evaluate(clean, timing, System.currentTimeMillis(), false).history
        saved.edit {
            putString("text", clean.text)
            putInt("from", clean.from)
            putInt("until", clean.until)
            putInt("font", clean.font.ordinal)
            putInt("alpha", clean.opacity)
            putInt("direction", clean.direction.ordinal)
            putString("frequency", clean.frequency.name)
            putInt("every", clean.every)
            putInt("minimum", clean.minimum)
            putInt("maximum", clean.maximum)
            putBoolean("enabled", clean.enabled)
            putLong("next", planned.next)
            putLong("shown", planned.shown)
        }
        notice.value = null
        schedule.value = planned
        rule.value = clean
        syncService()
    }

    fun record(h: BubbleHistory) {
        if (h == history) return
        schedule.value = h
        saved.edit {
            putLong("next", h.next)
            putLong("shown", h.shown)
        }
    }

    fun tick(eligible: Boolean, now: Long = System.currentTimeMillis()): Boolean {
        val next = BubblePolicy.evaluate(rule.value, history, now, eligible)
        record(next.history)
        return next.show
    }

    // A new schedule may be due sooner than a timer already sleeping on the previous one.
    // Recheck the wall clock periodically as well, including after a time zone change.
    suspend fun waitIfEarly(now: Long, maxWait: Long): Boolean {
        if (history.next <= now) return false
        tick(eligible = false, now)
        val current = history
        if (current.next <= now) return false
        withTimeoutOrNull(minOf(current.next - now, maxWait)) {
            schedule.first { it != current }
        }
        return true
    }

    fun setOutside(on: Boolean) {
        if (on && !BubbleAccess.ready(app)) return
        saved.edit { putBoolean("outside", on) }
        outside.value = on
        notice.value = null
        syncService()
    }

    fun syncService() {
        if (!BuildConfig.EXTERNAL_BUBBLES) return
        if (
            !outside.value || !rule.value.enabled || !rule.value.valid || !BubbleAccess.ready(app)
        ) {
            if (running.value)
                app.stopService(android.content.Intent(app, BubbleOverlayService::class.java))
            return
        }
        if (!running.value && inBridge) BubbleAccess.start(app, this)
    }
}

internal fun Context.canDisplayBubble(barsVisible: Boolean = true, typing: Boolean = false) =
    BubbleScreen(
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
    val rule by store.rule.collectAsStateWithLifecycle()
    var current by remember { mutableStateOf<BubbleRule?>(null) }
    LaunchedEffect(rule) {
        if (!rule.enabled || !rule.valid) return@LaunchedEffect
        a.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                while (isActive) {
                    val now = System.currentTimeMillis()
                    if (current == null && store.waitIfEarly(now, 15000L)) continue
                    val eligible = safeForCue(a, v)
                    if (!eligible) current = null
                    if (current == null && store.tick(eligible, now)) current = rule
                    delay(if (current == null) 500 else 200)
                }
            } finally {
                current = null
            }
        }
    }
    current?.let { message ->
        DriftingBubble(
            message,
            sample = false,
            pause = {
                store.update(rule.copy(enabled = false))
                current = null
            },
            done = { current = null },
        )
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
private fun DriftingBubble(rule: BubbleRule, sample: Boolean, pause: () -> Unit, done: () -> Unit) {
    val motion = remember(rule) { rule.direction.pick(!ValueAnimator.areAnimatorsEnabled()) }
    val progress = remember(rule) { Animatable(0f) }
    val finish by rememberUpdatedState(done)
    LaunchedEffect(rule) {
        if (motion == BubbleDirection.STILL) delay(9000)
        else {
            progress.animateTo(1f, tween(9000, easing = LinearEasing))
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
            color = Ink.copy(alpha = rule.opacity / 100f),
            contentColor = Color.White,
            shape = RoundedCornerShape(27.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = .36f)),
            modifier =
                Modifier.widthIn(max = 350.dp).graphicsLayer {
                    val position =
                        when {
                            motion == BubbleDirection.STILL -> 0f
                            sample && progress.value > .82f -> (1f - progress.value) / .36f
                            sample -> progress.value / .82f - .5f
                            else -> progress.value - .5f
                        }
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
                Text(
                    rule.text,
                    Modifier.weight(1f, fill = false).semantics {
                        liveRegion = LiveRegionMode.Polite
                    },
                    fontFamily = rule.font.family(),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    style =
                        type.bodyLarge.copy(
                            shadow =
                                androidx.compose.ui.graphics.Shadow(Color.Black, blurRadius = 5f),
                        ),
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
