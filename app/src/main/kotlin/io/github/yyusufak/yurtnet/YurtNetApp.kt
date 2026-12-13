package io.github.yyusufak.yurtnet

import android.app.Application
import android.content.res.Configuration as ResConfiguration
import androidx.work.Configuration

/** [Configuration.Provider]: WorkManager is created on first use (the manifest removes its start-up initializer). */
class YurtNetApp : Application(), Configuration.Provider {
    /** Cheap to construct: everything inside is lazy, nothing heavy runs on the main thread here. */
    val container: AppContainer by lazy { AppContainer(this) }

    private var lastLocales: String? = null

    override fun onCreate() {
        super.onCreate()
        lastLocales = resources.configuration.locales.toLanguageTags()
    }

    /** A language change (the app's own picker or the system's) redraws the widget in the new language. */
    override fun onConfigurationChanged(newConfig: ResConfiguration) {
        super.onConfigurationChanged(newConfig)
        val locales = newConfig.locales.toLanguageTags()
        if (locales != lastLocales) {
            lastLocales = locales
            container.refreshWidget()
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()
}
