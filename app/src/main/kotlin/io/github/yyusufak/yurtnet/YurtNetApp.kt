package io.github.yyusufak.yurtnet

import android.app.Application

class YurtNetApp : Application() {
    /** Cheap to construct: everything inside is lazy, nothing heavy runs on the main thread here. */
    val container: AppContainer by lazy { AppContainer(this) }
}
