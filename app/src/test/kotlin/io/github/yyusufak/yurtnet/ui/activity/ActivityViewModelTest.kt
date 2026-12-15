package io.github.yyusufak.yurtnet.ui.activity

import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.ActivityPage
import io.github.yyusufak.yurtnet.core.ActivityRow
import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.PortalApi
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.net.PortalGate
import java.time.LocalDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ActivityViewModelTest {

    @Before fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private class FakePortal(
        var page: ActivityPage? = null,
        var failWith: Exception? = null,
        var gate: PortalGate? = null,
        var wait: CompletableDeferred<Unit>? = null,
    ) : PortalApi {
        var activityCalls = 0
        var later: Map<Int, ActivityPage?> = emptyMap()
        val pagesAsked = mutableListOf<Int>()
        var gateBusyDuringCall = false
        override suspend fun state(): PortalState = PortalState.LoginRequired
        override suspend fun login(tc: String, password: String): LoginResult = LoginResult.Success
        override suspend fun logout(): Boolean = true
        override suspend fun takeOver(tc: String, password: String, confirmed: io.github.yyusufak.yurtnet.core.ActiveSession): io.github.yyusufak.yurtnet.core.TakeOverResult =
            io.github.yyusufak.yurtnet.core.TakeOverResult.EndFailed
        override suspend fun activitiesPage(page: Int): ActivityPage? {
            pagesAsked += page
            return later[page]
        }
        override suspend fun activities(): ActivityPage? {
            activityCalls++
            gateBusyDuringCall = gate?.busy?.value == true
            wait?.await()
            failWith?.let { throw it }
            return page
        }
    }

    private fun row(day: Int, down: Long, up: Long, sec: Long?) =
        ActivityRow(LocalDateTime.of(2026, 12, day, 10, 0), "Yurt", down, up, sec)

    private val newest = row(13, 1843, 111, 34_080)
    private val empty = row(12, 0, 0, 5)
    private val oldest = row(11, 50, 2, 600)
    private val page = ActivityPage(listOf(newest, empty, oldest), 1, 1)

    private fun vm(
        portal: PortalApi?,
        gate: PortalGate = PortalGate(),
        now: () -> Long = { 0L },
        changed: Flow<Unit> = emptyFlow(),
        onOpenSession: (LocalDateTime?) -> Unit = {},
    ) = ActivityViewModel(portal = { portal }, gate = gate, clock = now, portalChanged = changed, onOpenSession = onOpenSession)

    @Test fun loadsAndFilters() = runTest {
        val api = FakePortal(page = page)
        val vm = vm(api)
        vm.onOpen(); advanceUntilIdle()
        assertEquals(listOf(newest, oldest), vm.ui.value.rows)
        assertTrue(vm.ui.value.loaded)
        assertFalse(vm.ui.value.loading)
        assertNull(vm.ui.value.message)
        vm.setShowEmpty(true)
        assertEquals(listOf(newest, empty, oldest), vm.ui.value.rows)
        vm.setShowEmpty(false)
        assertEquals(listOf(newest, oldest), vm.ui.value.rows)
        assertEquals(1, api.activityCalls) // toggling never re-fetches
    }

    @Test fun openSessionBadgeOnNewestRowWithNullDuration() = runTest {
        val open = row(14, 0, 0, null)
        val vm = vm(FakePortal(page = ActivityPage(listOf(open, newest, empty), 1, 1)))
        vm.onOpen(); advanceUntilIdle()
        assertEquals(listOf(open, newest), vm.ui.value.rows) // open session stays despite 0/0
        assertEquals(open.loginTime, vm.ui.value.openSessionTime)
    }

    @Test fun openSessionTimeIsReportedAndDroppedWithThePortalSession() = runTest {
        val open = row(14, 0, 0, null)
        val seen = mutableListOf<LocalDateTime?>()
        val changed = MutableSharedFlow<Unit>()
        val vm = vm(FakePortal(page = ActivityPage(listOf(open, newest), 1, 1)), changed = changed, onOpenSession = { seen += it })
        runCurrent()
        vm.onOpen(); advanceUntilIdle()
        assertEquals(listOf<LocalDateTime?>(open.loginTime), seen)
        changed.emit(Unit); advanceUntilIdle()
        assertEquals(listOf(open.loginTime, null), seen) // the session changed: "connected since" is no longer known
    }

    @Test fun noBadgeWhenNewestHasDuration() = runTest {
        val vm = vm(FakePortal(page = page))
        vm.onOpen(); advanceUntilIdle()
        assertNull(vm.ui.value.openSessionTime)
    }

    @Test fun unparseablePageShowsSiteChangedAndKeepsRows() = runTest {
        val api = FakePortal(page = page)
        val vm = vm(api)
        vm.onOpen(); advanceUntilIdle()
        api.page = null
        vm.refresh(); advanceUntilIdle()
        assertEquals(R.string.msg_site_changed, vm.ui.value.message)
        assertEquals(2, vm.ui.value.rows.size)
        assertFalse(vm.ui.value.loading)
    }

    @Test fun notOnGsbMakesNoCall() = runTest {
        val vm = vm(null)
        vm.onOpen(); advanceUntilIdle()
        assertEquals(R.string.msg_not_on_gsb, vm.ui.value.message)
        assertTrue(vm.ui.value.loaded)
        assertFalse(vm.ui.value.loading)
    }

    @Test fun exceptionBecomesMessage() = runTest {
        val vm = vm(FakePortal(failWith = IllegalStateException("boom")))
        vm.onOpen(); advanceUntilIdle()
        assertEquals(R.string.msg_activity_failed, vm.ui.value.message)
        assertFalse(vm.ui.value.loading)
    }

    @Test fun successClearsEarlierMessage() = runTest {
        val api = FakePortal(failWith = IllegalStateException("x"))
        val vm = vm(api)
        vm.onOpen(); advanceUntilIdle()
        api.failWith = null; api.page = page
        vm.refresh(); advanceUntilIdle()
        assertNull(vm.ui.value.message)
        assertEquals(2, vm.ui.value.rows.size)
    }

    @Test fun fetchRunsInsideGate() = runTest {
        val gate = PortalGate()
        val api = FakePortal(page = page, gate = gate)
        val vm = vm(api, gate)
        vm.onOpen(); advanceUntilIdle()
        assertTrue(api.gateBusyDuringCall)
        assertFalse(gate.busy.value)
    }

    @Test fun waitsForGateInsteadOfDropping() = runTest {
        val gate = PortalGate()
        val api = FakePortal(page = page)
        val hold = CompletableDeferred<Unit>()
        val holder = launch { gate.withPortal { hold.await() } }
        runCurrent()
        val vm = vm(api, gate)
        vm.onOpen(); runCurrent()
        assertEquals(0, api.activityCalls)
        assertTrue(vm.ui.value.loading)
        hold.complete(Unit); advanceUntilIdle()
        holder.cancel()
        assertEquals(1, api.activityCalls)
        assertEquals(2, vm.ui.value.rows.size)
    }

    @Test fun doubleRefreshFetchesOnce() = runTest {
        val api = FakePortal(page = page, wait = CompletableDeferred())
        val vm = vm(api)
        vm.refresh(); vm.refresh(); runCurrent()
        api.wait!!.complete(Unit); advanceUntilIdle()
        assertEquals(1, api.activityCalls)
    }

    @Test fun onOpenSkipsFreshDataButRefreshForces() = runTest {
        var t = 0L
        val api = FakePortal(page = page)
        val vm = vm(api, now = { t })
        vm.onOpen(); advanceUntilIdle()
        t = 10_000
        vm.onOpen(); advanceUntilIdle()
        assertEquals(1, api.activityCalls)
        vm.refresh(); advanceUntilIdle()
        assertEquals(2, api.activityCalls)
        t = 10_000 + 61_000
        vm.onOpen(); advanceUntilIdle()
        assertEquals(3, api.activityCalls)
    }

    @Test fun emptyPageIsLoadedWithNoRows() = runTest {
        val vm = vm(FakePortal(page = ActivityPage(emptyList(), 1, 1)))
        vm.onOpen(); advanceUntilIdle()
        assertTrue(vm.ui.value.loaded)
        assertTrue(vm.ui.value.rows.isEmpty())
        assertNull(vm.ui.value.message)
    }

    @Test fun portalChangeDropsRowsAndForcesRefetchOnNextOpen() = runTest {
        val changed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val api = FakePortal(page = page)
        val vm = vm(api, now = { 1_000 }, changed = changed)
        runCurrent()
        vm.onOpen(); advanceUntilIdle()
        assertEquals(2, vm.ui.value.rows.size)
        changed.tryEmit(Unit); runCurrent()
        assertTrue(vm.ui.value.rows.isEmpty())
        assertNull(vm.ui.value.openSessionTime)
        assertFalse(vm.ui.value.loaded)
        vm.onOpen(); advanceUntilIdle() // same instant: would be "fresh" without the change
        assertEquals(2, api.activityCalls)
        assertEquals(2, vm.ui.value.rows.size)
    }

    @Test fun fetchInFlightDuringPortalChangeIsDiscarded() = runTest {
        val changed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val api = FakePortal(page = page, wait = CompletableDeferred())
        val vm = vm(api, changed = changed)
        runCurrent()
        vm.refresh(); runCurrent()
        changed.tryEmit(Unit); runCurrent()
        api.wait!!.complete(Unit); advanceUntilIdle()
        assertTrue(vm.ui.value.rows.isEmpty()) // old profile's rows never show up
        assertFalse(vm.ui.value.loading)
        assertFalse(vm.ui.value.loaded)
    }

    @Test fun emptyStateOnlyWithoutMessage() {
        assertTrue(ActivityUiState(loaded = true).showEmptyState)
        assertFalse(ActivityUiState(loaded = true, message = R.string.msg_site_changed).showEmptyState)
        assertFalse(ActivityUiState(loaded = false).showEmptyState)
        assertFalse(ActivityUiState(loaded = true, rows = listOf(row(1, 1, 1, 1))).showEmptyState)
    }

    @Test fun loadMoreAppendsTheNextPageAndStopsAtTheLast() = runTest {
        val older = row(5, 100, 10, 600)
        val oldest = row(4, 50, 5, 300)
        val api = FakePortal(page = ActivityPage(listOf(newest, oldest), 1, 3, 22))
        api.later = mapOf(1 to ActivityPage(listOf(older), 2, 3, 22), 2 to ActivityPage(listOf(row(3, 1, 1, 60)), 3, 3, 22))
        val vm = vm(api)
        vm.onOpen(); advanceUntilIdle()
        assertTrue(vm.ui.value.hasMore)
        assertEquals(22, vm.ui.value.total)
        vm.loadMore(); advanceUntilIdle()
        assertEquals(listOf(newest, oldest, older), vm.ui.value.rows)
        assertTrue(vm.ui.value.hasMore)
        vm.loadMore(); advanceUntilIdle()
        assertEquals(4, vm.ui.value.rows.size)
        assertFalse(vm.ui.value.hasMore)
        vm.loadMore(); advanceUntilIdle() // nothing left: no request
        assertEquals(listOf(1, 2), api.pagesAsked)
    }

    @Test fun refreshStartsOverFromThePageOne() = runTest {
        val api = FakePortal(page = ActivityPage(listOf(newest), 1, 2, 12))
        api.later = mapOf(1 to ActivityPage(listOf(oldest), 2, 2, 12))
        val vm = vm(api)
        vm.onOpen(); advanceUntilIdle()
        vm.loadMore(); advanceUntilIdle()
        assertEquals(2, vm.ui.value.rows.size)
        vm.refresh(); advanceUntilIdle()
        assertEquals(listOf(newest), vm.ui.value.rows)
        assertTrue(vm.ui.value.hasMore)
    }

    @Test fun failedLoadMoreKeepsWhatIsShownAndSaysSo() = runTest {
        val api = FakePortal(page = ActivityPage(listOf(newest), 1, 2, 12))
        api.later = mapOf(1 to null)
        val vm = vm(api)
        vm.onOpen(); advanceUntilIdle()
        vm.loadMore(); advanceUntilIdle()
        assertEquals(listOf(newest), vm.ui.value.rows)
        assertEquals(R.string.msg_activity_failed, vm.ui.value.message)
        assertFalse(vm.ui.value.loadingMore)
        assertTrue(vm.ui.value.hasMore) // can be tried again
    }
}
