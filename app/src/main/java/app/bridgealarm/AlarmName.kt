package app.bridgealarm

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect

/** The name someone gave an alarm. One without a name is saved as "Alarmoment". */
internal fun givenName(title: String): String? =
    title.trim().takeUnless { it.isEmpty() || it == "Alarmoment" }

/**
 * Whether a calendar's phrase lets its event titles be read on a locked phone. The descriptions of
 * Private and By topic say that they stay hidden. A challenge without a phrase never offered that
 * choice, and By topic is only what it was saved with.
 */
private val Source.showsTitles
    get() =
        phraseStyle != PhraseStyle.PRIVATE &&
            (phraseStyle != PhraseStyle.CALENDAR || !task.canAskForText)

/**
 * What the alarm screen says the alarm is for. Anyone can read a [locked] phone, so there the name
 * stays hidden when its switch is off, when its phrase was chosen to hide it, or when it may hold a
 * code.
 */
internal fun Alarm.nameOnScreen(
    locked: Boolean,
    whenLocked: Boolean,
    rules: List<Source>,
): String? {
    val name = givenName(title) ?: return null
    if (!locked) return name
    val open =
        when {
            manual -> phraseMode != ManualPhrase.PRIVATE
            shared -> true
            // Without the calendar's rule nobody knows what was chosen for it.
            else -> rules.any { it.id == source && it.showsTitles }
        }
    return name.takeIf { whenLocked && open && !TitleWords.mayHoldCode(it) }
}

/** Whether the phone is locked, also while an alarm covers its lock screen. */
@Composable
internal fun phoneLocked(): Boolean {
    val context = LocalContext.current
    val keyguard = remember(context) { context.getSystemService(KeyguardManager::class.java) }
    var locked by remember { mutableStateOf(keyguard.isKeyguardLocked) }
    DisposableEffect(context) {
        val receiver =
            object : BroadcastReceiver() {
                // The phone can lock a moment after its screen turns off. Don't wait for that.
                override fun onReceive(context: Context, intent: Intent) {
                    locked = intent.action == Intent.ACTION_SCREEN_OFF
                }
            }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(Intent.ACTION_USER_PRESENT).apply { addAction(Intent.ACTION_SCREEN_OFF) },
            // The lock screen is another app, so a receiver that isn't exported never hears that the
            // phone was unlocked. Only Android can send either of these.
            ContextCompat.RECEIVER_EXPORTED,
        )
        onDispose { context.unregisterReceiver(receiver) }
    }
    LifecycleResumeEffect(keyguard) {
        locked = keyguard.isKeyguardLocked
        onPauseOrDispose {}
    }
    return locked
}
