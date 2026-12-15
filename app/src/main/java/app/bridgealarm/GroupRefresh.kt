package app.bridgealarm

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** Poll quickly during a conversation. An idle screen should not keep hitting a hosted database. */
internal fun refreshDelay(fast: Boolean, unchanged: Int, offline: Boolean, codeDue: Boolean): Long =
    when {
        offline -> if (unchanged < 3) 15000L else 60000L
        codeDue -> 4500L
        !fast -> 60000L
        unchanged < 13 -> 4500L
        unchanged < 25 -> 20000L
        else -> 60000L
    }

internal fun SharedView.awaitingCode(now: Long) = groups.any { group ->
    group.joined &&
        group.checks.any { check ->
            check.state == "accepted" && !check.sent && now - check.at in -60000L..1800000L
        }
}

@Composable
internal fun WhileVisible(a: ComponentActivity, fast: Boolean = false) {
    val service = a.groups()
    val state by service.state.collectAsStateWithLifecycle()
    // Always load the encrypted record once, including an account from a previous host.
    val watch = !state.ready || (state.view != null && pinned(state.server))
    LaunchedEffect(a, fast, watch) {
        if (!watch) return@LaunchedEffect
        a.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var previous: List<Pair<String, Long>>? = null
            var unchanged = 0
            while (isActive) {
                val current = service.state.value
                val revisions = current.view?.groups?.map { it.id to it.rev }
                unchanged = if (previous == revisions) unchanged + 1 else 0
                previous = revisions
                val due = current.view?.awaitingCode(System.currentTimeMillis()) == true
                service.refresh()
                delay(refreshDelay(fast, unchanged, current.offline, due))
            }
        }
    }
}
