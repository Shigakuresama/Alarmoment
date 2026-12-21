package app.bridgealarm

import org.junit.Assert.*
import org.junit.Test

class GuardWindowClassifierTest {
    private val own = "app.bridgealarm.dev"

    private fun classify(pkg: String, cls: String = "", vararg texts: String) =
        GuardWindowClassifier.classify(pkg, cls, texts.toList(), own)

    @Test
    fun ownAppAndBlankWindowsAreAllowed() {
        assertEquals(GuardAction.ALLOW, classify(own, "app.bridgealarm.RingActivity"))
        assertEquals(GuardAction.ALLOW, classify(""))
    }

    @Test
    fun emergencyCallsAreAlwaysAllowed() {
        for (pkg in GuardWindowClassifier.emergencyPackages)
            assertEquals(pkg, GuardAction.ALLOW, classify(pkg, "Anything", "Power off"))
        // The power menu's own Emergency button wins over the power menu.
        assertEquals(
            GuardAction.ALLOW,
            classify("com.android.systemui", "GlobalActionsDialogLite", "Power off", "Emergency"),
        )
        assertEquals(GuardAction.ALLOW, classify("com.example.launcher", "", "Llamada de emergencia"))
        assertEquals(GuardAction.ALLOW, classify("com.android.systemui", "", "SOS"))
        assertEquals(GuardAction.ALLOW, classify("com.example.app", "", "Call 911"))
        assertEquals(GuardAction.ALLOW, classify("com.example.app", "", "Llamar al 112"))
    }

    @Test
    fun shortEmergencyTokensOnlyMatchWholeWords() {
        assertEquals(
            GuardAction.REOPEN_LOCK,
            classify("com.example.notes", "", "Sostener la taza", "Order 91122"),
        )
    }

    @Test
    fun powerMenusAreDismissedOnEveryBrand() {
        assertEquals(
            GuardAction.DISMISS_POWER_MENU,
            classify("com.android.systemui", "com.android.systemui.globalactions.GlobalActionsDialogLite"),
        )
        assertEquals(
            GuardAction.DISMISS_POWER_MENU,
            classify("com.samsung.android.globalactions", "", "Power off", "Restart"),
        )
        assertEquals(
            GuardAction.DISMISS_POWER_MENU,
            classify("com.android.systemui", "android.app.Dialog", "Apagar", "Reiniciar"),
        )
        assertEquals(
            GuardAction.DISMISS_POWER_MENU,
            classify("com.miui.securitycenter", "com.miui.powermenu.PowerMenuActivity"),
        )
        assertEquals(GuardAction.DISMISS_POWER_MENU, classify("com.motorola.systemui", "", "Shut down"))
    }

    @Test
    fun settingsThatWouldRemoveOrStopAlarmomentAreDismissed() {
        assertEquals(
            GuardAction.DISMISS_EVASION_SETTINGS,
            classify("com.android.settings", "SubSettings", "Alarmoment", "Force stop", "Uninstall"),
        )
        assertEquals(
            GuardAction.DISMISS_EVASION_SETTINGS,
            classify("com.android.settings", "", "Alarmoment", "Forzar detención"),
        )
        assertEquals(
            GuardAction.DISMISS_EVASION_SETTINGS,
            classify(
                "com.google.android.packageinstaller",
                "com.android.packageinstaller.UninstallerActivity",
                "Do you want to uninstall this app?",
            ),
        )
        assertEquals(
            GuardAction.DISMISS_EVASION_SETTINGS,
            classify("com.android.settings", "", "Alarmoment Accountability Guard", "Accessibility"),
        )
        assertEquals(
            GuardAction.DISMISS_EVASION_SETTINGS,
            classify("com.android.settings", "DeviceAdminAdd", "Alarmoment"),
        )
    }

    @Test
    fun ourOwnPermissionPromptIsNeverDismissed() {
        assertEquals(
            GuardAction.ALLOW,
            classify(
                "com.google.android.permissioncontroller",
                "com.android.permissioncontroller.permission.ui.GrantPermissionsActivity",
                "Allow Alarmoment to take pictures?",
            ),
        )
    }

    @Test
    fun otherSettingsAndAppsBringTheLockBack() {
        assertEquals(GuardAction.REOPEN_LOCK, classify("com.android.settings", "", "Wi-Fi"))
        assertEquals(GuardAction.REOPEN_LOCK, classify("com.google.android.apps.nexuslauncher"))
        assertEquals(GuardAction.REOPEN_LOCK, classify("com.example.video", "", "Play"))
    }

    @Test
    fun keyboardsAndTheSystemShadeAreLeftAlone() {
        assertEquals(GuardAction.ALLOW, classify("com.google.android.inputmethod.latin"))
        assertEquals(GuardAction.ALLOW, classify("com.samsung.android.honeyboard"))
        assertEquals(GuardAction.ALLOW, classify("com.android.systemui", "", "Wi-Fi", "Bluetooth"))
    }
}
