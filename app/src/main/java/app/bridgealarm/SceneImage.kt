package app.bridgealarm

import android.graphics.drawable.AnimatedImageDrawable
import android.view.View
import android.widget.ImageView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private sealed interface SceneArt {
    class Photo(val pixels: ImageBitmap) : SceneArt

    class Clip(val animation: AnimatedImageDrawable) : SceneArt
}

@Composable
private fun loadArt(scene: RingScene, thumbnail: Boolean): SceneArt? {
    if (
        scene.face != AlarmFace.PHOTO ||
            scene.visibleFace(LocalContext.current.unlocked()) != AlarmFace.PHOTO
    )
        return null
    val context = LocalContext.current
    val revision = if (thumbnail) 0 else PersonalScene.revision.collectAsStateWithLifecycle().value
    return key(scene, revision, thumbnail) {
        val loaded by
            produceState<SceneArt?>(null) {
                val gif =
                    if (!thumbnail && scene.motion && scene.playGif)
                        PersonalScene.animation(context, scene.owner, scene.mediaId)
                    else null
                value =
                    if (gif != null) SceneArt.Clip(gif)
                    else
                        PersonalScene.read(context, scene.owner, thumbnail, scene.mediaId)?.let {
                            SceneArt.Photo(it)
                        }
            }
        loaded
    }
}

/** With [clip], a saved GIF plays over its still thumbnail, which shows until it has loaded. */
@Composable
internal fun SceneImage(
    scene: RingScene,
    modifier: Modifier,
    thumbnail: Boolean = false,
    moving: Boolean = false,
    clip: Boolean = false,
) {
    if (scene.face.landscape) {
        SceneLandscape(scene.face, modifier, moving && !thumbnail, thumbnail)
        return
    }
    val art = loadArt(scene, thumbnail)
    val live = if (clip) loadArt(scene, thumbnail = false) as? SceneArt.Clip else null
    Box(modifier) {
        val fill = Modifier.matchParentSize()
        when (art) {
            is SceneArt.Clip -> SceneClip(art.animation, moving, fill)
            is SceneArt.Photo -> Image(art.pixels, null, fill, contentScale = ContentScale.Crop)
            null ->
                Image(
                    painterResource(R.drawable.dawn),
                    null,
                    fill,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.CenterStart,
                )
        }
        if (live != null) SceneClip(live.animation, sceneCanMove(chosen = true), fill)
        // The clock is near the top when it rings, but in the middle of a thumbnail.
        val middle = if (art == null) .05f else if (thumbnail) .49f else .24f
        Box(
            fill.background(
                Brush.verticalGradient(
                    0f to Ink.copy(alpha = .86f),
                    .31f to Ink.copy(alpha = if (art == null) .20f else .49f),
                    .50f to Ink.copy(alpha = middle),
                    .82f to Ink.copy(alpha = .77f),
                    1f to Ink.copy(alpha = .91f),
                ),
            ),
        )
    }
}

// Native playback keeps the animated pixels off the composition and alarm scheduling threads.
@Composable
private fun SceneClip(clip: AnimatedImageDrawable, moving: Boolean, modifier: Modifier) {
    key(clip) {
        AndroidView(
            modifier = modifier,
            factory = { context ->
                ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    setImageDrawable(clip)
                }
            },
            onRelease = {
                clip.stop()
                it.setImageDrawable(null)
            },
        )
        LifecycleResumeEffect(moving) {
            if (moving) clip.start() else clip.stop()
            onPauseOrDispose { clip.stop() }
        }
    }
}
