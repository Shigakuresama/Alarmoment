package app.bridgealarm

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.test.platform.app.InstrumentationRegistry
import java.io.OutputStream
import kotlinx.coroutines.runBlocking

/** Only expose the synthetic picker item to this test, then delete the item we created. */
@RequiresApi(29)
internal fun <T> withSceneMedia(
    context: Context,
    format: String,
    write: (OutputStream) -> Unit,
    use: (Uri) -> T,
): T {
    val resolver = context.contentResolver
    val uri =
        checkNotNull(
            resolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                ContentValues().apply {
                    put(
                        MediaStore.Images.Media.DISPLAY_NAME,
                        "alarmoment-" + System.nanoTime() + "." + format,
                    )
                    put(MediaStore.Images.Media.MIME_TYPE, "image/" + format)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                },
            ),
        )
    try {
        checkNotNull(resolver.openOutputStream(uri)).use(write)
        return use(uri)
    } finally {
        resolver.delete(uri, null, null)
    }
}

@RequiresApi(29)
internal fun importTestImage(context: Context, owner: String, color: Int): Boolean =
    withSceneMedia(
        context,
        "png",
        { output ->
            val bitmap = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(color)
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
            } finally {
                bitmap.recycle()
            }
        },
    ) { uri ->
        runBlocking { PersonalScene.choose(context, uri, owner) }
    }

// Only the Cycling fixture is green. Sample outside the form in the middle of the display.
internal fun cyclingImageVisible(): Boolean {
    val frame =
        InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return false
    return try {
        val pixel = frame.getPixel(frame.width / 40, frame.height / 2)
        Color.green(pixel) > Color.red(pixel) + 75 && Color.green(pixel) > Color.blue(pixel) + 35
    } finally {
        frame.recycle()
    }
}
