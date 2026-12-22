package io.github.yyusufak.yurtnet.core

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.URLDecoder

class PasswordResetTest {
    private val store = object : CookieStore {
        var saved = emptyList<okhttp3.Cookie>()
        override fun load() = saved
        override fun save(cookies: List<okhttp3.Cookie>) {
            saved = cookies
        }
    }
    private lateinit var server: MockWebServer
    private lateinit var portal: PortalClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        portal = PortalClient(PortalClient.defaultHttp(), store, server.url("/"))
    }

    @After
    fun tearDown() = server.shutdown()

    private val page = checkNotNull(javaClass.getResourceAsStream("/fixtures/password_reset.html"))
        .use { String(it.readBytes(), Charsets.UTF_8) }

    private fun answer(body: String) = MockResponse().setHeader("Content-Type", "text/xml; charset=UTF-8")
        .setBody("<?xml version='1.0' encoding='UTF-8'?><partial-response><changes>$body</changes></partial-response>")

    private fun message(severity: String, text: String) = answer(
        """<update id="javax.faces.ViewRoot"><![CDATA[<html><body><div class="ui-messages ui-widget">""" +
            """<div class="ui-messages-$severity ui-corner-all"><ul><li><span class="ui-messages-$severity-summary">$text</span></li></ul></div></div></body></html>]]></update>""",
    )

    private fun reset(pageHtml: String = page, vararg responses: MockResponse): ResetResult = runBlocking {
        server.enqueue(MockResponse().setHeader("Content-Type", "text/html; charset=UTF-8").setBody(pageHtml))
        responses.forEach(server::enqueue)
        portal.resetPassword("12345678901", "temp 1&2", "Yeni=Sifre3")
    }

    @Test
    fun postsTheFourFieldsWithTheUpdateButton() {
        assertEquals(ResetResult.Success, reset(responses = arrayOf(message("info", "Şifreniz güncellendi"))))

        assertEquals("/forgetPasswordEdevlet.html", server.takeRequest().path)
        val post = server.takeRequest()
        assertEquals("/forgetPasswordEdevlet.html", post.path)
        assertEquals("partial/ajax", post.getHeader("Faces-Request"))
        val fields = post.body.readUtf8().split("&").map { it.split("=", limit = 2) }
            .associate { URLDecoder.decode(it[0], "UTF-8") to URLDecoder.decode(it[1], "UTF-8") }
        assertEquals("12345678901", fields["passwordForgetForm:usernameForUpdate"])
        assertEquals("temp 1&2", fields["passwordForgetForm:txtGeciciSifre"])
        assertEquals("Yeni=Sifre3", fields["passwordForgetForm:txtYeniParola"])
        assertEquals("Yeni=Sifre3", fields["passwordForgetForm:txtParolaDogrulama"])
        assertEquals("passwordForgetForm:j_idt36", fields["javax.faces.source"])
        assertEquals("passwordForgetForm", fields["passwordForgetForm"])
        assertEquals("VS123", fields["javax.faces.ViewState"])
    }

    @Test
    fun findsTheTurkishButtonToo() {
        val turkish = page.replace(">Update Password<", ">Şifreyi Güncelle<")
        assertEquals(ResetResult.Success, reset(turkish, message("info", "Tamam")))
    }

    @Test
    fun anErrorMessageIsARefusalWithThePortalsWords() {
        assertEquals(ResetResult.Rejected("Geçici şifre hatalı"), reset(responses = arrayOf(message("error", "Geçici şifre hatalı"))))
    }

    @Test
    fun aRedirectMeansDone() {
        val redirect = MockResponse().setBody("""<?xml version='1.0'?><partial-response><redirect url="/login.html"></redirect></partial-response>""")
        assertEquals(ResetResult.Success, reset(responses = arrayOf(redirect)))
    }

    @Test
    fun anAnswerWithoutAnyMessageIsNotCalledSuccess() {
        assertEquals(ResetResult.Unconfirmed, reset(responses = arrayOf(answer("<update id=\"x\"><![CDATA[<div></div>]]></update>"))))
    }

    @Test
    fun aLostAnswerAfterSendingIsUnconfirmed() {
        assertEquals(ResetResult.Unconfirmed, reset(responses = arrayOf(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))))
    }

    @Test
    fun aPageWithoutTheFormSendsNothing() {
        assertTrue(reset("<html><body>bakım</body></html>") is ResetResult.Error)
        assertEquals(1, server.requestCount)
    }
}
