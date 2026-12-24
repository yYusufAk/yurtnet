package io.github.yyusufak.yurtnet.ui.leave

import androidx.lifecycle.viewModelScope
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.BizApi
import io.github.yyusufak.yurtnet.core.BizCity
import io.github.yyusufak.yurtnet.core.BizResult
import io.github.yyusufak.yurtnet.core.BizSession
import io.github.yyusufak.yurtnet.core.Leave
import io.github.yyusufak.yurtnet.core.LeaveAddress
import io.github.yyusufak.yurtnet.core.LeaveDays
import io.github.yyusufak.yurtnet.core.LeaveMode
import io.github.yyusufak.yurtnet.core.LeaveRange
import io.github.yyusufak.yurtnet.core.LeaveRequest
import io.github.yyusufak.yurtnet.core.LeaveStatus
import io.github.yyusufak.yurtnet.core.Student
import io.github.yyusufak.yurtnet.data.Crypto
import io.github.yyusufak.yurtnet.data.LeaveProfile
import io.github.yyusufak.yurtnet.data.LeaveStore
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class LeaveViewModelTest {
    @get:Rule val tmp = TemporaryFolder()

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    private val made = mutableListOf<LeaveViewModel>()

    /** The screen goes on reading in the background: stop that before the main dispatcher is taken away. */
    @After fun tearDown() {
        runBlocking { made.forEach { it.viewModelScope.coroutineContext.job.cancelAndJoin() } }
        Dispatchers.resetMain()
    }

    private object Plain : Crypto {
        override fun encrypt(plain: ByteArray) = plain
        override fun decrypt(blob: ByteArray) = blob
    }

    private class Biz : BizApi {
        val sent = mutableListOf<LeaveRequest>()
        val changed = mutableListOf<String>()
        var reads = 0
        var student: BizResult<Student> = BizResult.Ok(Student(true, null, listOf(LeaveAddress("77", "Adres", "55"))))
        var list: BizResult<List<Leave>> = BizResult.Ok(emptyList())
        var answer: BizResult<String?> = BizResult.Ok("Alındı")
        var open: BizResult<BizSession> = BizResult.Ok(BizSession("tok", null))
        override suspend fun signInUrl(): BizResult<String> = BizResult.Ok("https://giris.gsb.gov.tr/")
        val opened = mutableListOf<String>()
        var onOpen: () -> Unit = {}
        override suspend fun openSession(signInToken: String) = open.also { opened += signInToken; onOpen() }
        override suspend fun student(token: String) = student
        override suspend fun leaves(token: String) = list.also { reads++ }
        override suspend fun leaveDays(token: String): BizResult<LeaveDays?> = BizResult.Ok(LeaveDays(12, 45))
        override suspend fun cities(token: String): BizResult<List<BizCity>> = BizResult.Ok(listOf(BizCity("55", "SAMSUN")))
        override suspend fun addAddress(token: String, cityId: String, text: String): BizResult<Unit> {
            student = BizResult.Ok(Student(true, null, listOf(LeaveAddress("78", text, cityId), LeaveAddress("77", "Adres", "55"))))
            return BizResult.Ok(Unit)
        }
        override suspend fun requestLeave(token: String, request: LeaveRequest) = answer.also { sent += request }
        override suspend fun cancelRequest(token: String, requestId: String): BizResult<Unit> = BizResult.Ok(Unit).also { changed += "sil $requestId" }
        override suspend fun endLeave(token: String, leaveId: String): BizResult<Unit> = BizResult.Ok(Unit).also { changed += "boz $leaveId" }
    }

    private val biz = Biz()
    private var today = LocalDate.of(2026, 12, 24)
    private var cleared = 0
    private val home = LeaveProfile("", "Ev", "77", "Adres", "05550000000", "Aile ziyareti")
    private val store by lazy { LeaveStore(File(tmp.root, "s"), File(tmp.root, "p"), Plain) }
    private fun vm() = LeaveViewModel(biz, store, { today }, { 1_000L }, { cleared++ }).also { made += it }

    /** The store works on a real IO thread, so wait for the state instead of a virtual clock. */
    private suspend fun LeaveViewModel.until(what: (LeaveUiState) -> Boolean): LeaveUiState = withTimeout(5_000) { ui.first(what) }

    private suspend fun ready(): LeaveViewModel {
        store.saveSession(BizSession("tok", null))
        store.saveProfiles(listOf(home.copy(id = "h")))
        return vm().also { m ->
            m.onOpen()
            m.until { it.addresses != null && !it.loading }
        }
    }

    @Test fun opensSignedOutThenSignsInAndRemembersIt() = runBlocking {
        val vm = vm()
        vm.onOpen()
        vm.until { it.signIn == SignIn.OUT }
        vm.startSignIn()
        vm.until { it.signInUrl != null }
        vm.onSignInToken("one")
        val s = vm.until { it.signIn == SignIn.IN && it.leaveDays != null }
        assertNull(s.signInUrl)
        assertEquals("tok", store.session()?.token)
        val again = vm()
        again.onOpen()
        again.until { it.signIn == SignIn.IN }
        Unit
    }

    @Test fun refusedSignInSaysWhy() = runBlocking {
        biz.open = BizResult.Refused("Yetki yok")
        val vm = vm()
        vm.onSignInToken("one")
        assertEquals(LeaveMessage(R.string.leave_sign_in_failed, "Yetki yok"), vm.until { it.message != null }.message)
        assertNull(store.session())
    }

    @Test fun savedPlaceFillsEverythingAndNothingIsSentBeforeConfirming() = runBlocking {
        val vm = ready()
        assertEquals("Ev", vm.ui.value.selected?.name)
        vm.ask()
        val draft = vm.ui.value.draft
        assertNotNull(draft)
        assertEquals(LeaveRange(LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 27)), draft!!.range)
        assertTrue(biz.sent.isEmpty())
        vm.dismissDraft()
        assertTrue(biz.sent.isEmpty())
        vm.ask()
        val reads = biz.reads
        vm.confirm()
        vm.confirm() // a second tap has no draft left
        val s = vm.until { it.message != null && !it.busy && !it.loading }
        assertEquals(LeaveMessage(R.string.leave_sent, "Alındı", good = true), s.message)
        assertEquals(listOf(LeaveRequest(draft.range, "Aile ziyareti", "05550000000", "77")), biz.sent)
        assertTrue(biz.reads > reads)
    }

    @Test fun noAnswerIsReportedAsUnknownAndNotSentAgain() = runBlocking {
        val vm = ready()
        biz.answer = BizResult.Failed
        vm.ask()
        vm.confirm()
        assertEquals(LeaveMessage(R.string.leave_unknown), vm.until { it.message != null && !it.busy }.message)
        assertEquals(1, biz.sent.size)
    }

    @Test fun endedSessionKeepsPlacesAndDates() = runBlocking {
        val vm = ready()
        vm.setMode(LeaveMode.DAYS)
        vm.setDays(5)
        biz.answer = BizResult.SignedOut
        vm.ask()
        vm.confirm()
        val s = vm.until { it.signIn == SignIn.EXPIRED }
        assertEquals(5, s.days)
        assertEquals("Ev", s.selected?.name)
        assertFalse(s.busy)
        assertNull(store.session())
    }

    @Test fun endedSessionIsRenewedWithTheSignInToken() = runBlocking {
        store.saveSession(BizSession("old", 999L, "key"))
        store.saveProfiles(listOf(home.copy(id = "h")))
        biz.open = BizResult.Ok(BizSession("new", 9_000_000L, "key"))
        val vm = vm()
        vm.onOpen()
        vm.until { it.signIn == SignIn.IN && it.addresses != null }
        assertEquals("new", store.session()?.token)
    }

    @Test fun sessionTurnedAwayWhileReadingIsRenewed() = runBlocking {
        store.saveSession(BizSession("old", null, "key"))
        biz.student = BizResult.SignedOut
        biz.onOpen = { biz.student = BizResult.Ok(Student(true, null, listOf(LeaveAddress("77", "Adres", "55")))) }
        biz.open = BizResult.Ok(BizSession("new", 9_000_000L, "key"))
        val vm = vm()
        vm.onOpen()
        vm.until { it.signIn == SignIn.IN && it.addresses != null && !it.loading }
        assertEquals(listOf("key"), biz.opened)
    }

    @Test fun askingWithAnEndedSessionGoesOnAfterRenewing() = runBlocking {
        store.saveSession(BizSession("old", 999L, "key"))
        store.saveProfiles(listOf(home.copy(id = "h")))
        biz.open = BizResult.Failed
        val vm = vm()
        vm.onOpen()
        vm.until { it.canFinishSignIn }
        assertEquals("old", store.session()?.token) // no answer is not a lost sign-in
        biz.open = BizResult.Ok(BizSession("new", 1_000L + 60_000L, "key")) // about to end again
        vm.startSignIn()
        vm.until { it.signIn == SignIn.IN && it.addresses != null }
        biz.open = BizResult.Ok(BizSession("newer", 9_000_000L, "key"))
        vm.ask()
        val s = vm.until { it.draft != null }
        assertFalse(s.waitingToAsk)
        assertTrue(biz.sent.isEmpty())
    }

    @Test fun requestTurnedAwayIsNotSentAgainByItself() = runBlocking {
        store.saveSession(BizSession("old", null, "key"))
        store.saveProfiles(listOf(home.copy(id = "h")))
        biz.open = BizResult.Ok(BizSession("new", 9_000_000L, "key"))
        val vm = vm()
        vm.onOpen()
        vm.until { it.addresses != null && !it.loading }
        biz.answer = BizResult.SignedOut
        vm.ask()
        vm.confirm()
        assertEquals(LeaveMessage(R.string.leave_renewed_retry), vm.until { it.message != null }.message)
        assertEquals(1, biz.sent.size)
    }

    @Test fun aRenewedSessionThatIsRefusedDoesNotLoop() = runBlocking {
        store.saveSession(BizSession("old", 999L, "key"))
        biz.student = BizResult.SignedOut
        val vm = vm()
        vm.onOpen()
        vm.until { it.signIn == SignIn.EXPIRED }
        assertEquals(1, biz.reads)
    }

    @Test fun calendarTakesTwoTaps() = runBlocking {
        val vm = ready()
        vm.tapDay(today.minusDays(1)) // the past cannot be picked
        assertEquals(LeaveMode.WEEKEND, vm.ui.value.mode)
        vm.tapDay(today.plusDays(2))
        assertNull(vm.ui.value.range)
        vm.tapDay(today.plusDays(5))
        assertEquals(LeaveRange(today.plusDays(2), today.plusDays(5)), vm.ui.value.range)
    }

    @Test fun unansweredSignInIsFinishedWithoutTheStudent() = runBlocking {
        biz.open = BizResult.Failed
        val vm = vm()
        vm.onSignInToken("one")
        vm.until { it.canFinishSignIn && !it.busy }
        biz.open = BizResult.Ok(BizSession("new", 9_000_000L))
        vm.startSignIn()
        val s = vm.until { it.signIn == SignIn.IN && it.addresses != null }
        assertEquals(listOf("one", "one"), biz.opened)
        assertNull(s.signInUrl)
        assertEquals(false, s.canFinishSignIn)
    }

    @Test fun expiredTokenIsNotUsed() = runBlocking {
        store.saveSession(BizSession("tok", 999L))
        val vm = vm()
        vm.onOpen()
        vm.until { it.signIn == SignIn.EXPIRED }
        assertEquals(0, biz.reads)
        assertTrue(biz.sent.isEmpty())
    }

    @Test fun addressOfAnotherAccountIsNotSent() = runBlocking {
        val vm = ready()
        biz.student = BizResult.Ok(Student(true, null, listOf(LeaveAddress("99", "Başka", null))))
        vm.refresh()
        vm.until { it.addresses?.single()?.id == "99" }
        vm.ask()
        assertNull(vm.ui.value.draft)
        assertEquals(R.string.leave_address_gone, vm.ui.value.message?.text)
    }

    @Test fun datesLeftOpenPastMidnightAreShownAgain() = runBlocking {
        val vm = ready()
        vm.setMode(LeaveMode.DAYS)
        vm.ask()
        today = today.plusDays(1)
        vm.confirm()
        assertTrue(biz.sent.isEmpty())
        assertEquals(today, vm.ui.value.draft?.range?.start)
    }

    @Test fun overlapIsPointedOut() = runBlocking {
        val day = LocalDate.of(2026, 12, 26)
        biz.list = BizResult.Ok(listOf(Leave("1", null, LeaveRange(day, day.plusDays(3)), LeaveStatus.PENDING)))
        val vm = ready()
        vm.ask()
        assertTrue(vm.ui.value.draft!!.overlaps)
    }

    @Test fun cancelAndEndUseTheRightIdAndOnlyWhenAllowed() = runBlocking {
        val vm = ready()
        val now = LeaveRange(today, today.plusDays(1))
        val later = LeaveRange(today.plusDays(3), today.plusDays(4))
        vm.end(Leave("1", "10", later, LeaveStatus.APPROVED)) // has not begun
        vm.cancel(Leave("2", "20", now, LeaveStatus.APPROVED)) // no longer pending
        assertTrue(biz.changed.isEmpty())
        vm.cancel(Leave("3", null, later, LeaveStatus.PENDING))
        vm.until { it.message?.text == R.string.leave_cancelled && !it.busy }
        vm.end(Leave("4", "40", now, LeaveStatus.APPROVED))
        vm.until { it.message?.text == R.string.leave_ended && !it.busy }
        assertEquals(listOf("sil 3", "boz 40"), biz.changed)
    }

    @Test fun newAddressIsHandedToTheEditor() = runBlocking {
        val vm = ready()
        vm.addAddress("55", "Yeni")
        assertEquals("78", vm.until { it.newAddressId != null }.newAddressId)
    }

    @Test fun signOutForgetsTheAccountButNotThePlaces() = runBlocking {
        val vm = ready()
        vm.signOut()
        val s = vm.ui.value
        assertEquals(SignIn.OUT, s.signIn)
        assertNull(s.addresses)
        assertNull(s.leaveDays)
        assertEquals(1, s.profiles.size)
        assertEquals(1, cleared)
        withTimeout(5_000) { while (store.session() != null) kotlinx.coroutines.delay(10) }
    }

    @Test fun phoneNumbers() {
        for (typed in listOf("0555 000 00 00", "5550000000", "+90 555 000 00 00")) assertEquals("05550000000", phoneOrNull(typed))
        for (typed in listOf("", "555", "0055500000", "055500000000")) assertNull(phoneOrNull(typed))
    }
}
