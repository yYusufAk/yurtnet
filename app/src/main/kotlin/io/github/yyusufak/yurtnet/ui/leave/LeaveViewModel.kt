package io.github.yyusufak.yurtnet.ui.leave

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.BizApi
import io.github.yyusufak.yurtnet.core.BizCity
import io.github.yyusufak.yurtnet.core.BizResult
import io.github.yyusufak.yurtnet.core.BizSession
import io.github.yyusufak.yurtnet.core.Leave
import io.github.yyusufak.yurtnet.core.LeaveAddress
import io.github.yyusufak.yurtnet.core.LeaveDates
import io.github.yyusufak.yurtnet.core.LeaveDays
import io.github.yyusufak.yurtnet.core.LeaveMode
import io.github.yyusufak.yurtnet.core.LeavePick
import io.github.yyusufak.yurtnet.core.LeaveRange
import io.github.yyusufak.yurtnet.core.LeaveRequest
import io.github.yyusufak.yurtnet.core.LeaveStatus
import io.github.yyusufak.yurtnet.data.LeaveProfile
import io.github.yyusufak.yurtnet.data.LeaveStore
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class SignIn { UNKNOWN, OUT, EXPIRED, RENEWING, IN }

/** A line under the button. [detail] is GSB's own wording. */
data class LeaveMessage(@StringRes val text: Int, val detail: String? = null, val good: Boolean = false)

/** What the student is about to file, exactly as it will be sent. */
data class LeaveDraft(val profile: LeaveProfile, val range: LeaveRange, val overlaps: Boolean)

data class LeaveUiState(
    val signIn: SignIn = SignIn.UNKNOWN,
    /** Set while the e-Devlet page is open. */
    val signInUrl: String? = null,
    /** The student has signed in but GSB did not answer: the next try needs no typing. */
    val canFinishSignIn: Boolean = false,
    /** [LeaveViewModel.ask] was called while the session is being renewed; it goes on by itself. */
    val waitingToAsk: Boolean = false,
    val loading: Boolean = false,
    /** A request that changes something is on its way. */
    val busy: Boolean = false,
    /** Null until GSB answered. */
    val inDorm: Boolean? = null,
    val studentMessage: String? = null,
    /** Null until loaded. */
    val addresses: List<LeaveAddress>? = null,
    val cities: List<BizCity> = emptyList(),
    val leaves: List<Leave> = emptyList(),
    val leaveDays: LeaveDays? = null,
    val profiles: List<LeaveProfile> = emptyList(),
    val selectedId: String? = null,
    val mode: LeaveMode = LeaveMode.WEEKEND,
    val days: Int = LeaveDates.MIN_DAYS,
    val pick: LeavePick = LeavePick(),
    val today: LocalDate = LocalDate.MIN,
    val draft: LeaveDraft? = null,
    val message: LeaveMessage? = null,
    /** The address just added at GSB, for the open editor to select. */
    val newAddressId: String? = null,
) {
    val selected: LeaveProfile? get() = profiles.firstOrNull { it.id == selectedId }

    /** The dates as chosen now; null while "Tarih seç" has none. */
    val range: LeaveRange?
        get() = when (mode) {
            LeaveMode.WEEKEND -> LeaveDates.weekend(today)
            LeaveMode.DAYS -> LeaveDates.fromToday(today, days)
            LeaveMode.DATES -> pick.range?.takeIf { it.start >= today }
        }
}

/**
 * Dorm leave through GSB BİZ. A leave is an official request, so nothing is filed without [confirm], nothing is sent
 * twice, and an answer that never came is reported as "unknown", not as a failure.
 */
