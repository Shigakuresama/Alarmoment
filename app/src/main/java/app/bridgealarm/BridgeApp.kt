package app.bridgealarm

import android.app.Application
import androidx.work.Configuration

class BridgeApp : Application(), Configuration.Provider {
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
    // Reserve low IDs for our Calendar jobs. WorkManager is only an indirect SDK dependency.
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setJobSchedulerJobIdRange(10000, 20000).build()
}
