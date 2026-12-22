package app.bridgealarm

import android.app.Application

class BridgeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Appearance.restore(this)
        BridgeLanguage.refresh(this)
        // Off the main thread: a force stop is only visible when the app starts again.
        Thread({ CheatDetector.checkOnStart(this) }, "accountability").start()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        BridgeLanguage.refresh(this)
    }

    val bubbles by lazy { BubbleStore(this) }
    val engine by lazy { Engine(this) }
    val groups by lazy { GroupService(this) }
}
