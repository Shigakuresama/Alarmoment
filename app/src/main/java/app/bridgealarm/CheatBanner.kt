package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GppBad
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

internal const val CHEAT_BANNER_TAG = "cheat-banner"

/**
 * Seven days after a strict lock was bypassed. It has no close button on purpose: only time ends
 * it. The service keeps the date too, so a reinstall or cleared data can't remove it.
 */
@Composable
internal fun CheatBanner(a: MainActivity) {
    val changes by AccountabilityLock.changes.collectAsStateWithLifecycle()
    val groups by a.groups().state.collectAsStateWithLifecycle()
    val server = groups.view?.cheatedUntil ?: 0L
    // Home's minute tick can lag a cheat recorded moments ago: never count from before it.
    val now = maxOf(a.wallTime, System.currentTimeMillis())
    val until =
        remember(changes, server, a.wallTime) { AccountabilityLock.effectiveCheatedUntil(a, server) }
    if (now >= until) return
    val days = cheatDaysLeft(until, now)
    Surface(
        Modifier.fillMaxWidth().padding(top = 10.dp).testTag(CHEAT_BANNER_TAG).semantics(
            mergeDescendants = true,
        ) {
            liveRegion = LiveRegionMode.Polite
        },
        shape = Shell,
        color = colors.errorContainer,
    ) {
        Row(
            Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(Icons.Outlined.GppBad, null, tint = colors.onErrorContainer)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    cheatBannerMessage(),
                    color = colors.onErrorContainer,
                    style = type.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(cheatDaysLabel(days), color = colors.onErrorContainer, style = type.labelLarge)
            }
        }
    }
}
