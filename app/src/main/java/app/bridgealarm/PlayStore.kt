package app.bridgealarm

import android.app.Activity
import com.android.billingclient.api.*
import java.security.*
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow

object Receipt {
    const val product = "bridge_alarm_pro"

    fun authentic(key: String, body: String, signature: String): Boolean = runCatching {
        val decode = Base64.getDecoder()
        val public =
            KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(decode.decode(key)))
        Signature.getInstance("SHA1withRSA").run {
            initVerify(public)
            update(body.toByteArray(Charsets.UTF_8))
            verify(decode.decode(signature))
        }
    }
        .getOrDefault(false)

    fun resolve(previous: Access, success: Boolean, purchased: Boolean, pending: Boolean) =
        when {
            !success -> previous
            purchased -> Access.VERIFIED
            pending -> Access.PENDING
            else -> Access.FREE
        }
}

class PlayStore(private val host: Activity) : BillingClientStateListener {
    private val access = host.engine().access
    private val inflight = ConcurrentHashMap.newKeySet<String>()
    private val client =
        BillingClient.newBuilder(host.applicationContext)
            .enablePendingPurchases(
                PendingPurchasesParams.newBuilder().enableOneTimeProducts().build(),
            )
            .enableAutoServiceReconnection()
            .setListener { result, _ ->
                if (
                    result.responseCode == BillingClient.BillingResponseCode.OK ||
                        result.responseCode == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED
                )
                    restore()
                else message.value = tr("Purchase not completed", "Compra sin completar")
            }
            .build()
    val message = MutableStateFlow("")
    val product = MutableStateFlow<ProductDetails?>(null)
    private var connecting = false
    private var closed = false
    private var revision = 0
    private val unavailable
        get() =
            tr(
                "Play unavailable. Alarms still work.",
                "Play no disponible. Las alarmas siguen funcionando.",
            )

    fun restore() {
        if (closed || access.value == Access.TEST) return
        if (!client.isReady) {
            if (!connecting) {
                connecting = true
                message.value = tr("Checking Play…", "Consultando Play…")
                runCatching { client.startConnection(this) }
                    .onFailure { onBillingServiceDisconnected() }
            }
            return
        }
        val serial = ++revision
        val params =
            QueryPurchasesParams.newBuilder()
                .setProductType(BillingClient.ProductType.INAPP)
                .build()
        client.queryPurchasesAsync(params) { r, purchases ->
            if (closed || serial != revision || access.value == Access.TEST)
                return@queryPurchasesAsync
            if (r.responseCode != BillingClient.BillingResponseCode.OK) {
                message.value = unavailable
                return@queryPurchasesAsync
            }
            val owned = purchases.filter {
                it.productsList.any { p -> p.productId == Receipt.product } &&
                    it.packageName == host.packageName &&
                    !it.isSuspended
            }
            val valid = owned.filter {
                it.purchaseState == Purchase.PurchaseState.PURCHASED &&
                    it.purchaseToken.isNotBlank() &&
                    Receipt.authentic(BuildConfig.PLAY_KEY, it.originalJson, it.signature)
            }
            val pending = owned.any { it.purchaseState == Purchase.PurchaseState.PENDING }
            access.value = Receipt.resolve(access.value, true, valid.isNotEmpty(), pending)
            message.value =
                when (access.value) {
                    Access.VERIFIED -> tr("Pro restored", "Pro restaurado")
                    Access.PENDING -> tr("Payment pending", "Pago pendiente")
                    else -> tr("No verified purchase", "Sin compra verificada")
                }
            valid
                .filterNot { it.isAcknowledged }
                .forEach { purchase ->
                    val token = purchase.purchaseToken
                    if (inflight.add(token)) {
                        client.acknowledgePurchase(
                            AcknowledgePurchaseParams.newBuilder().setPurchaseToken(token).build(),
                        ) {
                            inflight.remove(token)
                            if (it.responseCode != BillingClient.BillingResponseCode.OK)
                                message.value =
                                    tr(
                                        "Retry purchase confirmation",
                                        "Reintenta confirmar la compra",
                                    )
                        }
                    }
                }
        }
        val spec =
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(Receipt.product)
                .setProductType(BillingClient.ProductType.INAPP)
                .build()
        client.queryProductDetailsAsync(
            QueryProductDetailsParams.newBuilder().setProductList(listOf(spec)).build(),
        ) { r, result ->
            if (!closed && serial == revision)
                product.value =
                    result.productDetailsList.singleOrNull {
                        it.productId == Receipt.product &&
                            r.responseCode == BillingClient.BillingResponseCode.OK
                    }
        }
    }

    override fun onBillingSetupFinished(result: BillingResult) {
        connecting = false
        if (result.responseCode == BillingClient.BillingResponseCode.OK) restore()
        else message.value = unavailable
    }

    override fun onBillingServiceDisconnected() {
        connecting = false
        message.value = unavailable
    }

    fun buy() {
        if (
            !BuildConfig.CHECKOUT ||
                BuildConfig.PLAY_KEY.isEmpty() ||
                access.value != Access.FREE ||
                !client.isReady
        )
            return
        val details = product.value ?: return
        val offer = details.oneTimePurchaseOfferDetails ?: return
        val selection =
            BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details)
        offer.offerToken?.let { selection.setOfferToken(it) }
        val params =
            BillingFlowParams.newBuilder()
                .setProductDetailsParamsList(listOf(selection.build()))
                .build()
        if (
            client.launchBillingFlow(host, params).responseCode !=
                BillingClient.BillingResponseCode.OK
        )
            message.value = unavailable
    }

    fun close() {
        closed = true
        client.endConnection()
    }
}
