package io.github.yyusufak.yurtnet

import android.app.Application
import androidx.work.Configuration

/** [Configuration.Provider]: WorkManager is created on first use (the manifest removes its start-up initializer). */
class YurtNetApp : Application(), Configuration.Provider {
    /** Cheap to construct: everything inside is lazy, nothing heavy runs on the main thread here. */
    val container: AppContainer by lazy { AppContainer(this) }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()
}
