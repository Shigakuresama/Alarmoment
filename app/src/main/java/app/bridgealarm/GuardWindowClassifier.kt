package app.bridgealarm

enum class GuardAction {
    ALLOW,
    REOPEN_LOCK,
    DISMISS_POWER_MENU,
    DISMISS_EVASION_SETTINGS,
}

/**
 * Decides what the optional Accountability Guard does with the window in front, while a strict
 * lock is on. Pure, so every rule is unit-tested. Emergency calls always win.
 */
internal object GuardWindowClassifier {
    val emergencyPackages =
        setOf(
            "com.android.emergency",
            "com.android.phone",
            "com.android.server.telecom",
            "com.google.android.dialer",
            "com.samsung.android.dialer",
            "com.android.dialer",
        )

    private val emergencyWords = listOf("emergency", "emergencia")
    // Short tokens count only as whole words: "sos" must not match "sostener".
    private val emergencyTokens = Regex("""(^|[^\p{L}\p{N}])(sos|911|112)($|[^\p{L}\p{N}])""")

    private val systemUi = setOf("com.android.systemui")

    // OEM power menus: SystemUI's GlobalActionsDialog and the Samsung, Xiaomi, Motorola, Oppo
    // and Vivo overlays that replace it.
    private val powerPackages =
        setOf(
            "com.android.systemui",
            "com.samsung.android.globalactions",
            "com.samsung.android.app.globalactions",
            "com.miui.securitycenter",
            "com.android.systemui.globalactions",
            "com.motorola.systemui",
            "com.oplus.systemui",
            "com.coloros.systemui",
            "com.vivo.systemui",
        )
    private val powerClassHints =
        listOf("globalactions", "powermenu", "poweroff", "shutdown", "powerdialog", "restartdialog")
    private val powerTexts =
        listOf(
            "power off",
            "shut down",
            "switch off",
            "restart",
            "reboot",
            "apagar",
            "reiniciar",
        )

    private val settingsPackages =
        setOf(
            "com.android.settings",
            "com.samsung.android.settings",
            "com.miui.securitycenter",
            "com.coloros.safecenter",
            "com.oplus.safecenter",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.samsung.android.packageinstaller",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.samsung.accessibility",
            "com.google.android.marvin.talkback",
        )
    private val evasionClassHints =
        listOf(
            "uninstall",
            "installedappdetails",
            "appinfo",
            "deviceadminadd",
            "deviceadminsettings",
            "accessibilitysettings",
            "toggleaccessibilityservice",
            "accessibilitydetailssettings",
        )
    private val evasionTexts =
        listOf(
            "force stop",
            "forzar detención",
            "forzar detencion",
            "forzar cierre",
            "uninstall",
            "desinstalar",
            "clear storage",
            "clear data",
            "borrar almacenamiento",
            "borrar datos",
            "accessibility",
            "accesibilidad",
            "device admin",
            "administrador del dispositivo",
            "disable",
            "desactivar",
        )
    private val appLabels = listOf("alarmoment")

    // Asking for camera access from our own challenge must never be dismissed.
    private val permissionPrompt = listOf("grantpermissions", "permissionrequest")

    private fun isKeyboard(pkg: String) =
        listOf("inputmethod", "keyboard", "honeyboard", "swiftkey", "gboard").any { it in pkg }

    fun isEmergency(packageName: String, texts: List<String>): Boolean {
        if (packageName in emergencyPackages) return true
        return texts.any { raw ->
            val text = raw.lowercase()
            emergencyWords.any { it in text } || emergencyTokens.containsMatchIn(text)
        }
    }

    fun classify(
        packageName: String,
        className: String,
        texts: List<String>,
        ownPackage: String,
    ): GuardAction {
        val pkg = packageName.lowercase()
        val cls = className.lowercase()
        if (pkg.isBlank() || packageName == ownPackage) return GuardAction.ALLOW
        if (isEmergency(packageName, texts)) return GuardAction.ALLOW
        if (isKeyboard(pkg)) return GuardAction.ALLOW
        val lower = texts.map { it.lowercase() }
        fun mentions(words: List<String>) = lower.any { text -> words.any { it in text } }
        // 1. Power menu.
        val powerClass = powerClassHints.any { it in cls }
        if (powerClass || (pkg in powerPackages && mentions(powerTexts)))
            return GuardAction.DISMISS_POWER_MENU
        // 2. Settings that could remove, stop or disable Alarmoment.
        if (pkg in settingsPackages || "packageinstaller" in pkg) {
            if (permissionPrompt.any { it in cls }) return GuardAction.ALLOW
            val aboutUs = mentions(appLabels)
            if (aboutUs && (mentions(evasionTexts) || evasionClassHints.any { it in cls }))
                return GuardAction.DISMISS_EVASION_SETTINGS
            if ("uninstall" in cls) return GuardAction.DISMISS_EVASION_SETTINGS
            return GuardAction.REOPEN_LOCK
        }
        // The lock screen, notification shade and quick settings belong to the system.
        if (pkg in systemUi) return GuardAction.ALLOW
        // Home screen or any other app.
        return GuardAction.REOPEN_LOCK
    }
}
