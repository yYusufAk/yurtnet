package io.github.yyusufak.yurtnet.core

import java.text.Collator
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CitiesTest {
    @Test fun has81ProvincesWithUniqueAsciiKeys() {
        assertEquals(81, Cities.all.size)
        assertEquals(81, Cities.all.map { it.key }.toSet().size)
        assertEquals(81, Cities.all.map { it.name }.toSet().size)
        Cities.all.forEach { assertTrue("key ${it.key}", it.key.matches(Regex("[a-z]+"))) }
    }

    @Test fun keysFollowTheIndexConvention() {
        assertEquals("istanbul", Cities.byKey("istanbul")!!.key)
        assertEquals("İstanbul", Cities.byKey("istanbul")!!.name)
        assertEquals("Şanlıurfa", Cities.byKey("sanliurfa")!!.name)
        assertEquals("izmir", Cities.all.first { it.name == "İzmir" }.key)
        assertEquals("igdir", Cities.all.first { it.name == "Iğdır" }.key)
        assertEquals("kahramanmaras", Cities.all.first { it.name == "Kahramanmaraş" }.key)
        assertNull(Cities.byKey("atlantis"))
        assertNull(Cities.byKey("İstanbul"))
    }

    @Test fun sortedByTurkishCollation() {
        val names = Cities.all.map { it.name }
        assertEquals(names.sortedWith(Collator.getInstance(Locale.forLanguageTag("tr-TR"))), names)
        // The Turkish alphabet puts Ç after C, Ş after S and dotless I before dotted İ.
        assertTrue(names.indexOf("Bursa") < names.indexOf("Çanakkale"))
        assertTrue(names.indexOf("Çorum") < names.indexOf("Denizli"))
        assertTrue(names.indexOf("Samsun") < names.indexOf("Şanlıurfa"))
        assertTrue(names.indexOf("Şırnak") < names.indexOf("Tekirdağ"))
        assertTrue(names.indexOf("Isparta") < names.indexOf("İstanbul"))
        assertTrue(names.indexOf("İzmir") < names.indexOf("Kahramanmaraş"))
    }

    @Test fun searchIsTurkishAware() {
        assertEquals(listOf("Isparta"), Cities.search("ISPARTA").map { it.name })
        assertEquals(listOf("İstanbul"), Cities.search("İSTAN").map { it.name })
        assertEquals(listOf("İstanbul"), Cities.search("istan").map { it.name })
        assertEquals(listOf("Şanlıurfa"), Cities.search("şanlı").map { it.name })
        assertEquals(listOf("Iğdır"), Cities.search("IĞDIR").map { it.name })
    }

    @Test fun searchMatchesAsciiFoldedInput() {
        assertEquals(listOf("Şanlıurfa"), Cities.search("sanliurfa").map { it.name })
        assertEquals(listOf("Şanlıurfa"), Cities.search("SANLIURFA").map { it.name })
        assertEquals(listOf("Iğdır"), Cities.search("igdir").map { it.name })
        assertEquals(listOf("İstanbul"), Cities.search("istanbul").map { it.name })
        assertTrue(Cities.search("cor").any { it.name == "Çorum" })
    }

    @Test fun blankSearchReturnsAllAndNoMatchReturnsNone() {
        assertEquals(Cities.all, Cities.search(""))
        assertEquals(Cities.all, Cities.search("   "))
        assertTrue(Cities.search("zzz").isEmpty())
    }
}
