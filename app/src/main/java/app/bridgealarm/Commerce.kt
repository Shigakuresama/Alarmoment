package app.bridgealarm

import android.app.KeyguardManager
import android.os.PowerManager
import android.util.Log
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.edit
import androidx.lifecycle.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.android.gms.ads.*
import com.google.android.ump.*

@Composable
fun StorePanel(a: MainActivity) {
    val e = a.engine()
    val store = if (BuildConfig.CHECKOUT) a.store else null
    val access by e.access.collectAsStateWithLifecycle()
    val message = store?.message?.collectAsStateWithLifecycle()?.value.orEmpty()
    val offer = store?.product?.collectAsStateWithLifecycle()?.value?.oneTimePurchaseOfferDetails
    Panel {
        Info(
            Icons.Outlined.StarOutline,
            "Bridge Alarm Pro",
            tr(
                "Multiple calendars, on-device AI phrases, custom text, combined challenges, per-event rules and no ads. One-time purchase.",
                "Varios calendarios, frases con IA local, texto propio, retos combinados, reglas por evento y sin anuncios. Pago único.",
            ),
            true,
        )
        if (!BuildConfig.CHECKOUT)
            Hint(
                tr(
                    "Preview build. Purchases are disabled.",
                    "Versión de prueba. Compras desactivadas.",
                ),
            )
        else if (offer != null && access == Access.FREE && BuildConfig.PLAY_KEY.isNotEmpty())
            Action(tr("Unlock · ", "Activar · ") + offer.formattedPrice) { store.buy() }
        if (store != null && access != Access.TEST) {
            OutlinedButton({ store.restore() }, Modifier.fillMaxWidth()) {
                Text(tr("Restore purchases", "Restaurar compras"))
            }
            if (message.isNotBlank()) Hint(message)
        }
        if (BuildConfig.PRO_PREVIEW) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                val name = tr("Try Pro · no charge", "Probar Pro · sin coste")
                Text(name, Modifier.weight(1f))
                Switch(
                    access == Access.TEST,
                    { e.preview(it) },
                    Modifier.semantics { contentDescription = name },
                )
            }
        }
        if (Policy.allows(access, Feature.PROFILE)) {
            var phrase by remember { mutableStateOf(e.phrase) }
            OutlinedTextField(
                phrase,
                { phrase = it.take(60) },
                Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(tr("New alarm phrase", "Frase para nuevas alarmas")) },
            )
            Button(
                {
                    e.prefs.edit { putString("phrase", phrase.trim()) }
                    a.tick++
                },
                enabled = phrase.isNotBlank() && phrase.trim() != e.phrase,
            ) {
                Text(tr("Save phrase", "Guardar frase"))
            }
        }
    }
}

private fun MainActivity.safeForAds(): Boolean =
    lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
        !isFinishing &&
        getSystemService(PowerManager::class.java).isInteractive &&
        !getSystemService(KeyguardManager::class.java).isKeyguardLocked &&
        engine().data.value.let { it.ready && it.ringing.isEmpty() } &&
        !Policy.allows(engine().access.value, Feature.AD_FREE)

@Composable
fun TestBanner(a: MainActivity) {
    val access by a.engine().access.collectAsStateWithLifecycle()
    val state by a.lifecycle.currentStateFlow.collectAsState()
    if (
        state != Lifecycle.State.RESUMED ||
            Policy.allows(access, Feature.AD_FREE) ||
            !a.safeForAds()
    )
        return
    val info =
        remember { runCatching { UserMessagingPlatform.getConsentInformation(a) }.getOrNull() }
            ?: return
    var ready by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf(false) }
    DisposableEffect(a) {
        var active = true
        fun allowed() = active && a.safeForAds()
        fun load() {
            if (!allowed()) return
            options =
                info.privacyOptionsRequirementStatus ==
                    ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
            if (info.canRequestAds()) {
                runCatching {
                    MobileAds.initialize(a.applicationContext) {
                        a.runOnUiThread { if (allowed()) ready = true }
                    }
                }
            }
        }
        runCatching {
            info.requestConsentInfoUpdate(
                a,
                ConsentRequestParameters.Builder().build(),
                {
                    if (allowed())
                        UserMessagingPlatform.loadAndShowConsentFormIfRequired(a) { error ->
                            if (error == null) load()
                        }
                },
                { Log.i("BridgeAds", "Consent unavailable, no ad requested") },
            )
        }
        onDispose { active = false }
    }
    if (options)
        TextButton({
            ready = false
            UserMessagingPlatform.showPrivacyOptionsForm(a) { error ->
                ready = error == null && info.canRequestAds() && a.safeForAds()
            }
        }) {
            Text(tr("Ad privacy options", "Privacidad de anuncios"))
        }
    if (ready && a.safeForAds())
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val width = maxWidth.value.toInt()
            val banner =
                remember(width) {
                    runCatching {
                        AdView(a).apply {
                            adUnitId = "ca-app-pub-3940256099942544/9214589741"
                            setAdSize(
                                AdSize.getInlineAdaptiveBannerAdSize(width, 84),
                            )
                            adListener =
                                object : AdListener() {
                                    override fun onAdLoaded() {
                                        Log.i("BridgeAds", "Test banner loaded")
                                    }

                                    override fun onAdFailedToLoad(error: LoadAdError) {
                                        Log.i("BridgeAds", "Banner unavailable")
                                    }
                                }
                            if (a.safeForAds()) loadAd(AdRequest.Builder().build())
                        }
                    }
                        .getOrNull()
                }
            if (banner != null)
                key(width) {
                    AndroidView(
                        factory = { banner },
                        modifier = Modifier.fillMaxWidth().heightIn(max = 100.dp),
                    )
                    DisposableEffect(banner) { onDispose { banner.destroy() } }
                }
        }
}
