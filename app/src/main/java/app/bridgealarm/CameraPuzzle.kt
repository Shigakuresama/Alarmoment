package app.bridgealarm

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Use luminance only. Return a boolean, never a decoded URL, payload, or picture. */
internal fun detectsQr(input: ByteBuffer, width: Int, height: Int, stride: Int): Boolean {
    if (
        width !in 21..4096 ||
            height !in 21..4096 ||
            stride < width ||
            (height - 1L) * stride + width > input.remaining()
    )
        return false
    val view = input.duplicate()
    val offset = view.position()
    val pixels = ByteArray(width * height)
    for (row in 0 until height) {
        view.position(offset + row * stride)
        view.get(pixels, row * width, width)
    }
    val source = PlanarYUVLuminanceSource(pixels, width, height, 0, 0, width, height, false)
    return try {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)))
        true
    } catch (_: ReaderException) {
        false
    }
}

private fun Context.canCapture() =
    has(Manifest.permission.CAMERA) && !getSystemService(KeyguardManager::class.java).isDeviceLocked

@Composable
internal fun CameraPuzzle(task: Task, interact: () -> Unit, solved: () -> Unit) {
    val context = LocalContext.current
    var active by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var locked by remember { mutableStateOf(false) }
    val request =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            active = granted && context.canCapture()
            failed = !active
        }
    LifecycleResumeEffect(context) {
        locked = context.getSystemService(KeyguardManager::class.java).isDeviceLocked
        if (active && !context.canCapture()) active = false
        onPauseOrDispose { active = false }
    }
    if (!active) {
        ChallengeInfo(task, "")
        Hint(
            when {
                locked ->
                    tr(
                        "Unlock your phone to use the camera, or choose math.",
                        "Desbloquea el teléfono para usar la cámara o elige cálculo.",
                    )
                failed ->
                    tr(
                        "Camera unavailable. Allow access in Android settings or switch to math.",
                        "Cámara no disponible. Permite el acceso en los ajustes de Android o cambia a cálculo.",
                    )
                else ->
                    tr(
                        "Camera access is optional. Everything stays on this phone.",
                        "Usar la cámara es opcional. Todo queda en este teléfono.",
                    )
            },
        )
        if (!locked)
            Action(tr("Start camera", "Abrir cámara"), Icons.Outlined.PhotoCamera) {
                interact()
                failed = false
                if (!context.has(Manifest.permission.CAMERA))
                    request.launch(Manifest.permission.CAMERA)
                else if (context.canCapture()) active = true else locked = true
            }
    } else
        LiveCamera(task, solved) {
            active = false
            failed = true
        }
}

@Composable
private fun LiveCamera(task: Task, solved: () -> Unit, unavailable: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val previewView =
        remember(context) {
            PreviewView(context).apply {
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            }
        }
    val main = remember { ContextCompat.getMainExecutor(context) }
    val latestSolved by rememberUpdatedState(solved)
    val failure by rememberUpdatedState(unavailable)
    val photo =
        remember(task) {
            ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build()
        }
    var ready by remember { mutableStateOf(false) }
    var taking by remember { mutableStateOf(false) }
    val live = remember(owner, task) { AtomicBoolean(true) }
    fun end(success: Boolean) {
        if (!live.compareAndSet(true, false)) return
        if (success && context.canCapture()) latestSolved() else failure()
    }
    DisposableEffect(owner, task, previewView) {
        val executor = Executors.newSingleThreadExecutor()
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        val preview =
            Preview.Builder().build().apply { surfaceProvider = previewView.surfaceProvider }
        val analysis =
            ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
        val useCase: UseCase = if (task == Task.PHOTO) photo else analysis
        if (task == Task.QR) {
            val detected = AtomicBoolean(false)
            var last = Long.MIN_VALUE
            analysis.setAnalyzer(executor) { frame ->
                try {
                    val now = frame.imageInfo.timestamp
                    if (live.get() && !detected.get() && now >= last + 150_000_000) {
                        last = now
                        val plane = frame.planes.first()
                        if (
                            detectsQr(plane.buffer, frame.width, frame.height, plane.rowStride) &&
                                detected.compareAndSet(false, true)
                        )
                            main.execute { end(true) }
                    }
                } catch (_: Exception) {
                    main.execute { end(false) }
                } finally {
                    frame.close()
                }
            }
        }
        future.addListener(
            {
                if (live.get()) {
                    runCatching {
                        val bound = future.get()
                        provider = bound
                        val lens =
                            if (bound.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA))
                                CameraSelector.DEFAULT_BACK_CAMERA
                            else CameraSelector.DEFAULT_FRONT_CAMERA
                        bound.bindToLifecycle(owner, lens, preview, useCase)
                        ready = true
                    }
                        .onFailure { end(false) }
                }
            },
            main,
        )
        onDispose {
            live.set(false)
            analysis.clearAnalyzer()
            provider?.unbind(preview, useCase)
            executor.shutdown()
        }
    }
    AndroidView(
        factory = { previewView },
        modifier = Modifier.fillMaxWidth().height(215.dp).clip(RoundedCornerShape(18.dp)),
    )
    if (!ready) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (task == Task.QR)
        Hint(tr("Center a QR code inside the camera view.", "Centra un código QR en la imagen."))
    else
        Button(
            onClick = {
                if (!taking && live.get()) {
                    taking = true
                    runCatching {
                        photo.takePicture(
                            main,
                            object : ImageCapture.OnImageCapturedCallback() {
                                override fun onCaptureSuccess(image: ImageProxy) {
                                    val valid =
                                        try {
                                            image.width > 0 &&
                                                image.height > 0 &&
                                                image.planes.any { it.buffer.hasRemaining() }
                                        } finally {
                                            image.close()
                                        }
                                    end(valid)
                                }

                                override fun onError(exception: ImageCaptureException) = end(false)
                            },
                        )
                    }
                        .onFailure { end(false) }
                }
            },
            enabled = ready && !taking,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(tr("Take photo", "Tomar foto"))
        }
}
