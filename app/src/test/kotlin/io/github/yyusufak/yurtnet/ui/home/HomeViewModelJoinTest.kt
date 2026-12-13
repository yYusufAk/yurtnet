package io.github.yyusufak.yurtnet.ui.home

import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.ActiveSession
import io.github.yyusufak.yurtnet.core.ActivityPage
import io.github.yyusufak.yurtnet.core.LoginResult
import io.github.yyusufak.yurtnet.core.PackageType
import io.github.yyusufak.yurtnet.core.PortalApi
import io.github.yyusufak.yurtnet.core.PortalState
import io.github.yyusufak.yurtnet.core.QuotaPackage
import io.github.yyusufak.yurtnet.core.TakeOverResult
import io.github.yyusufak.yurtnet.data.Profile
import io.github.yyusufak.yurtnet.data.MemoryDataStore
import io.github.yyusufak.yurtnet.data.ProfileSource
import io.github.yyusufak.yurtnet.data.StateCache
import io.github.yyusufak.yurtnet.net.SuggestionStatus
import io.github.yyusufak.yurtnet.net.WifiAssist
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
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

/** The one-tap connect: Wi-Fi off / not on GSBWIFI -> system screen + wait -> login, only on an explicit tap. */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelJoinTest {

    @Before fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private class Profiles(list: List<Profile>) : ProfileSource {
        override val profiles = MutableStateFlow(list)
        override val selectedId = MutableStateFlow<String?>(list.firstOrNull()?.id)
        override val loadFailed = MutableStateFlow(false)
        override suspend fun select(id: String): Boolean = true.also { selectedId.value = id }
    }

    private class Portal(private val preLogin: PortalState = PortalState.LoginRequired) : PortalApi {
        val calls = mutableListOf<String>()
        private var loggedIn = false
        override suspend fun state(): PortalState {
            calls += "state"
            return if (loggedIn || preLogin is PortalState.LoggedIn) LOGGED_IN else preLogin
        }

        override suspend fun login(tc: String, password: String): LoginResult {
            calls += "login"
            loggedIn = true
            return LoginResult.Success
        }

        override suspend fun logout(): Boolean = true.also { calls += "logout" }
        override suspend fun takeOver(tc: String, password: String, confirmed: ActiveSession): TakeOverResult =
            TakeOverResult.EndFailed

        override suspend fun activities(): ActivityPage? = null
    }

    private class Assist(
        override val sdkInt: Int,
        var wifiEnabled: Boolean,
        var suggestion: SuggestionStatus = SuggestionStatus.ADDED,
        var enableWorks: Boolean = true,
    ) : WifiAssist {
        val calls = mutableListOf<String>()
        override fun isWifiEnabled(): Boolean = wifiEnabled.also { calls += "enabled?" }
        override fun enableWifi(): Boolean = enableWorks.also { calls += "enable" }
        override fun suggestGsb(): SuggestionStatus = suggestion.also { calls += "suggest" }
    }

    private val alice = Profile("a", "Ali", "11111111111", "pwA")

    /** The Wi-Fi bound portal client: null until [onGsb] is set, like AppContainer.portal. */
    private class Env(var api: PortalApi?) {
        var portalCalls = 0
    }

    private fun TestScope.vm(
        env: Env,
        assist: WifiAssist?,
        effects: MutableList<HomeEffect> = mutableListOf(),
        checkOnStart: Boolean = false,
        timeoutMs: Long = 60_000,
    ): HomeViewModel {
        val v = HomeViewModel(
            portal = { env.portalCalls++; env.api },
            profiles = { Profiles(listOf(alice)) },
            cache = StateCache(MemoryDataStore()),
            clock = { 10_000_000L },
            checkOnStart = checkOnStart,
            wifiAssist = assist,
            joinTimeoutMs = timeoutMs,
            joinPollMs = 2_000,
        )
        backgroundScope.launch { v.effects.collect { effects += it } }
        return v
    }

    private fun TestScope.settle() = advanceUntilIdle()

    @Test fun wifiOffOnModernApiOpensThePanelWaitsThenLogsIn() = runTest {
        val portal = Portal()
        val env = Env(null)
        val assist = Assist(sdkInt = 34, wifiEnabled = false)
        val effects = mutableListOf<HomeEffect>()
        val v = vm(env, assist, effects)
        v.connect()
        advanceTimeBy(5_000)
        assertEquals(listOf<HomeEffect>(HomeEffect.OpenWifiPanel), effects)
        assertEquals(ConnectStage.WAITING_FOR_GSB, v.ui.value.connectStage)
        assertEquals(R.string.join_hint_turn_on_wifi, v.ui.value.joinHint)
        assertFalse(v.ui.value.busy)
        assertTrue("suggestion registered", "suggest" in assist.calls)
        assertTrue("never switches Wi-Fi on itself from API 29", "enable" !in assist.calls)
        assertTrue(portal.calls.isEmpty())

        env.api = portal // the user turned Wi-Fi on and joined GSBWIFI
        settle()
        assertEquals(listOf("state", "login", "state"), portal.calls)
        assertEquals(Status.CONNECTED, v.ui.value.status)
        assertEquals(ConnectStage.IDLE, v.ui.value.connectStage)
        assertNull(v.ui.value.joinHint)
        assertNull(v.ui.value.message)
        assertFalse(v.ui.value.busy)
    }

    @Test fun wifiOnButElsewhereSuggestsAndOpensThePanel() = runTest {
        val effects = mutableListOf<HomeEffect>()
        val assist = Assist(sdkInt = 30, wifiEnabled = true)
        val v = vm(Env(null), assist, effects)
        v.connect()
        advanceTimeBy(1_000)
        assertEquals(listOf<HomeEffect>(HomeEffect.OpenWifiPanel), effects)
        assertEquals(R.string.join_hint_pick_gsb, v.ui.value.joinHint)
        assertEquals(1, assist.calls.count { it == "suggest" })
        v.cancelWait()
        settle()
    }

    @Test fun everySuggestionOutcomeStillFallsBackToThePanel() = runTest {
        for (status in SuggestionStatus.entries) {
            val effects = mutableListOf<HomeEffect>()
            val v = vm(Env(null), Assist(sdkInt = 31, wifiEnabled = true, suggestion = status), effects)
            v.connect()
            advanceTimeBy(1_000)
            assertEquals("status $status", listOf<HomeEffect>(HomeEffect.OpenWifiPanel), effects)
            assertEquals(ConnectStage.WAITING_FOR_GSB, v.ui.value.connectStage)
            v.cancelWait()
            settle()
        }
    }

    @Test fun aFailingSuggestionNeverBlocksTheConnect() = runTest {
        val effects = mutableListOf<HomeEffect>()
        val assist = object : WifiAssist {
            override val sdkInt = 33
            override fun isWifiEnabled() = true
            override fun enableWifi() = false
            override fun suggestGsb(): SuggestionStatus = throw SecurityException("no")
        }
        val v = vm(Env(null), assist, effects)
        v.connect()
        advanceTimeBy(1_000)
        assertEquals(listOf<HomeEffect>(HomeEffect.OpenWifiPanel), effects)
        v.cancelWait()
        settle()
    }

    @Test fun alreadyLoggedInAfterTheWaitSendsNoLogin() = runTest {
        val portal = Portal(preLogin = LOGGED_IN)
        val env = Env(null)
        val v = vm(env, Assist(sdkInt = 34, wifiEnabled = true))
        v.connect()
        advanceTimeBy(3_000)
        env.api = portal
        settle()
        assertEquals(listOf("state"), portal.calls)
        assertEquals(Status.CONNECTED, v.ui.value.status)
    }

    @Test fun onGsbAlreadyTouchesNoWifiHelp() = runTest {
        val portal = Portal()
        val assist = Assist(sdkInt = 34, wifiEnabled = false)
        val effects = mutableListOf<HomeEffect>()
        val v = vm(Env(portal), assist, effects)
        v.connect()
        settle()
        assertEquals(listOf("state", "login", "state"), portal.calls)
        assertTrue(assist.calls.isEmpty())
        assertTrue(effects.isEmpty())
        assertEquals(ConnectStage.IDLE, v.ui.value.connectStage)
    }

    @Test fun timeoutShowsTheFailureAndOffersWifiSettings() = runTest {
        val portal = Portal()
        val env = Env(null)
        val v = vm(env, Assist(sdkInt = 34, wifiEnabled = true), timeoutMs = 60_000)
        v.connect()
        advanceTimeBy(59_000)
        assertEquals(ConnectStage.WAITING_FOR_GSB, v.ui.value.connectStage)
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(ConnectStage.TIMED_OUT, v.ui.value.connectStage)
        assertEquals(R.string.msg_gsb_join_timeout, v.ui.value.message)
        assertEquals(Status.NOT_ON_GSB, v.ui.value.status)
        assertFalse(v.ui.value.busy)
        assertNull(v.ui.value.joinHint)
        env.api = portal // arriving too late changes nothing by itself
        settle()
        assertTrue(portal.calls.isEmpty())
        // A new tap starts over (and now we are on the network).
        v.connect()
        settle()
        assertEquals(ConnectStage.IDLE, v.ui.value.connectStage)
        assertNull(v.ui.value.message)
        assertEquals(listOf("state", "login", "state"), portal.calls)
    }

    @Test fun tappingAgainCancelsTheWaitCleanly() = runTest {
        val portal = Portal()
        val env = Env(null)
        val v = vm(env, Assist(sdkInt = 34, wifiEnabled = false))
        v.connect()
        advanceTimeBy(5_000)
        assertEquals(ConnectStage.WAITING_FOR_GSB, v.ui.value.connectStage)
        v.connect() // second tap
        runCurrent()
        assertEquals(ConnectStage.IDLE, v.ui.value.connectStage)
        assertFalse(v.ui.value.busy)
        assertNull(v.ui.value.message)
        env.api = portal
        advanceTimeBy(120_000)
        assertTrue("no login after cancelling", portal.calls.isEmpty())
    }

    @Test fun leavingTheScreenCancelsTheWait() = runTest {
        val portal = Portal()
        val env = Env(null)
        val v = vm(env, Assist(sdkInt = 34, wifiEnabled = false))
        v.connect()
        advanceTimeBy(5_000)
        v.cancelWait()
        runCurrent()
        assertEquals(ConnectStage.IDLE, v.ui.value.connectStage)
        env.api = portal
        advanceTimeBy(120_000)
        assertTrue(portal.calls.isEmpty())
        v.cancelWait() // no-op when idle
    }

    @Test fun legacyApiSwitchesWifiOnItselfWithoutAPanel() = runTest {
        val effects = mutableListOf<HomeEffect>()
        val assist = Assist(sdkInt = 27, wifiEnabled = false)
        val v = vm(Env(null), assist, effects)
        v.connect()
        advanceTimeBy(1_000)
        assertTrue("enable" in assist.calls)
        assertTrue("suggest" !in assist.calls)
        assertTrue(effects.isEmpty())
        assertEquals(R.string.join_hint_enabling, v.ui.value.joinHint)
        v.cancelWait()
        settle()
    }

    @Test fun legacyApiThatRefusesToSwitchWifiOnOpensSettings() = runTest {
        val effects = mutableListOf<HomeEffect>()
        val v = vm(Env(null), Assist(sdkInt = 28, wifiEnabled = false, enableWorks = false), effects)
        v.connect()
        advanceTimeBy(1_000)
        assertEquals(listOf<HomeEffect>(HomeEffect.OpenWifiSettings), effects)
        v.cancelWait()
        settle()
    }

    @Test fun legacyApiWifiOnOpensWifiSettings() = runTest {
        val effects = mutableListOf<HomeEffect>()
        val v = vm(Env(null), Assist(sdkInt = 26, wifiEnabled = true), effects)
        v.connect()
        advanceTimeBy(1_000)
        assertEquals(listOf<HomeEffect>(HomeEffect.OpenWifiSettings), effects)
        v.cancelWait()
        settle()
    }

    @Test fun nothingButAnExplicitTapEverOpensPanelsOrWaits() = runTest {
        val assist = Assist(sdkInt = 34, wifiEnabled = false)
        val effects = mutableListOf<HomeEffect>()
        val env = Env(null)
        val v = vm(env, assist, effects, checkOnStart = true) // start
        settle()
        v.refresh(force = true); settle()
        v.refresh(); settle()
        v.disconnect(); settle()
        v.selectProfile("a"); settle()
        assertTrue("no Wi-Fi help calls: ${assist.calls}", assist.calls.isEmpty())
        assertTrue(effects.isEmpty())
        assertEquals(ConnectStage.IDLE, v.ui.value.connectStage)
        assertEquals(Status.NOT_ON_GSB, v.ui.value.status)
    }

    @Test fun withoutAnAssistTheTapOnlyReportsNotOnGsb() = runTest {
        val v = vm(Env(null), assist = null)
        v.connect(); settle()
        assertEquals(R.string.msg_not_on_gsb, v.ui.value.message)
        assertEquals(Status.NOT_ON_GSB, v.ui.value.status)
        assertEquals(ConnectStage.IDLE, v.ui.value.connectStage)
    }

    private companion object {
        val LOGGED_IN = PortalState.LoggedIn(
            "Ad",
            listOf(QuotaPackage(PackageType.TOTAL, 2048.0, 422.0, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), 86_400)),
        )
    }
}