class LeaveViewModel(
    private val api: BizApi,
    private val store: LeaveStore,
    private val today: () -> LocalDate,
    private val nowMs: () -> Long,
    /** Forgets what the sign-in page left behind (cookies). */
    private val clearBrowser: () -> Unit,
) : ViewModel() {
    private val _ui = MutableStateFlow(LeaveUiState(today = today()))
    val ui: StateFlow<LeaveUiState> = _ui.asStateFlow()

    private var session: BizSession? = null
    private val loadLock = Mutex()

    /** True from an attempt to renew until GSB accepts the new session, so a refused one cannot loop. */
    private var renewTried = false

    /** A sign-in GSB has not answered yet. In memory only. */
    private var unanswered: String? = null

    fun onOpen() {
        _ui.update { it.copy(today = today(), message = null, draft = null, waitingToAsk = false) }
        viewModelScope.launch {
            if (_ui.value.signIn == SignIn.UNKNOWN) {
                val profiles = store.profiles()
                _ui.update { it.copy(profiles = profiles) }
                profiles.firstOrNull()?.let { select(it.id) }
                session = store.session()
            }
            val current = session
            when {
                current == null -> _ui.update { if (it.signIn == SignIn.EXPIRED) it else it.copy(signIn = SignIn.OUT) }
                over(current) -> renewOrExpire()
                else -> {
                    _ui.update { it.copy(signIn = SignIn.IN) }
                    load()
                }
            }
        }
    }

    // ---- signing in ----

    fun startSignIn() {
        if (_ui.value.busy) return
        unanswered?.let { return onSignInToken(it) }
        _ui.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            val url = (api.signInUrl() as? BizResult.Ok)?.value
            _ui.update { it.copy(busy = false, signInUrl = url, message = if (url == null) LeaveMessage(R.string.leave_offline) else null) }
        }
    }

    fun closeSignIn() = _ui.update { it.copy(signInUrl = null) }

    /** Lets go of a sign-in GSB does not answer, for a new one. */
    fun startSignInAgain() {
        if (_ui.value.busy) return
        unanswered = null
        _ui.update { it.copy(canFinishSignIn = false) }
        startSignIn()
    }

    /** [token] is what the sign-in page handed back. */
    fun onSignInToken(token: String) {
        if (_ui.value.busy) return
        _ui.update { it.copy(signInUrl = null, busy = true, message = null) }
        viewModelScope.launch {
            val result = api.openSession(token)
            unanswered = token.takeIf { result == BizResult.Failed }
            _ui.update { it.copy(canFinishSignIn = unanswered != null) }
            when (result) {
                is BizResult.Ok -> enter(result.value)
                is BizResult.Refused -> _ui.update { it.copy(busy = false, message = LeaveMessage(R.string.leave_sign_in_failed, result.message)) }
                BizResult.Failed -> _ui.update { it.copy(busy = false) } // the screen says so and offers another try
                BizResult.SignedOut -> _ui.update { it.copy(busy = false, message = LeaveMessage(R.string.leave_sign_in_failed)) }
            }
        }
    }

    private suspend fun enter(new: BizSession) {
        session = new
        val saved = store.saveSession(new)
        _ui.update {
            it.copy(
                busy = false,
                signIn = SignIn.IN,
                message = if (saved) null else LeaveMessage(R.string.leave_session_not_saved),
            )
        }
        load()
        if (_ui.value.waitingToAsk) {
            _ui.update { it.copy(waitingToAsk = false) }
            if (_ui.value.signIn == SignIn.IN) ask()
        }
    }

    private fun over(s: BizSession): Boolean = s.expiresAtMs?.let { it - EXPIRY_MARGIN_MS <= nowMs() } == true

    /**
     * GSB's sessions last half an hour. The sign-in token opens a new one without the student, but GSB takes some
     * twenty seconds over it. What was filled in stays, and can be changed meanwhile.
     */
    private suspend fun renewOrExpire() {
        if (_ui.value.signIn == SignIn.RENEWING) return
        val key = session?.renewWith
        if (key == null || renewTried) return expire()
        renewTried = true
        _ui.update { it.copy(signIn = SignIn.RENEWING, loading = false, busy = false, draft = null) }
        when (val result = api.openSession(key)) {
            is BizResult.Ok -> enter(result.value)
            BizResult.Failed -> {
                // No answer says nothing about the sign-in: keep it for "Tekrar dene" and for the next visit.
                renewTried = false
                unanswered = key
                _ui.update { it.copy(signIn = SignIn.EXPIRED, canFinishSignIn = true, waitingToAsk = false) }
            }
            else -> expire()
        }
    }

    fun signOut() {
        if (_ui.value.busy) return
        session = null
        unanswered = null
        clearBrowser()
        _ui.update {
            LeaveUiState(
                signIn = SignIn.OUT, profiles = it.profiles, selectedId = it.selectedId,
                mode = it.mode, days = it.days, pick = it.pick, today = it.today,
            )
        }
        viewModelScope.launch { store.clearSession() }
    }

    /** The session is over; what the student has filled in stays. */
    private suspend fun expire() {
        session = null
        unanswered = null
        store.clearSession()
        _ui.update {
            it.copy(signIn = SignIn.EXPIRED, canFinishSignIn = false, waitingToAsk = false, loading = false, busy = false, draft = null, addresses = null, leaves = emptyList(), leaveDays = null, inDorm = null)
        }
    }

    // ---- reading ----

    fun refresh() {
        viewModelScope.launch { load() }
    }

    /** One at a time: a read asked for after a change must start after it, not join an older one. */
    private suspend fun load() {
        // Renewing reads again itself, so it must wait until the lock is free.
        if (!loadLock.withLock { loadNow() }) renewOrExpire()
    }

    /** False when GSB no longer accepts the session. */
    private suspend fun loadNow(): Boolean {
        val token = session?.token ?: return true
        _ui.update { it.copy(loading = true) }
        val (student, leaves, days) = coroutineScope {
            val s = async { api.student(token) }
            val l = async { api.leaves(token) }
            val d = async { api.leaveDays(token) }
            Triple(s.await(), l.await(), d.await())
        }
        if (session?.token != token) {
            _ui.update { it.copy(loading = false) } // signed out meanwhile
            return true
        }
        if (listOf(student, leaves, days).any { it == BizResult.SignedOut }) return false
        if (student is BizResult.Ok) renewTried = false
        _ui.update { old ->
            val ok = (student as? BizResult.Ok)?.value
            old.copy(
                loading = false,
                inDorm = ok?.inDorm ?: old.inDorm,
                studentMessage = ok?.message ?: (student as? BizResult.Refused)?.message ?: old.studentMessage,
                addresses = ok?.addresses ?: old.addresses,
                leaves = (leaves as? BizResult.Ok)?.value ?: old.leaves,
                leaveDays = (days as? BizResult.Ok)?.value ?: old.leaveDays,
                message = if (old.message == null && (ok == null || leaves !is BizResult.Ok)) LeaveMessage(R.string.leave_load_failed) else old.message,
            )
        }
        return true
    }

    // ---- profiles ----

    fun select(id: String) = _ui.update { state ->
        val p = state.profiles.firstOrNull { it.id == id } ?: return@update state
        state.copy(selectedId = id, mode = p.mode, days = p.days, pick = LeavePick(), message = null)
    }

    /** Saves a new profile (blank id) or a changed one, and selects it. */
    fun saveProfile(profile: LeaveProfile) {
        viewModelScope.launch {
            val saved = if (profile.id.isEmpty()) profile.copy(id = UUID.randomUUID().toString()) else profile
            val old = _ui.value.profiles
            val list = if (old.any { it.id == saved.id }) old.map { if (it.id == saved.id) saved else it } else old + saved
            if (store.saveProfiles(list)) {
                _ui.update { it.copy(profiles = list) }
                select(saved.id)
            } else {
                _ui.update { it.copy(message = LeaveMessage(R.string.leave_profile_not_saved)) }
            }
        }
    }

    fun deleteProfile(id: String) {
        viewModelScope.launch {
            val list = _ui.value.profiles.filterNot { it.id == id }
            if (!store.saveProfiles(list)) {
                _ui.update { it.copy(message = LeaveMessage(R.string.leave_profile_not_saved)) }
                return@launch
            }
            _ui.update { it.copy(profiles = list, selectedId = null) }
            list.firstOrNull()?.let { select(it.id) }
        }
    }

    fun loadCities() {
        val token = session?.token ?: return
        if (_ui.value.cities.isNotEmpty()) return
        viewModelScope.launch {
            when (val result = api.cities(token)) {
                is BizResult.Ok -> _ui.update { it.copy(cities = result.value) }
                BizResult.SignedOut -> renewOrExpire()
                else -> _ui.update { it.copy(message = LeaveMessage(R.string.leave_load_failed)) }
            }
        }
    }

    fun addAddress(cityId: String, text: String) {
        val before = _ui.value.addresses.orEmpty().map { it.id }.toSet()
        change(
            reloaded = { _ui.update { s -> s.copy(newAddressId = s.addresses.orEmpty().firstOrNull { it.id !in before }?.id) } },
        ) { api.addAddress(it, cityId, text.trim()) to LeaveMessage(R.string.leave_address_added, good = true) }
    }

    // ---- dates ----

    fun setMode(mode: LeaveMode) = _ui.update { it.copy(mode = mode, message = null) }

    fun setDays(days: Int) = _ui.update { it.copy(days = days.coerceIn(LeaveDates.MIN_DAYS, LeaveDates.MAX_DAYS), message = null) }

    fun tapDay(day: LocalDate) = _ui.update { if (day < it.today) it else it.copy(mode = LeaveMode.DATES, pick = it.pick.tap(day), message = null) }

    // ---- asking for a leave ----

    /** Checks what is filled in and shows it for [confirm]. */
    fun ask() {
        // Do not let the session run out between the summary and the request.
        if (_ui.value.signIn == SignIn.RENEWING || session?.let(::over) == true) {
            _ui.update { it.copy(waitingToAsk = true, message = null) }
            viewModelScope.launch { renewOrExpire() }
            return
        }
        _ui.update { state ->
            val s = state.copy(today = today(), message = null)
            val profile = s.selected
            val range = s.range
            val known = s.addresses
            when {
                s.busy -> s
                profile == null -> s.copy(message = LeaveMessage(R.string.leave_need_profile))
                range == null -> s.copy(message = LeaveMessage(R.string.leave_need_dates))
                known == null -> s.copy(message = LeaveMessage(R.string.leave_load_failed))
                // The address was removed, or another student is signed in now.
                known.none { it.id == profile.addressId } -> s.copy(message = LeaveMessage(R.string.leave_address_gone))
                else -> s.copy(
                    draft = LeaveDraft(
                        profile,
                        range,
                        overlaps = s.leaves.any { (it.status == LeaveStatus.PENDING || it.status == LeaveStatus.APPROVED) && it.range.overlaps(range) },
                    ),
                )
            }
        }
    }

    fun dismissDraft() = _ui.update { it.copy(draft = null) }

    fun confirm() {
        val draft = _ui.value.draft ?: return
        _ui.update { it.copy(draft = null) }
        if (draft.range.start < today()) return ask() // left open past midnight: show the new dates first
        change { token ->
            val request = LeaveRequest(draft.range, draft.profile.note, draft.profile.phone, draft.profile.addressId)
            when (val result = api.requestLeave(token, request)) {
                is BizResult.Ok -> result to LeaveMessage(R.string.leave_sent, result.value, good = true)
                else -> result to LeaveMessage(R.string.leave_sent)
            }
        }
    }

    fun cancel(leave: Leave) {
        val id = leave.requestId?.takeIf { leave.canCancel() } ?: return
        change { api.cancelRequest(it, id) to LeaveMessage(R.string.leave_cancelled, good = true) }
    }

    fun end(leave: Leave) {
        val id = leave.leaveId?.takeIf { leave.canEnd(today()) } ?: return
        change { api.endLeave(it, id) to LeaveMessage(R.string.leave_ended, good = true) }
    }

    /** Runs one changing request at a time and reads the list again whatever came of it. */
    private fun change(reloaded: () -> Unit = {}, block: suspend (token: String) -> Pair<BizResult<*>, LeaveMessage>) {
        val token = session?.token ?: return
        if (_ui.value.busy) return
        if (_ui.value.signIn == SignIn.RENEWING) {
            _ui.update { it.copy(message = LeaveMessage(R.string.leave_renewing_wait)) }
            return
        }
        _ui.update { it.copy(busy = true, message = null, newAddressId = null) }
        viewModelScope.launch {
            val (result, done) = block(token)
            val message = when (result) {
                is BizResult.Ok -> done
                is BizResult.Refused -> LeaveMessage(R.string.leave_refused, result.message)
                BizResult.Failed -> LeaveMessage(R.string.leave_unknown)
                BizResult.SignedOut -> {
                    // Turned away before anything was done. It is not sent again without the student.
                    renewOrExpire()
                    if (_ui.value.signIn == SignIn.IN) _ui.update { it.copy(message = LeaveMessage(R.string.leave_renewed_retry)) }
                    return@launch
                }
            }
            _ui.update { it.copy(busy = false, message = message) }
            load()
            reloaded()
        }
    }
}

/** A session this close to its end is renewed before it is used. */
private const val EXPIRY_MARGIN_MS = 3 * 60_000L

/** A Turkish phone number as GSB expects it (0 and ten digits), from whatever way it was typed; null when it is not one. */
fun phoneOrNull(input: String): String? {
    val digits = input.filter { it in '0'..'9' }
    val ten = when {
        digits.length == 12 && digits.startsWith("90") -> digits.drop(2)
        digits.length == 11 && digits.startsWith("0") -> digits.drop(1)
        else -> digits
    }
    return if (ten.length == 10 && ten[0] != '0') "0$ten" else null
}
