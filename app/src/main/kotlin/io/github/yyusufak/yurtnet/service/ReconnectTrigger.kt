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
 * acts again ([onUserConnect]: a successful Connect or profile switch). Merely opening the app is not such an action.
 *
 * The pause is also persisted ([persistPause]; set by Kes, cleared by [onUserConnect]) because the closed-app
 * login (AutoLoginWorker) runs without the app and must not log back in after Kes. A fresh process starts
 * unpaused in memory but asks the stored flag ([persistedPause], through [isPausedNow]) before anything logs in,
 * unless the user already acted in this process.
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

    /** Makes "the user acted" and the flag change together, so a stored value can never overwrite a fresh action. */
    private val lock = Any()

    /**
     * A passive sighting of the GSB network (refresh, start probe, a cold start of the app): starts the service
     * unless paused or off. It never lifts a pause, not even the one stored by an earlier process.
     */
    fun onGsbSeen() = startIfAllowed()

    /** The user logged in on purpose (Bağlan, profile switch): lifts the pause (also the stored one), then starts like [onGsbSeen]. */
    fun onUserConnect() {
        synchronized(lock) {
            userActed = true
            userPaused = false
        }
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

    /**
     * The pause as it stands now, for anything that is about to log in: the in-memory flag, or (when the user
     * has not acted in this process yet) the one stored by an earlier process, which is then adopted. The read
     * and the adoption happen under [writeLock], i.e. after a write already in flight, and the user's own
     * actions win over a stored value ([lock]). [unreadableMeansPaused]: what a failing read counts as; the
     * closed-app login passes true (no login on a doubt), the in-process default is "not paused".
     */
    suspend fun isPausedNow(unreadableMeansPaused: Boolean = false): Boolean {
        if (userPaused) return true
        if (userActed) return false
        return writeLock.withLock {
            var readable = true
            val stored = try {
                persistedPause()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                readable = false
                false
            }
            synchronized(lock) {
                if (!userActed && stored) userPaused = true // only a value that was really read is adopted
                userPaused || (!readable && unreadableMeansPaused && !userActed)
            }
        }
    }

    private fun startIfAllowed() {
        if (userPaused) return
        scope.launch {
            if (isPausedNow()) return@launch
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
        synchronized(lock) {
            userActed = true
            userPaused = true
        }
        savePause()
        stop()
    }
}
