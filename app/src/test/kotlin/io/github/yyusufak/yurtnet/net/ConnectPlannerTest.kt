package io.github.yyusufak.yurtnet.net

import io.github.yyusufak.yurtnet.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectPlannerTest {

    private val apis = listOf(26, 27, 28, 29, 30, 33, 36)

    private fun join(wifiEnabled: Boolean, sdk: Int) =
        ConnectPlanner.decide(onGsb = false, wifiEnabled = wifiEnabled, sdkInt = sdk) as ConnectStep.Join

    @Test fun onGsbJustLogsInWhateverTheRest() {
        for (sdk in apis) for (wifi in listOf(true, false)) {
            assertEquals(ConnectStep.Login, ConnectPlanner.decide(onGsb = true, wifiEnabled = wifi, sdkInt = sdk))
        }
    }

    @Test fun modernApiWifiOffOpensThePanelAndSuggests() {
        for (sdk in apis.filter { it >= 29 }) {
            val step = join(wifiEnabled = false, sdk = sdk)
            assertFalse("apps cannot switch Wi-Fi on from API 29", step.enableDirectly)
            assertTrue(step.suggest)
            assertEquals(JoinPanel.WIFI_PANEL, step.panel)
            assertEquals(R.string.join_hint_turn_on_wifi, step.hint)
        }
    }

    @Test fun modernApiWifiOnStillOpensThePanelBecauseSuggestionsDoNotSwitchNetworks() {
        for (sdk in apis.filter { it >= 29 }) {
            val step = join(wifiEnabled = true, sdk = sdk)
            assertFalse(step.enableDirectly)
            assertTrue(step.suggest)
            assertEquals(JoinPanel.WIFI_PANEL, step.panel)
            assertEquals(R.string.join_hint_pick_gsb, step.hint)
        }
    }

    @Test fun legacyApiWifiOffSwitchesItOnItself() {
        for (sdk in apis.filter { it < 29 }) {
            val step = join(wifiEnabled = false, sdk = sdk)
            assertTrue(step.enableDirectly)
            assertFalse("no suggestions below API 29", step.suggest)
            assertEquals(JoinPanel.NONE, step.panel)
        }
    }

    @Test fun legacyApiWifiOnOpensWifiSettings() {
        for (sdk in apis.filter { it < 29 }) {
            val step = join(wifiEnabled = true, sdk = sdk)
            assertFalse(step.enableDirectly)
            assertFalse(step.suggest)
            assertEquals(JoinPanel.WIFI_SETTINGS, step.panel)
        }
    }

    @Test fun refusedEnableFallsBackToSettings() {
        val step = ConnectPlanner.afterEnableFailed(join(wifiEnabled = false, sdk = 27))
        assertFalse(step.enableDirectly)
        assertEquals(JoinPanel.WIFI_SETTINGS, step.panel)
        assertEquals(R.string.join_hint_turn_on_wifi, step.hint)
    }
}
