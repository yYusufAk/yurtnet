package io.github.yyusufak.yurtnet.service

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Decides when the reconnect service runs. The service only runs while the app has seen the GSB network and the
 * setting is on. Passive sightings ([onGsbSeen]: start probe, refreshes) only start it when the user has not
 * disconnected on purpose. A deliberate disconnect ([onUserDisconnect]) stops it and keeps it off until the user
 * acts again ([onUserConnect]: a successful Connect or profile switch, or a fresh app process). The pause flag
 * lives in memory only, so a new process starts unpaused.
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

    /** A passive sighting of the GSB network (refresh, start probe): starts the service unless paused or off. */
    fun onGsbSeen() = startIfAllowed()

    /** The user logged in on purpose (or opened the app on GSB): lifts a pause, then starts like [onGsbSeen]. */
    fun onUserConnect() {
        userPaused = false
        startIfAllowed()
    }

    private fun startIfAllowed() {
        if (userPaused) return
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
