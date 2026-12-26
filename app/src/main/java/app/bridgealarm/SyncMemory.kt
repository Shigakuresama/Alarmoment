package app.bridgealarm

import org.json.JSONArray
import org.json.JSONObject

private const val HOUR = 3_600_000L
// A look comes once a day at most, and it can start a little late.
private const val LONGEST_WAIT = 26 * HOUR
// Also for a service that never says when, and after a visit that failed.
internal const val SLOW_LOOK = 3 * HOUR

/**
 * When to look for changes again, by this phone's clock. The service gives every phone the same few
 * minutes, so its database can sleep in between.
 */
internal fun nextLook(reply: JSONObject, now: Long): Long {
    val wait = reply.optLong("next") - reply.optLong("now")
    return now + if (wait in 60_000L..LONGEST_WAIT) wait else SLOW_LOOK
}

/** How Google reaches this app, in the words of the service. Every installed app may know this. */
internal data class PushOffer(val project: String, val key: String, val app: String) {
    companion object {
        fun read(reply: JSONObject, packageName: String): PushOffer? {
            val push = reply.optJSONObject("push") ?: return null
            val offer =
                PushOffer(
                    push.optString("project"),
                    push.optString("key"),
                    push.optJSONObject("apps")?.optString(packageName).orEmpty(),
                )
            return offer.takeIf { it.project.isNotBlank() && it.key.isNotBlank() && it.app.isNotBlank() }
        }
    }
}

/** One short mark for each alarm that this phone reports on. */
internal fun JSONArray.lines(): Set<String> =
    List(length()) { index ->
            val row = getJSONObject(index)
            digest(
                    listOf("group", "event", "revision", "at", "state").joinToString("\u0000") {
                        row.get(it).toString()
                    },
                )
                .take(12)
        }
        .toSet()

/**
 * What the service already knows about this phone, saved with the sign-in. It lets the phone stay
 * quiet until it has something new to tell, also after a restart.
 */
internal data class SyncMemory(
    val due: Long = 0L,
    val told: Set<String> = emptySet(),
    val toldAt: Long = 0L,
    val zone: String = "",
    // News that waited for an alarm to stop ringing.
    val held: Boolean = false,
    // The last visit failed or left something undone. Another one is not due right away.
    val behind: Boolean = false,
    // Google's address for this phone, as the service heard it.
    val address: String = "",
    val reachable: Boolean = false,
) {
    fun lookDue(now: Long) = due - now !in 1L..LONGEST_WAIT

    /** Every visit shifts the times by a moment. That alone is not worth storing again. */
    fun matches(other: SyncMemory) =
        due - other.due in -60_000L..60_000L && copy(due = other.due, toldAt = other.toldAt) == other

    // A line that is gone belongs to a date that passed or to a change that came from the service.
    fun unheard(report: JSONArray) = report.lines().any { it !in told }

    fun encode() =
        payload(
            "due" to due,
            "told" to JSONArray(told.toList()),
            "toldAt" to toldAt,
            "zone" to zone,
            "held" to held,
            "behind" to behind,
            "address" to address,
            "reachable" to reachable,
        )

    companion object {
        /** Nothing is remembered from versions up to 0.5.15, so the first look is due at once. */
        fun parse(o: JSONObject?): SyncMemory {
            if (o == null) return SyncMemory()
            val told = o.getJSONArray("told")
            return SyncMemory(
                o.getLong("due"),
                List(told.length()) { told.getString(it) }.toSet(),
                o.getLong("toldAt"),
                o.getString("zone"),
                o.getBoolean("held"),
                o.getBoolean("behind"),
                o.getString("address"),
                o.getBoolean("reachable"),
            )
        }
    }
}
