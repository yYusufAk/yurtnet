package io.github.yyusufak.yurtnet

import android.content.Context
import android.net.ConnectivityManager
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import io.github.yyusufak.yurtnet.core.PortalApi
import io.github.yyusufak.yurtnet.core.PortalClient
import io.github.yyusufak.yurtnet.data.KeystoreCrypto
import io.github.yyusufak.yurtnet.data.PrefsCookieStore
import io.github.yyusufak.yurtnet.data.ProfileRepository
import io.github.yyusufak.yurtnet.data.StateCache
import io.github.yyusufak.yurtnet.net.ConnectivityProbe
import io.github.yyusufak.yurtnet.net.GsbDetector
import io.github.yyusufak.yurtnet.net.WifiNetworks
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async

/** Hand-wired dependencies, one per process. Every member is lazy so nothing heavy happens at app start. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val cookies: PrefsCookieStore by lazy { PrefsCookieStore(appContext) }

    private val dataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            scope = scope,
            produceFile = { appContext.preferencesDataStoreFile("state") },
        )
    }
    val stateCache: StateCache by lazy { StateCache(dataStore) }

    val wifi: WifiNetworks by lazy {
        WifiNetworks(appContext.getSystemService(ConnectivityManager::class.java))
    }
    val gsbDetector: GsbDetector by lazy { GsbDetector(wifi) }
    val connectivityProbe: ConnectivityProbe by lazy { ConnectivityProbe(wifi, cookies) }

    // ProfileRepository reads and decrypts its file in its constructor: build it on the IO dispatcher.
    private val profilesDeferred: Deferred<ProfileRepository> by lazy {
        scope.async {
            ProfileRepository(File(appContext.filesDir, "profiles.bin"), KeystoreCrypto())
        }
    }

    suspend fun profiles(): ProfileRepository = profilesDeferred.await()

    /** A portal client bound to the GSB Wi-Fi network, or null when no Wi-Fi network reaches the portal. */
    val portal: suspend () -> PortalApi? = {
        gsbDetector.gsbNetwork()?.let { PortalClient(wifi.httpFor(it), cookies) }
    }
}
