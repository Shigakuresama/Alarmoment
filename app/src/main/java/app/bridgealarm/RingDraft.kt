package app.bridgealarm

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * The ringing challenge's saved state (puzzle, step and typed answer) for one ring, kept in the
 * app process. The challenge window is left out of recents, so Android may close it once it is
 * hidden: CI logs show "recent-task-trimmed" right after Home. The window that replaces it starts
 * without the old one's saved state, so this copy carries the challenge across.
 */
internal object RingDrafts {
    private var key: String? = null
    private var values: Map<String, List<Any?>>? = null

    @Synchronized
    fun put(key: String, values: Map<String, List<Any?>>) {
        this.key = key
        this.values = values
    }

    @Synchronized fun get(key: String) = values.takeIf { this.key == key }

    @Synchronized
    fun clear() {
        key = null
        values = null
    }
}

/**
 * Gives [content] a saved-state registry for this ring. It restores from the activity's own saved
 * state when Android recreates the window, otherwise from [RingDrafts]. It copies the state to
 * [RingDrafts] whenever the window pauses while the ring is [live]. Android pauses a window before
 * it closes it and before it starts the next one, while stopping can come later: CI showed the
 * app open a replacement 40 ms after the old window finished, before the old one stopped.
 */
@Composable
internal fun RingDraft(key: String, live: () -> Boolean, content: @Composable () -> Unit) {
    val parent = LocalSaveableStateRegistry.current
    val registry =
        remember(key) {
            @Suppress("UNCHECKED_CAST")
            val restored =
                parent?.consumeRestored(key) as? Map<String, List<Any?>> ?: RingDrafts.get(key)
            SaveableStateRegistry(restored) { parent?.canBeSaved(it) ?: true }
        }
    DisposableEffect(parent, key, registry) {
        val entry = parent?.registerProvider(key) { registry.performSave() }
        onDispose { entry?.unregister() }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, key, registry) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE && live())
                RingDrafts.put(key, registry.performSave())
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    CompositionLocalProvider(LocalSaveableStateRegistry provides registry, content = content)
}
