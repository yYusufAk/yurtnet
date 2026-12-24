package io.github.yyusufak.yurtnet.service

import io.github.yyusufak.yurtnet.core.LoginResult
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OldSessionTest {
    private val limit = LoginResult.DeviceLimit(emptyList())

    /** Answers in order; the last one repeats. */
    private class Portal(private vararg val answers: LoginResult?) {
        var tries = 0
        fun login(): LoginResult? = answers[minOf(tries++, answers.size - 1)]
    }

    @Test fun ourOwnOldSessionIsWaitedOut() = runTest {
        val portal = Portal(limit, limit, LoginResult.Success)
        assertEquals(LoginResult.Success, loginPastOldSession { portal.login() })
        assertEquals(3, portal.tries)
        assertEquals(10_000L, currentTime)
    }

    @Test fun anotherDeviceIsReportedAfterTheLastTry() = runTest {
        val portal = Portal(limit)
        assertEquals(limit, loginPastOldSession { portal.login() })
        assertEquals(5, portal.tries)
        assertEquals(30_000L, currentTime)
    }

    @Test fun everyOtherAnswerIsFinalAtOnce() = runTest {
        for (answer in listOf(LoginResult.Success, LoginResult.WrongCredentials("x"), LoginResult.Rejected("x"), LoginResult.Error(IOException()))) {
            val portal = Portal(answer)
            assertEquals(answer, loginPastOldSession { portal.login() })
            assertEquals(1, portal.tries)
        }
        assertEquals(0L, currentTime)
    }

    @Test fun aRefusalOnALaterTryEndsIt() = runTest {
        val refused = LoginResult.Rejected("x")
        val portal = Portal(limit, refused, LoginResult.Success)
        assertEquals(refused, loginPastOldSession { portal.login() })
        assertEquals(2, portal.tries)
    }

    @Test fun aBusyGateFirstIsForTheCallerAndLaterKeepsTheAnswer() = runTest {
        assertNull(loginPastOldSession { null })
        val portal = Portal(limit, null, LoginResult.Success)
        assertEquals(LoginResult.Success, loginPastOldSession { portal.login() })
        assertEquals(3, portal.tries)
    }
}
