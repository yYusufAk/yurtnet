package io.github.yyusufak.yurtnet.core

import java.time.LocalDate
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BizClientTest {
    private val server = MockWebServer()
    private lateinit var client: BizClient

    @Before fun setUp() {
        server.start()
        client = BizClient(OkHttpClient.Builder().readTimeout(1, TimeUnit.SECONDS).build(), server.url("/"))
    }

    @After fun tearDown() = server.shutdown()

    private fun answer(body: String, code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(body))

    private fun d(day: Int) = LocalDate.of(2026, 12, day)

    private val request = LeaveRequest(LeaveRange(d(24), d(26)), "Eve gidiyorum", "05550000000", "77")

    @Test fun signInUrlMustBeGsbOverHttps() = runBlocking {
        answer("""{"loginUrl":"https://giris.gsb.gov.tr/?appid=X"}""")
        assertEquals(BizResult.Ok("https://giris.gsb.gov.tr/?appid=X"), client.signInUrl())
        answer("""{"loginUrl":"https://giris.gsb.gov.tr.example.com/"}""")
        assertEquals(BizResult.Failed, client.signInUrl())
        answer("""{"loginUrl":"http://giris.gsb.gov.tr/"}""")
        assertEquals(BizResult.Failed, client.signInUrl())
    }

    @Test fun signInTokenOnlyFromTheRealReturnAddress() {
        assertEquals("a+b", BizClient.signInToken("https://biz.gsb.gov.tr/edevlet?token=a%2Bb"))
        assertEquals("abc", BizClient.signInToken("https://biz.gsb.gov.tr/edevlet/?token=abc&targetUrl=x"))
        assertNull(BizClient.signInToken("https://biz.gsb.gov.tr/edevlet?token="))
        assertNull(BizClient.signInToken("http://biz.gsb.gov.tr/edevlet?token=abc"))
        assertNull(BizClient.signInToken("https://biz.gsb.gov.tr.example.com/edevlet?token=abc"))
        assertNull(BizClient.signInToken("https://giris.turkiye.gov.tr/Giris?token=abc"))
    }

    @Test fun sessionTakesTheTokenAndItsExpiry() = runBlocking {
        val payload = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"exp":1798000000}""".toByteArray())
        answer("""{"resultType":0,"token":"h.$payload.s","fullName":"X"}""")
        val session = (client.openSession("one") as BizResult.Ok).value
        assertEquals("h.$payload.s", session.token)
        assertEquals(1_798_000_000_000L, session.expiresAtMs)
        assertFalse(session.toString().contains(payload))
        val sent = server.takeRequest()
        assertEquals("/Account/VerifyToken", sent.path)
        assertEquals("""{"token":"one"}""", sent.body.readUtf8())
        answer("""{"resultType":1,"resultMessage":"Olmadı","token":null}""")
        assertEquals(BizResult.Refused("Olmadı"), client.openSession("two"))
    }

    @Test fun opaqueTokenHasNoExpiry() {
        assertNull(BizClient.expiry("abc"))
        assertNull(BizClient.expiry("a.%%%.c"))
    }

    @Test fun studentAddressesNewestFirst() = runBlocking {
        answer("""{"data":{"yurt":{"ad":"Y"},"mesaj":"","ogrencI_IZINLER_EVCI":[{"id":1,"adres":"A","ilfk":55},{"id":2,"adres":"B"},{"adres":"idsiz"}]}}""")
        val s = (client.student("t") as BizResult.Ok).value
        assertTrue(s.inDorm)
        assertNull(s.message)
        assertEquals(listOf(LeaveAddress("2", "B", null), LeaveAddress("1", "A", "55")), s.addresses)
        assertEquals("Bearer t", server.takeRequest().getHeader("Authorization"))
    }

    @Test fun studentWithoutADorm() = runBlocking {
        answer("""{"data":{"ogrenci":null,"yurt":null,"mesaj":"Yurt kaydı yok"}}""")
        assertEquals(BizResult.Ok(Student(false, "Yurt kaydı yok", emptyList())), client.student("t"))
    }

    /** The shape seen on 24 December 2026: ids are UUIDs and the status is a decimal. */
    @Test fun statusWrittenAsDecimal() = runBlocking<Unit> {
        answer("""{"data":[{"id":"00000000-0000-4000-8000-000000000001","baslangictarihi":"2027-01-09T00:00:00","bitistarihi":"2027-01-10T00:00:00","durum":1.0,"tip":12.0}],"resultType":0}""")
        val row = (client.leaves("t") as BizResult.Ok).value.single()
        assertEquals(LeaveStatus.PENDING, row.status)
        assertEquals("00000000-0000-4000-8000-000000000001", row.requestId)
        assertEquals(true, row.canCancel())
    }

    @Test fun unreadableListIsNotAnEmptyOne() = runBlocking<Unit> {
        answer("""{"data":[{"id":"1","durum":"yeni"}],"resultType":0}""")
        assertEquals(BizResult.Failed, client.leaves("t"))
    }

    @Test fun leavesAreReadAndSorted() = runBlocking {
        answer(
            """{"data":[
              {"id":1,"izinid":10,"durum":2,"baslangictarihi":"2026-12-04T00:00:00","bitistarihi":"2026-12-06T00:00:00"},
              {"id":2,"izinid":null,"durum":1,"baslangictarihi":"2026-12-24T21:00:00Z","bitistarihi":"2026-12-26T21:00:00Z"},
              {"id":3,"durum":3,"baslangictarihi":"2026-11-01T00:00:00","bitistarihi":"2026-11-02T00:00:00"},
              {"id":4,"durum":4,"baslangictarihi":"2026-10-01T00:00:00+03:00","bitistarihi":"2026-10-02T00:00:00+03:00"},
              {"id":5,"durum":1,"baslangictarihi":null}]}""",
        )
        val list = (client.leaves("t") as BizResult.Ok).value
        assertEquals(listOf("2", "1", "3", "4"), list.map { it.requestId })
        assertEquals(LeaveRange(d(25), d(27)), list[0].range)
        assertEquals(listOf(LeaveStatus.PENDING, LeaveStatus.APPROVED, LeaveStatus.REJECTED, LeaveStatus.CANCELLED), list.map { it.status })
        assertTrue(list[0].canCancel())
        assertFalse(list[0].canEnd(d(25)))
        assertTrue(list[1].canEnd(d(6)))
        assertFalse(list[1].canEnd(d(7)))
        assertFalse(list[1].canCancel())
    }

    @Test fun leaveDaysText() = runBlocking {
        answer("""{"data":"12 / 45"}""")
        assertEquals(BizResult.Ok(LeaveDays(12, 45)), client.leaveDays("t"))
        answer("""{"data":null}""")
        assertEquals(BizResult.Ok(null), client.leaveDays("t"))
    }

    @Test fun requestSendsTheChosenDaysAsTheSiteDoes() = runBlocking {
        answer("""{"data":{"success":true,"message":"Talebiniz alındı"}}""")
        assertEquals(BizResult.Ok("Talebiniz alındı"), client.requestLeave("t", request))
        val sent = server.takeRequest()
        assertEquals("/KYK/IzinTalepKaydet", sent.path)
        assertEquals(
            """{"baslangic":"2026-12-24T00:00:00.000Z","bitis":"2026-12-26T00:00:00.000Z","aciklama":"Eve gidiyorum","telefon":"05550000000","evciId":"77"}""",
            sent.body.readUtf8(),
        )
    }

    @Test fun requestIsOnlyASuccessWhenTheServiceSaysSo() = runBlocking {
        answer("""{"data":{"success":false,"message":"İzin hakkınız yok"}}""")
        assertEquals(BizResult.Refused("İzin hakkınız yok"), client.requestLeave("t", request))
        answer("""{"data":null}""")
        assertEquals(BizResult.Failed, client.requestLeave("t", request))
        answer("<html>bakım</html>")
        assertEquals(BizResult.Failed, client.requestLeave("t", request))
        answer("{}", 401)
        assertEquals(BizResult.SignedOut, client.requestLeave("t", request))
    }

    @Test fun aRequestIsNeverSentTwice() = runBlocking {
        answer("""{"data":"1 / 45"}""")
        client.leaveDays("t") // leaves a pooled connection behind
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        answer("""{"data":{"success":true}}""")
        assertEquals(BizResult.Failed, client.requestLeave("t", request))
        assertEquals(2, server.requestCount)
    }

    @Test fun cancelAndEndUseTheirOwnAddress() = runBlocking {
        answer("""{"data":[]}""")
        assertEquals(BizResult.Ok(Unit), client.cancelRequest("t", "5"))
        server.takeRequest().let { assertEquals("/KYK/IzinTalepSil {\"id\":5}", it.path + " " + it.body.readUtf8()) }
        answer("""{"data":{"success":false,"message":"Olmaz"}}""")
        assertEquals(BizResult.Refused("Olmaz"), client.endLeave("t", "9"))
        server.takeRequest().let { assertEquals("/KYK/IzinBoz {\"id\":9}", it.path + " " + it.body.readUtf8()) }
    }

    @Test fun citiesAndNewAddress() = runBlocking {
        answer("""{"data":[{"id":55,"iL_AD":"SAMSUN"}]}""")
        assertEquals(BizResult.Ok(listOf(BizCity("55", "SAMSUN"))), client.cities("t"))
        server.takeRequest()
        answer("""{"resultType":0,"resultMessage":null,"data":null}""")
        assertEquals(BizResult.Ok(Unit), client.addAddress("t", "55", "Ev"))
        assertEquals("""{"ilId":"55","adresMetni":"Ev"}""", server.takeRequest().body.readUtf8())
    }
}
