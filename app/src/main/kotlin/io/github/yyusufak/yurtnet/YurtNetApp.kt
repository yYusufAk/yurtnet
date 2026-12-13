package io.github.yyusufak.yurtnet

import android.app.Application
import android.content.res.Configuration as ResConfiguration
import androidx.work.Configuration
import io.github.yyusufak.yurtnet.notify.QuotaNotifier
import io.github.yyusufak.yurtnet.service.StatusNotification
import io.github.yyusufak.yurtnet.update.UpdateNotification
import kotlinx.coroutines.flow.MutableStateFlow

/** [Configuration.Provider]: WorkManager is created on first use (the manifest removes its start-up initializer). */
class YurtNetApp : Application(), Configuration.Provider {
    /** Cheap to construct: everything inside is lazy, nothing heavy runs on the main thread here. */
    val container: AppContainer by lazy { AppContainer(this) }

    private var lastLocales: String? = null

    /** The current UI locale list; the widget's flow restarts on a change so a live widget session redraws in the new language. */
    val localeTag = MutableStateFlow("")

    override fun onCreate() {
        super.onCreate()
        lastLocales = resources.configuration.locales.toLanguageTags()
        localeTag.value = lastLocales.orEmpty()
    }

    /** A language change (the app's own picker or the system's) redraws the widget in the new language. */
    override fun onConfigurationChanged(newConfig: ResConfiguration) {
        super.onConfigurationChanged(newConfig)
        val locales = newConfig.locales.toLanguageTags()
        if (locales != lastLocales) {
            lastLocales = locales
            localeTag.value = locales
            // Channel names are stored by the system: register them again in the new language.
            QuotaNotifier.ensureChannel(this)
            StatusNotification.ensureChannels(this)
            UpdateNotification.ensureChannels(this)
            container.refreshWidget()
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()
}
