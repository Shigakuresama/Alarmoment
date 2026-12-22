package app.bridgealarm

import java.net.URI
import org.json.JSONArray
import org.json.JSONObject

private val spotifyId = Regex("(playlist|track|album|artist|show|episode):[a-zA-Z0-9]{22}")
private val spotifyPath = Regex("/(?:intl-[a-zA-Z]{2}/)?([a-z]+)/([a-zA-Z0-9]{22})/?")

internal fun spotifyLink(raw: String): String? {
    val text = raw.trim()
    val key = if (text.startsWith("spotify:")) text.removePrefix("spotify:")
    else {
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.rawAuthority != "open.spotify.com") return null
        val (_, type, id) = spotifyPath.matchEntire(uri.rawPath)?.groupValues ?: return null
        "$type:$id"
    }
    return if (spotifyId.matches(key)) "spotify:$key" else null
}

internal fun validSite(text: String) = text.length in 1..2048 && runCatching {
    val uri = URI(text)
    uri.scheme == "https" && uri.host != null && uri.rawUserInfo == null && uri.port in -1..65535
}.getOrDefault(false)

internal data class AfterActions(
    val links: List<String> = emptyList(),
    val random: Boolean = false,
    val app: String = "",
    val site: String = "",
    val speak: Boolean = false,
    val flash: Boolean = false,
    val volume: Int = -1,
    val routine: String = "",
) {
    fun pick(previous: String?) = if (random && links.size > 1)
        links.filterNot { it == previous }.random() else links.firstOrNull()

    private fun valid() =
        listOf(links.isNotEmpty(), app.isNotEmpty(), site.isNotEmpty()).count { it } <= 1 &&
            links.size <= 20 && links.distinct() == links && links.all { spotifyLink(it) == it } &&
            (!random || links.size > 1) && (site.isEmpty() || validSite(site)) &&
            (app.isEmpty() || app.length <= 255 && app.matches(Regex("[a-zA-Z]\\w*(\\.[a-zA-Z]\\w*)*"))) &&
            volume in -1..100 && routine.length <= 60 && routine == routine.trim() &&
            routine.none { it.isISOControl() }

    fun encode(): String {
        if (this == AfterActions() || !valid()) return ""
        return JSONObject().apply {
            put("v", 1)
            if (links.isNotEmpty()) put("links", JSONArray(links))
            if (random) put("random", true)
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
                val array = (json.opt("links") ?: JSONArray()) as JSONArray
                require(array.length() <= 20)
                AfterActions(
                    List(array.length()) { array.get(it) as String },
                    (json.opt("random") ?: false) as Boolean,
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
