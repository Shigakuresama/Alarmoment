package app.bridgealarm

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

internal enum class BubbleTileMode {
    /** No reminder, no phone-screen bubbles or no Android access: the tile opens the app. */
    SETUP,
    /** Phone-screen bubbles are on and the service runs. Tapping pauses them. */
    ON,
    /** Turned on but not running yet, for example after a restart. Tapping starts them. */
    WAITING,
    /** Pause reminders turned them off. Tapping resumes exactly those reminders. */
    PAUSED,
    /** Every reminder was switched off by hand. The tile opens the app rather than guess. */
    OFF;

    val active
        get() = this == ON

    val subtitle
        get() =
            when (this) {
                SETUP -> tr("Set up", "Configurar")
                ON -> tr("On", "Activadas")
                WAITING -> tr("Tap to start", "Toca para iniciar")
                PAUSED -> tr("Paused", "En pausa")
                OFF -> tr("Off", "Desactivadas")
            }
}

internal fun bubbleTileMode(
    supported: Boolean,
    ready: Boolean,
    outside: Boolean,
    running: Boolean,
    entries: List<BubbleEntry>,
    paused: Set<String>,
): BubbleTileMode =
    when {
        !supported || !ready || !outside || entries.none { it.rule.valid } -> BubbleTileMode.SETUP
        entries.any { it.active } -> if (running) BubbleTileMode.ON else BubbleTileMode.WAITING
        entries.any { it.id in paused && it.rule.valid } -> BubbleTileMode.PAUSED
        else -> BubbleTileMode.OFF
    }

/** Reads and changes only the bubble store. It never asks for or grants any permission. */
internal object BubbleTile {
    fun mode(c: Context): BubbleTileMode {
        val store = (c.applicationContext as BridgeApp).bubbles
        return bubbleTileMode(
            BubbleAccess.supported,
            BubbleAccess.ready(c),
            store.outside.value,
            store.running.value,
            store.reminders.value,
            store.paused.value,
        )
    }

    /** Applies a tap. Returns false when Alarmoment's Bubble reminders screen should open instead. */
    fun tap(c: Context): Boolean {
        val store = (c.applicationContext as BridgeApp).bubbles
        return when (mode(c)) {
            // The same pause as the silent notification's Pause reminders action.
            BubbleTileMode.ON -> {
                store.pauseAll()
                true
            }
            BubbleTileMode.PAUSED ->
                store.resumePaused() && BubbleAccess.startFromTile(c, store)
            BubbleTileMode.WAITING -> BubbleAccess.startFromTile(c, store)
            BubbleTileMode.SETUP,
            BubbleTileMode.OFF -> false
        }
    }

    fun open(c: Context): Intent =
        Intent(c, MainActivity::class.java)
            .setAction(BubbleAccess.OPEN)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
}

class BubbleTileService : TileService() {
    private var scope: CoroutineScope? = null

    override fun onStartListening() {
        super.onStartListening()
        if (!unlocked()) {
            show(null)
            return
        }
        BridgeLanguage.refresh(this)
        show(BubbleTile.mode(this))
        val store = (application as BridgeApp).bubbles
        scope?.cancel()
        // Follow the store only while the panel is open. No polling and no work when closed.
        scope =
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).also {
                it.launch {
                    combine(store.reminders, store.outside, store.running, store.paused) { _, _, _, _ ->
                            BubbleTile.mode(this@BubbleTileService)
                        }
                        .collect { mode -> show(mode) }
                }
            }
    }

    override fun onStopListening() {
        scope?.cancel()
        scope = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        if (!unlocked()) return
        // Someone holding a locked phone must unlock before changing reminders.
        if (isLocked) unlockAndRun { act() } else act()
    }

    private fun act() {
        if (!BubbleTile.tap(this)) openBubbles()
        show(BubbleTile.mode(this))
    }

    // Android 14+ takes the PendingIntent; older versions only have the Intent form.
    @Suppress("DEPRECATION")
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openBubbles() {
        val intent = BubbleTile.open(this)
        runCatching {
            if (Build.VERSION.SDK_INT >= 34)
                startActivityAndCollapse(
                    PendingIntent.getActivity(this, 92, intent, PendingIntent.FLAG_IMMUTABLE),
                )
            else startActivityAndCollapse(intent)
        }
    }

    private fun show(mode: BubbleTileMode?) {
        val tile = qsTile ?: return
        tile.label = tr("Bubble reminders", "Burbujas")
        tile.icon = Icon.createWithResource(this, R.drawable.tile_bubbles)
        tile.state =
            when {
                mode == null -> Tile.STATE_UNAVAILABLE
                mode.active -> Tile.STATE_ACTIVE
                else -> Tile.STATE_INACTIVE
            }
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = mode?.subtitle
        if (Build.VERSION.SDK_INT >= 30) tile.stateDescription = mode?.subtitle
        tile.updateTile()
    }
}
