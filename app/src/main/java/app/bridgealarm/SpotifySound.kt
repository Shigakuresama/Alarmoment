package app.bridgealarm

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import java.net.URI

private val spotifyId = Regex("(playlist|track|album|artist|show|episode):[a-zA-Z0-9]{22}")
private val spotifyPath =
    Regex("/(?:intl-[a-zA-Z]{2}(?:-[a-zA-Z0-9]{2,4})?/)?([a-z]+)/([a-zA-Z0-9]{22})/?")

/** Spotify shortens some links that it shares. Only its own server knows what they stand for. */
private val shortLink = Regex("^(https?://)?(spotify\\.link|spotify\\.app\\.link|spoti\\.fi)/")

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

/** Set once the links saved for after the alarm, up to 0.5.14, became alarm sounds. */
internal const val SPOTIFY_MOVED = "spotifyMoved"

/** Spotify links as an alarm sound: "spotify:track:…", or several with a space between them. */
internal object SpotifySound {
    const val APP = "com.spotify.music"
    const val LIMIT = 20

    fun owns(sound: String) = sound.startsWith("spotify:")

    /** Empty for any other sound, and for saved text that is not made of Spotify links. */
    fun links(sound: String): List<String> =
        if (!owns(sound)) emptyList()
        else
            sound
                .split(' ')
                .takeIf { it.size <= LIMIT && it.all { link -> spotifyLink(link) == link } }
                ?.distinct()
                .orEmpty()

    /**
     * The sound for what a person pasted, or null without a Spotify link in it. Words around a link,
     * as some apps share them, don't matter. A link to anything else does.
     */
    fun read(text: String): String? {
        val links =
            text
                .split(Regex("\\s+"))
                .filter { "://" in it || owns(it) }
                .map { spotifyLink(it) ?: return null }
                .distinct()
        return links.takeIf { it.size in 1..LIMIT }?.joinToString(" ")
    }

    /** Why [read] found nothing to play in a text. */
    fun problem(text: String): String {
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        return when {
            words.any { shortLink.containsMatchIn(it) } ->
                tr(
                    "This short link doesn’t say what to play. Open it in Spotify, tap Share and then Copy link.",
                    "Este enlace corto no dice qué reproducir. Ábrelo en Spotify, toca Compartir y luego Copiar enlace.",
                )
            words.mapNotNull(::spotifyLink).distinct().size > LIMIT ->
                tr("Use up to $LIMIT links.", "Usa hasta $LIMIT enlaces.")
            words.any { "." in it || owns(it) } ->
                tr(
                    "This isn’t a Spotify link to a song, album, artist, playlist or podcast.",
                    "Este no es un enlace de Spotify a una canción, álbum, artista, playlist o podcast.",
                )
            else -> tr("Copy a link in Spotify first.", "Primero copia un enlace en Spotify.")
        }
    }

    internal fun webUrl(link: String): String =
        "https://open.spotify.com/" + link.removePrefix("spotify:").replace(':', '/')

    internal fun embedUrl(link: String, dark: Boolean = false): String =
        "https://open.spotify.com/embed/" +
            link.removePrefix("spotify:").replace(':', '/') +
            if (dark) "?theme=0" else ""

    internal fun isAllowedEmbedUrl(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return uri.scheme == "https" &&
            uri.rawUserInfo == null &&
            uri.rawAuthority == "open.spotify.com" &&
            uri.rawPath?.startsWith("/embed/") == true
    }

    /** The links as Spotify shares them, one per line. */
    fun text(sound: String) = links(sound).joinToString("\n", transform = ::webUrl)

    /** Several links take turns, so the same one never plays twice in a row. */
    fun pick(sound: String, previous: String?): String? {
        val links = links(sound)
        return links.filterNot { it == previous }.randomOrNull() ?: links.firstOrNull()
    }

    fun itemKind(link: String): String =
        when (link.split(':').getOrNull(1)) {
            "playlist" -> tr("Playlist", "Playlist")
            "track" -> tr("Song", "Canción")
            "album" -> tr("Album", "Álbum")
            "artist" -> tr("Artist", "Artista")
            "show" -> tr("Podcast", "Podcast")
            "episode" -> tr("Episode", "Episodio")
            else -> tr("Song, playlist or podcast", "Canción, playlist o podcast")
        }

    fun kind(sound: String): String {
        val links = links(sound)
        return if (links.size > 1) tr("${links.size} links", "${links.size} enlaces")
        else links.firstOrNull()?.let(::itemKind) ?: itemKind("")
    }

    fun installed(context: Context) =
        runCatching { context.packageManager.getApplicationInfo(app(context), 0).enabled }
            .getOrDefault(false)

    /** Debug builds can name a stand-in, because the test phones have no Spotify. */
    fun app(context: Context): String =
        if (BuildConfig.DEBUG) context.engine().prefs.getString("debugSpotify", null) ?: APP else APP

    /** A tap on the link, as Spotify's own guide describes it. ":play" asks it to start at once. */
    fun open(context: Context, link: String): Intent =
        Intent(Intent.ACTION_VIEW, "$link:play".toUri())
            .setPackage(app(context))
            .putExtra(Intent.EXTRA_REFERRER, "android-app://${context.packageName}".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun openWeb(context: Context, link: String): Intent =
        Intent(Intent.ACTION_VIEW, webUrl(link).toUri())
            .setPackage(app(context))
            .putExtra(Intent.EXTRA_REFERRER, "android-app://${context.packageName}".toUri())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Opens [link] in Spotify, falling back to its web URL inside Spotify if ":play" is refused. */
    fun launch(context: Context, link: String) {
        try {
            context.startActivity(open(context, link))
        } catch (_: android.content.ActivityNotFoundException) {
            context.startActivity(openWeb(context, link))
        }
    }
}
