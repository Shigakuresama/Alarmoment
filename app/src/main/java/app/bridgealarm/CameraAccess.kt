package app.bridgealarm

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect

internal fun Context.canCapture() =
    has(Manifest.permission.CAMERA) && !getSystemService(KeyguardManager::class.java).isDeviceLocked

/** The camera can only run after a gesture and a fresh permission and lock check. */
@Composable
internal fun CameraPuzzle(task: Task, interact: () -> Unit, solved: () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val guard = remember(context) { context.getSystemService(KeyguardManager::class.java) }
    var active by remember { mutableStateOf(false) }
    var locked by remember { mutableStateOf(guard.isDeviceLocked) }
    var denied by rememberSaveable { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    fun start() {
        locked = guard.isDeviceLocked
        active = context.canCapture()
        if (active) interact()
    }
    val request =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            denied = !granted
            if (granted) start()
        }
    LifecycleResumeEffect(context) {
        locked = guard.isDeviceLocked
        if (context.has(Manifest.permission.CAMERA)) denied = false
        if (!context.canCapture()) active = false
        onPauseOrDispose { active = false }
    }
    if (active) {
        LiveCamera(task, solved) {
            active = false
            locked = guard.isDeviceLocked
            failed = true
        }
        return
    }
    ChallengeInfo(task, "")
    val explanation =
        when {
            denied ->
                tr(
                    "Camera access is off. You can finish with math.",
                    "La cámara está desactivada. Puedes terminar con cálculo.",
                )
            locked ->
                tr(
                    "Unlock your phone to use the camera, or choose math.",
                    "Desbloquea el teléfono para usar la cámara o elige cálculo.",
                )
            failed ->
                tr(
                    "The camera didn’t respond. Try again or choose math.",
                    "La cámara no respondió. Inténtalo de nuevo o elige cálculo.",
                )
            else ->
                tr(
                    "Camera access is optional. Everything stays on this phone.",
                    "Usar la cámara es opcional. Todo queda en este teléfono.",
                )
        }
    Text(
        explanation,
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = type.bodyMedium,
        color = colors.onSurfaceVariant,
    )
    if (denied) return
    if (locked) {
        if (activity != null)
            OutlinedButton(
                {
                    // Let Android ask for the normal unlock. Never open the lens automatically.
                    guard.requestDismissKeyguard(
                        activity,
                        object : KeyguardManager.KeyguardDismissCallback() {
                            override fun onDismissSucceeded() {
                                locked = guard.isDeviceLocked
                            }
                        },
                    )
                },
                Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Outlined.LockOpen, null)
                Spacer(Modifier.width(8.dp))
                Text(tr("Unlock for camera", "Desbloquear para usar la cámara"))
            }
    } else {
        Action(
            if (failed) tr("Retry camera", "Reintentar con la cámara")
            else tr("Start camera", "Abrir cámara"),
            Icons.Outlined.PhotoCamera,
        ) {
            failed = false
            locked = guard.isDeviceLocked
            if (!locked) {
                if (context.has(Manifest.permission.CAMERA)) start()
                else request.launch(Manifest.permission.CAMERA)
            }
        }
    }
}
