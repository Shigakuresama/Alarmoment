package app.bridgealarm

import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.content.Context
import android.media.AudioManager
import android.os.PowerManager
import android.view.View
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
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
import kotlinx.coroutines.isActive

class BubbleStore(context: Context) {
    private val saved = context.getSharedPreferences("gentle_reminders", Context.MODE_PRIVATE)
    val rule =
        MutableStateFlow(
            BubbleRule(
                saved.getString("text", "").orEmpty(),
                saved.getInt("from", 540),
                saved.getInt("until", 1080),
                BubbleFont.entries.getOrElse(saved.getInt("font", 0)) { BubbleFont.SYSTEM },
                saved.getInt("alpha", 85),
                BubbleDirection.entries.getOrElse(saved.getInt("direction", 0)) {
                    BubbleDirection.MIX
                },
                saved.getInt("limit", 3),
                saved.getBoolean("enabled", false),
            ),
        )
    val preview = MutableStateFlow<BubbleRule?>(null)
    var history =
        BubbleHistory(
            saved.getLong("day", 0),
            saved.getInt("count", 0),
            saved.getLong("next", 0),
            saved.getLong("shown", 0),
        )
        private set

    fun update(next: BubbleRule) {
        if (next.enabled && !next.valid) return
        saved.edit {
            putString("text", next.text.trim())
            putInt("from", next.from)
            putInt("until", next.until)
            putInt("font", next.font.ordinal)
            putInt("alpha", next.opacity)
            putInt("direction", next.direction.ordinal)
            putInt("limit", next.limit)
            putBoolean("enabled", next.enabled)
        }
        record(history.copy(next = 0))
        rule.value = next.copy(text = next.text.trim())
    }

    fun record(h: BubbleHistory) {
        if (h == history) return
        history = h
        saved.edit {
            putLong("day", h.day)
            putInt("count", h.count)
            putLong("next", h.next)
            putLong("shown", h.shown)
        }
    }
}

private fun safeForCue(a: MainActivity, v: View): Boolean {
    val bars = ViewCompat.getRootWindowInsets(v) ?: return false
    return a.hasWindowFocus() &&
        v.isShown &&
        !a.isInMultiWindowMode &&
        !a.isInPictureInPictureMode &&
        a.getSystemService(PowerManager::class.java).isInteractive &&
        !a.getSystemService(KeyguardManager::class.java).isKeyguardLocked &&
        a.getSystemService(AudioManager::class.java).mode == AudioManager.MODE_NORMAL &&
        bars.isVisible(WindowInsetsCompat.Type.statusBars()) &&
        bars.isVisible(WindowInsetsCompat.Type.navigationBars()) &&
        !bars.isVisible(WindowInsetsCompat.Type.ime()) &&
        a.engine().data.value.ringing.isEmpty()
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
    val preview by store.preview.collectAsStateWithLifecycle()
    var current by remember { mutableStateOf<BubbleRule?>(null) }
    LaunchedEffect(rule, preview) {
        a.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                if (preview != null) {
                    var retries = 12
                    while (!safeForCue(a, v) && retries-- > 0) delay(200)
                    if (safeForCue(a, v)) current = preview else store.preview.value = null
                }
                while (isActive && (rule.enabled || preview != null)) {
                    val ok = safeForCue(a, v)
                    if (!ok) {
                        current = null
                        store.preview.value = null
                    }
                    if (preview == null && current == null) {
                        val next =
                            BubblePolicy.evaluate(
                                rule,
                                store.history,
                                System.currentTimeMillis(),
                                ok,
                            )
                        store.record(next.history)
                        if (next.show) current = rule
                    }
                    delay(if (current == null) 1500 else 250)
                }
            } finally {
                current = null
                if (preview != null && !a.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                    store.preview.value = null
            }
        }
    }
    DisposableEffect(store) { onDispose { store.preview.value = null } }
    current?.let { message ->
        DriftingBubble(
            message,
            preview != null,
            pause = {
                store.update(rule.copy(enabled = false))
                current = null
                store.preview.value = null
            },
            done = {
                current = null
                store.preview.value = null
            },
        )
    }
}

@Composable
private fun DriftingBubble(rule: BubbleRule, sample: Boolean, pause: () -> Unit, done: () -> Unit) {
    val motion = remember(rule) { rule.direction.pick(!ValueAnimator.areAnimatorsEnabled()) }
    val progress = remember(rule) { Animatable(0f) }
    val finish by rememberUpdatedState(done)
    LaunchedEffect(rule) {
        if (motion == BubbleDirection.STILL) delay(9000)
        else progress.animateTo(1f, tween(10000, easing = LinearEasing))
        finish()
    }
    BoxWithConstraints(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp, vertical = 84.dp),
        contentAlignment = Alignment.Center,
    ) {
        val h = with(LocalDensity.current) { maxHeight.toPx() }
        val w = with(LocalDensity.current) { maxWidth.toPx() }
        Surface(
            color = Ink.copy(alpha = rule.opacity / 100f),
            contentColor = Color.White,
            shape = RoundedCornerShape(27.dp),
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
                    if (motion != BubbleDirection.STILL)
                        alpha = minOf(1f, (.5f - kotlin.math.abs(position)) * 16f)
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
