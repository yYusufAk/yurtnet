package io.github.yyusufak.yurtnet.ui.activity

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.ActivityPage
import io.github.yyusufak.yurtnet.core.ActivityRow
import io.github.yyusufak.yurtnet.core.PortalApi
import io.github.yyusufak.yurtnet.core.visibleActivities
import io.github.yyusufak.yurtnet.net.PortalGate
import java.time.LocalDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ActivityUiState(
    /** What the list shows: the fetched rows after the empty-row filter. */
    val rows: List<ActivityRow> = emptyList(),
    val showEmpty: Boolean = false,
    /** Login time of the still-open session (newest row without duration), if any. */
    val openSessionTime: LocalDateTime? = null,
    val loading: Boolean = false,
    /** A fetch finished at least once (successfully or not), so the empty state may be shown. */
    val loaded: Boolean = false,
    @StringRes val message: Int? = null,
) {
    /** "Nothing to show" only for a successful empty list, never next to an error banner. */
    val showEmptyState: Boolean get() = loaded && rows.isEmpty() && message == null
}

/** Implicit loads (screen opened again) reuse data younger than this; the refresh button always fetches. */
private const val FRESH_MS = 60_000L

/**
 * The portal's recent-activity list. Every fetch costs portal work, so it loads when the screen opens (unless
 * the last result is fresh) and on an explicit [refresh]; it never polls. The site only returns the last 10
 * records, so there is no paging. [portal] is null when we are not on the GSB Wi-Fi: then no request is made.
 * The fetch runs inside [gate] and waits for it, like every other user-visible portal action.
 * [portalChanged] emits when the portal session or the profile changed (switch, connect, disconnect): what is
 * shown belongs to the old session, so it is dropped and the next open fetches again.
 */
class ActivityViewModel(
    private val portal: suspend () -> PortalApi?,
    private val gate: PortalGate = PortalGate(),
    private val clock: () -> Long = System::currentTimeMillis,
    portalChanged: Flow<Unit> = emptyFlow(),
    /** Told the login time of the still-open session after every fetch (null when dropped): the home screen's "connected since". */
    private val onOpenSession: (LocalDateTime?) -> Unit = {},
) : ViewModel() {

    private val _ui = MutableStateFlow(ActivityUiState())
    val ui: StateFlow<ActivityUiState> = _ui.asStateFlow()

    private var allRows: List<ActivityRow> = emptyList()
    private var fetchJob: Job? = null
    private var lastFetchMs: Long? = null

    /** Bumped when the portal session changes; a fetch that started before that must not publish its result. */
    private var generation = 0

    init {
        viewModelScope.launch { portalChanged.collect { invalidate() } }
    }

    private fun invalidate() {
        generation++
        allRows = emptyList()
        lastFetchMs = null
        _ui.update { it.copy(rows = emptyList(), openSessionTime = null, message = null, loaded = false) }
        onOpenSession(null)
    }

    /** Called whenever the screen enters composition: loads unless data from the last minute is at hand. */
    fun onOpen() {
        val last = lastFetchMs
        if (last != null && clock() - last < FRESH_MS) return
        refresh()
    }

    fun refresh() {
        if (fetchJob?.isActive == true) return // double taps must not queue two fetches
        val started = generation
        _ui.update { it.copy(loading = true) }
        // Lazy so `fetchJob` is set before the body can run (Main.immediate may run it to completion at once).
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                fetch(started)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(message = R.string.msg_activity_failed) }
            } finally {
                _ui.update { it.copy(loading = false, loaded = it.loaded || started == generation) }
            }
        }
        fetchJob = job
        job.start()
    }

    fun setShowEmpty(show: Boolean) {
        _ui.update { it.copy(showEmpty = show, rows = visibleActivities(allRows, show)) }
    }

    private suspend fun fetch(started: Int) {
        val result = gate.withPortal {
            val api = portal()
            if (api == null) Fetched.NotOnGsb else Fetched.Page(api.activities())
        }
        if (started != generation) return // the session changed while we fetched: this belongs to the old one
        val page = when (result) {
            Fetched.NotOnGsb -> {
                _ui.update { it.copy(message = R.string.msg_not_on_gsb) }
                return
            }
            is Fetched.Page -> result.page
        }
        if (page == null) {
            _ui.update { it.copy(message = R.string.msg_site_changed) }
            return
        }
        lastFetchMs = clock() // only a good result counts as fresh
        allRows = page.rows
        val newest = page.rows.maxByOrNull { it.loginTime }
        val open = newest?.takeIf { r -> r.durationSec == null }?.loginTime
        _ui.update {
            it.copy(
                rows = visibleActivities(page.rows, it.showEmpty),
                openSessionTime = open,
                message = null,
            )
        }
        onOpenSession(open)
    }

    private sealed interface Fetched {
        data object NotOnGsb : Fetched
        data class Page(val page: ActivityPage?) : Fetched
    }
}
