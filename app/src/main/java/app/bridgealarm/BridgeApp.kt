package app.bridgealarm

import android.app.Application

class BridgeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        BridgeLanguage.refresh(this)
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        BridgeLanguage.refresh(this)
    }

    val bubbles by lazy { BubbleStore(this) }
    val engine by lazy { Engine(this) }
    val groups by lazy { GroupService(this) }
}
