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
import io.github.yyusufak.yurtnet.data.AppSettings
import io.github.yyusufak.yurtnet.data.CredentialLock
import io.github.yyusufak.yurtnet.data.KeystoreCrypto
import io.github.yyusufak.yurtnet.data.PrefsCookieStore
import io.github.yyusufak.yurtnet.data.ProfileRepository
import io.github.yyusufak.yurtnet.data.StateCache
import io.github.yyusufak.yurtnet.data.ThemeSettings
import io.github.yyusufak.yurtnet.net.ConnectivityProbe
import io.github.yyusufak.yurtnet.net.GsbDetector
import io.github.yyusufak.yurtnet.net.PortalGate
import io.github.yyusufak.yurtnet.net.WifiNetworks
import io.github.yyusufak.yurtnet.service.ProbeSample
import io.github.yyusufak.yurtnet.service.ReconnectService
import io.github.yyusufak.yurtnet.service.ReconnectTrigger
import io.github.yyusufak.yurtnet.service.StatusNotification
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async

/** Hand-wired dependencies, one per process. Every member is lazy so nothing heavy happens at app start. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Every sequence of portal requests runs inside this, app-wide (home, profile switch, later the service). */
    val portalGate = PortalGate()

    /** Emitted when the portal session or the selected profile was changed behind the home screen's back. */
    val portalChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Emitted by the home screen after a connect or disconnect: the portal's activity list has a new row. */
    val sessionChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    val cookies: PrefsCookieStore by lazy { PrefsCookieStore(appContext) }

    private val dataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            scope = scope,
            produceFile = { appContext.preferencesDataStoreFile("state") },
        )
    }
    val stateCache: StateCache by lazy { StateCache(dataStore) }
    val themeSettings: ThemeSettings by lazy { ThemeSettings(dataStore) }
    val appSettings: AppSettings by lazy { AppSettings(dataStore) }

    /** Profiles whose password the portal refused; the reconnect service never logs in with them. */
    val credentialLock: CredentialLock by lazy { CredentialLock(dataStore) }

    /** One entry per connectivity probe of the reconnect service; the quality history (Task 15) collects it. */
    val probeSamples = MutableSharedFlow<ProbeSample>(extraBufferCapacity = 64)

    /** Starts and stops the reconnect service; remembers a deliberate disconnect. */
    val reconnectTrigger: ReconnectTrigger by lazy {
        ReconnectTrigger(
            autoReconnect = { appSettings.autoReconnect.first() },
            start = { ReconnectService.start(appContext) },
            stop = { ReconnectService.stop(appContext) },
            scope = scope,
        )
    }

    /** True until the first Activity of this process asked: the cold-start GSB check runs once per process. */
    val coldStartPending = java.util.concurrent.atomic.AtomicBoolean(true)

    /** Any login (service, Connect, profile switch) was refused for a wrong password. */
    suspend fun onWrongCredentials(profileId: String) = credentialLock.lock(profileId)

    /**
     * A manual login worked: lift the profile's lock and its notification, and (re)start auto-reconnect, which
     * the user's own Connect also un-pauses (passive sightings never do).
     */
    suspend fun onLoginSucceeded(profileId: String) {
        credentialLock.clear(profileId)
        StatusNotification.cancelWrongPassword(appContext)
        reconnectTrigger.onUserConnect()
    }

    /** The profile was deleted, or (Task 12) its credentials were edited: its lock no longer applies. */
    suspend fun clearCredentialLock(profileId: String) {
        credentialLock.clear(profileId)
        StatusNotification.cancelWrongPassword(appContext)
    }

    val wifi: WifiNetworks by lazy {
        WifiNetworks(appContext.getSystemService(ConnectivityManager::class.java))
    }
    val gsbDetector: GsbDetector by lazy { GsbDetector(wifi) }
    val connectivityProbe: ConnectivityProbe by lazy { ConnectivityProbe(wifi, gsbDetector, cookies) }

    // ProfileRepository reads and decrypts its file in its constructor: build it on the IO dispatcher.
    private val profilesDeferred: Deferred<ProfileRepository> by lazy {
        scope.async {
            ProfileRepository(File(appContext.filesDir, "profiles.bin"), KeystoreCrypto())
        }
    }

    suspend fun profiles(): ProfileRepository = profilesDeferred.await()

    /** A portal client bound to the GSB Wi-Fi network, or null when no Wi-Fi network reaches the portal. */
    val portal: suspend () -> PortalApi? = {
        gsbDetector.gsbNetwork()?.let { network ->
            // Shares pool and dispatcher with the cached per-network client; a failed request drops the
            // remembered GSB network so the next call re-detects.
            val http = wifi.httpFor(network).newBuilder()
                .addInterceptor { chain ->
                    try {
                        chain.proceed(chain.request())
                    } catch (e: IOException) {
                        gsbDetector.invalidate(network)
                        throw e
                    }
                }
                .build()
            PortalClient(http, cookies)
        }
    }
}
