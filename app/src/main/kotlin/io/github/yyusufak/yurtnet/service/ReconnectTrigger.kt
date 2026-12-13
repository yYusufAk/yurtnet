package io.github.yyusufak.yurtnet.service

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Decides when the reconnect service runs. The service only runs while the app has seen the GSB network and the
 * setting is on. Passive sightings ([onGsbSeen]: start probe, refreshes) only start it when the user has not
 * disconnected on purpose. A deliberate disconnect ([onUserDisconnect]) stops it and keeps it off until the user
 * acts again ([onUserConnect]: a successful Connect or profile switch, or a fresh app process).
 *
 * The pause is also persisted ([persistPause]; set by Kes, cleared by [onUserConnect]) because the closed-app
 * login (AutoLoginWorker) runs without the app and must not log back in after Kes. A fresh process still starts
 * unpaused in memory (the user opening the app is an action), but a passive sighting reads the stored flag first
 * ([persistedPause]) unless the user already acted in this process.
 */
class ReconnectTrigger(
    private val autoReconnect: suspend () -> Boolean,
    private val start: () -> Unit,
    private val stop: () -> Unit,
    private val scope: CoroutineScope,
    /** Stores the pause flag; failures are ignored (the in-memory flag still holds in this process). */
    private val persistPause: suspend (Boolean) -> Unit = {},
    private val persistedPause: suspend () -> Boolean = { false },
) {
    @Volatile
    var userPaused: Boolean = false
        private set

    /** Set by the first explicit user action of this process: from then on the in-memory flag is the truth. */
    @Volatile
    private var userActed = false

    private val writeLock = Mutex()

    /** A passive sighting of the GSB network (refresh, start probe): starts the service unless paused or off. */
    fun onGsbSeen() = startIfAllowed()

    /** The user logged in on purpose (or opened the app on GSB): lifts a pause, then starts like [onGsbSeen]. */
    fun onUserConnect() {
        userActed = true
        userPaused = false
        savePause()
        startIfAllowed()
    }

    /** Writes the current in-memory value, so whichever of two quick writes runs last stores the latest one. */
    private fun savePause() {
        scope.launch {
            writeLock.withLock {
                try {
                    persistPause(userPaused)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Not persisted: only the closed-app login would miss the pause.
                }
            }
        }
    }

    private suspend fun pausedByAnEarlierProcess(): Boolean {
        if (userActed) return false
        val stored = try {
            persistedPause()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
        if (stored && !userActed) userPaused = true
        return stored && !userActed
    }

    private fun startIfAllowed() {
        if (userPaused) return
        scope.launch {
            if (pausedByAnEarlierProcess()) return@launch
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
        userActed = true
        userPaused = true
        savePause()
        stop()
    }
}
