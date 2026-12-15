package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun StorePanel(a: MainActivity) {
    val e = a.engine()
    val store = remember(a) { if (BuildConfig.CHECKOUT) PlayStore(a) else null }
    DisposableEffect(store) {
        if (BuildConfig.PLAY_KEY.isNotBlank()) store?.restore()
        onDispose { store?.close() }
    }
    val access by e.access.collectAsStateWithLifecycle()
    val message = store?.message?.collectAsStateWithLifecycle()?.value.orEmpty()
    val offer = store?.product?.collectAsStateWithLifecycle()?.value?.oneTimePurchaseOfferDetails
    Panel {
        Info(
            Icons.Outlined.StarOutline,
            "Alarmoment Pro",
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
        if (Policy.allows(access, Feature.PROFILE)) PersonalPhraseSetting(a)
    }
}
