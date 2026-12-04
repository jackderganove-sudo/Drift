package com.jackderganove.drift

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class DriftApp : Application() {
    companion object {
        /** Survives the ViewModel, used for last-moment writes (session save in onStop). */
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }
}
