package app.bridgealarm

import java.net.URI
import org.json.JSONObject

internal fun validSite(text: String) = text.length in 1..2048 && runCatching {
    val uri = URI(text)
    uri.scheme == "https" && uri.host != null && uri.rawUserInfo == null && uri.port in -1..65535
}.getOrDefault(false)

internal data class AfterActions(
    val app: String = "",
    val site: String = "",
    val speak: Boolean = false,
    val flash: Boolean = false,
    val volume: Int = -1,
    val routine: String = "",
) {
    private fun valid() =
        (app.isEmpty() || site.isEmpty()) && (site.isEmpty() || validSite(site)) &&
            (app.isEmpty() || app.length <= 255 && app.matches(Regex("[a-zA-Z]\\w*(\\.[a-zA-Z]\\w*)*"))) &&
            volume in -1..100 && routine.length <= 60 && routine == routine.trim() &&
            routine.none { it.isISOControl() }

    fun encode(): String {
        if (this == AfterActions() || !valid()) return ""
        return JSONObject().apply {
            put("v", 1)
            if (app.isNotEmpty()) put("app", app)
            if (site.isNotEmpty()) put("site", site)
            if (speak) put("speak", true)
            if (flash) put("flash", true)
            if (volume >= 0) put("volume", volume)
            if (routine.isNotEmpty()) put("routine", routine)
        }.toString()
    }

    companion object {
        fun read(raw: String): AfterActions {
            if (raw.length !in 2..16384) return AfterActions()
            return runCatching {
                val json = JSONObject(raw)
                require(json.get("v") == 1)
                AfterActions(
                    (json.opt("app") ?: "") as String,
                    (json.opt("site") ?: "") as String,
                    (json.opt("speak") ?: false) as Boolean,
                    (json.opt("flash") ?: false) as Boolean,
                    (json.opt("volume") ?: -1) as Int,
                    (json.opt("routine") ?: "") as String,
                ).also { require(it.valid()) }
            }.getOrDefault(AfterActions())
        }
    }
}

/**
 * Up to 0.5.14, Spotify opened after the alarm. The links saved for that, as an alarm sound: all of
 * them when a different one played each time, and otherwise the first, which was the only one used.
 */
internal fun spotifyAfter(raw: String): String? = runCatching {
    val json = JSONObject(raw)
    val links = json.getJSONArray("links")
    val used = if (json.optBoolean("random")) links.length() else 1
    SpotifySound.read(List(used) { links.getString(it) }.joinToString("\n"))
}.getOrNull()

/** The same alarm with its Spotify links as its sound, or null when it has none to move. */
internal fun Alarm.withSpotifySound(): Alarm? =
    spotifyAfter(after)?.let { copy(sound = it, after = AfterActions.read(after).encode()) }

internal fun Source.withSpotifySound(): Source? =
    spotifyAfter(after)?.let { copy(sound = it, after = AfterActions.read(after).encode()) }

internal fun Alarm.afterStopActions(otherRinging: Boolean): AfterActions? {
    if (otherRinging || state != State.RINGING || shared || soundTest || awakeRecheck) return null
    return AfterActions.read(after).takeUnless { it == AfterActions() }
}

// A calendar scan may still be pending when the person changes or disconnects its rule.
internal fun ViewData.confirmedAfter(solved: Alarm): AfterActions? {
    if (!ready || ringing.isNotEmpty()) return null
    val finished = alarms.find { it.id == solved.id } ?: return null
    if (finished.completedAt == 0L || finished.completedAt == solved.completedAt) return null
    val current = if (solved.manual) solved else {
        val rule = sources.find { it.id == solved.source } ?: return null
        solved.copy(after = rule.after)
    }
    return current.afterStopActions(otherRinging = false)
}
