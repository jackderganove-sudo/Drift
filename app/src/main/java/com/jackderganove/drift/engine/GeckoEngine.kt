package com.jackderganove.drift.engine

import android.content.Context
import com.jackderganove.drift.BuildConfig
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings

/**
 * Exactly one GeckoRuntime per process. Created lazily from the Activity/ViewModel and NOT in
 * Application.onCreate, because Gecko's content processes also run the Application class.
 */
object GeckoEngine {
    @Volatile
    private var runtime: GeckoRuntime? = null

    fun runtime(context: Context): GeckoRuntime =
        runtime ?: synchronized(this) {
            runtime ?: create(context.applicationContext).also { runtime = it }
        }

    private fun create(context: Context): GeckoRuntime {
        val settings = GeckoRuntimeSettings.Builder()
            .aboutConfigEnabled(true)
            .consoleOutput(BuildConfig.DEBUG)
            .remoteDebuggingEnabled(BuildConfig.DEBUG)
            .extensionsProcessEnabled(true)
            .preferredColorScheme(GeckoRuntimeSettings.COLOR_SCHEME_DARK)
            .build()
        return GeckoRuntime.create(context, settings)
    }

    fun setDarkWebContent(context: Context, dark: Boolean?) {
        runtime(context).settings.setPreferredColorScheme(
            when (dark) {
                true -> GeckoRuntimeSettings.COLOR_SCHEME_DARK
                false -> GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
                null -> GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM
            },
        )
    }
}
