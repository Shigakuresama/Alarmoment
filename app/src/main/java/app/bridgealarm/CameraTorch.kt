package app.bridgealarm

import androidx.camera.core.Camera
import androidx.camera.core.TorchState
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FlashlightOff
import androidx.compose.material.icons.outlined.FlashlightOn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner

/** A dim room should not make a scan impossible. Torch use is always opt-in. */
@Composable
internal fun CameraTorch(camera: Camera) {
    if (!camera.cameraInfo.hasFlashUnit()) return
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var on by remember(camera) { mutableStateOf(false) }
    var pending by remember(camera) { mutableStateOf<Boolean?>(null) }
    var failed by remember(camera) { mutableStateOf(false) }
    DisposableEffect(owner, camera) {
        val state = camera.cameraInfo.torchState
        val observer = Observer<Int> { on = it == TorchState.ON }
        state.observe(owner, observer)
        onDispose {
            state.removeObserver(observer)
            // CameraX also turns the torch off when unbinding or stopping the owner.
            if (on) camera.cameraControl.enableTorch(false)
        }
    }
    TextButton(
        {
            if (!context.canCapture()) return@TextButton
            pending = !on
            val result = camera.cameraControl.enableTorch(!on)
            result.addListener(
                {
                    pending = null
                    failed = runCatching { result.get() }.isFailure
                },
                ContextCompat.getMainExecutor(context),
            )
        },
        Modifier.fillMaxWidth(),
        enabled = pending == null,
    ) {
        Icon(if (on) Icons.Outlined.FlashlightOff else Icons.Outlined.FlashlightOn, null)
        Spacer(Modifier.width(8.dp))
        Text(
            when (pending) {
                true -> tr("Turning on…", "Encendiendo…")
                false -> tr("Turning off…", "Apagando…")
                null ->
                    if (on) tr("Turn off flashlight", "Apagar linterna")
                    else tr("Turn on flashlight", "Encender linterna")
            },
        )
    }
    if (failed) Hint(tr("Flashlight unavailable.", "La linterna no está disponible."))
}
