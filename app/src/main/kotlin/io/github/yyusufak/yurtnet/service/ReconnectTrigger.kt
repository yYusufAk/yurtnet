package io.github.yyusufak.yurtnet.service

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Decides when the reconnect service runs. The service only runs while the app has seen the GSB network
 * ([onGsbConfirmed]: app open or Connect) and the setting is on. A deliberate disconnect ([onUserDisconnect])
 * stops it and keeps it off until the next [onGsbConfirmed]; that flag lives in memory only, so a new process
 * starts unpaused.
 */
class ReconnectTrigger(
    private val autoReconnect: suspend () -> Boolean,
    private val start: () -> Unit,
    private val stop: () -> Unit,
    private val scope: CoroutineScope,
) {
    @Volatile
    var userPaused: Boolean = false
        private set

    /** The app is on the GSB network (the user opened it or tapped Connect): resume and start if allowed. */
    fun onGsbConfirmed() {
        userPaused = false
        scope.launch {
            val enabled = try {
                autoReconnect()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                true // an unreadable setting falls back to its default: on
            }
            if (enabled && !userPaused) start()
        }
    }

    /** The user tapped Disconnect: stop the service and do not log back in on our own. */
    fun onUserDisconnect() {
        userPaused = true
        stop()
    }
}
