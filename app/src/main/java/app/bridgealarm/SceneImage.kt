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

@Composable
internal fun SceneImage(
    scene: RingScene,
    modifier: Modifier,
    thumbnail: Boolean = false,
    moving: Boolean = false,
) {
    if (scene.face.landscape) {
        SceneLandscape(scene.face, modifier, moving && !thumbnail, thumbnail)
        return
    }
    val art = loadArt(scene, thumbnail)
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
        Box(
            fill.background(
                Brush.verticalGradient(
                    0f to Ink.copy(alpha = .86f),
                    .31f to Ink.copy(alpha = if (art == null) .20f else .49f),
                    .50f to Ink.copy(alpha = if (art == null) .05f else .24f),
                    .82f to Ink.copy(alpha = .77f),
                    1f to Ink.copy(alpha = .91f),
                ),
            ),
        )
    }
}

/** Plays a saved GIF over its still thumbnail, which stays visible until the clip has loaded. */
@Composable
internal fun BoxScope.SceneClip(scene: RingScene) {
    val art = loadArt(scene, thumbnail = false)
    if (art is SceneArt.Clip)
        SceneClip(art.animation, sceneCanMove(chosen = true), Modifier.matchParentSize())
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
