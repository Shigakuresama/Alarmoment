package app.bridgealarm

import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect

/**
 * Sleep, other apps and system dialogs must not keep a decorative animation running. A GIF someone
 * added is [chosen], so it also plays in Battery Saver and with Android's animations turned off.
 * Its own switch and the pause button still hold it.
 */
@Composable
internal fun sceneCanMove(chosen: Boolean = false): Boolean {
    val context = LocalContext.current
    val power = remember(context) { context.getSystemService(PowerManager::class.java) }
    var open by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(false) }
    LifecycleResumeEffect(context) {
        open = true
        fun refresh() {
            enabled = ValueAnimator.areAnimatorsEnabled() && !power.isPowerSaveMode
        }
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = refresh()
            }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        val stop =
            if (Build.VERSION.SDK_INT >= 33) watchScale(::refresh)
            else context.watchLegacyScale(::refresh)
        refresh()
        onPauseOrDispose {
            open = false
            enabled = false
            context.unregisterReceiver(receiver)
            stop()
        }
    }
    return open && (chosen || enabled) && LocalWindowInfo.current.isWindowFocused
}

@RequiresApi(33)
private fun watchScale(refresh: () -> Unit): () -> Unit {
    // WindowManager can apply a scale change after the settings row has been written.
    val listener = ValueAnimator.DurationScaleChangeListener { refresh() }
    ValueAnimator.registerDurationScaleChangeListener(listener)
    return { ValueAnimator.unregisterDurationScaleChangeListener(listener) }
}

private fun Context.watchLegacyScale(refresh: () -> Unit): () -> Unit {
    val handler = Handler(Looper.getMainLooper())
    val recheck = Runnable { refresh() }
    val observer =
        object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                handler.removeCallbacks(recheck)
                handler.postDelayed(recheck, 180)
            }
        }
    val observing = runCatching {
        contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            observer,
        )
    }
        .isSuccess
    return {
        if (observing) contentResolver.unregisterContentObserver(observer)
        handler.removeCallbacksAndMessages(null)
    }
}
