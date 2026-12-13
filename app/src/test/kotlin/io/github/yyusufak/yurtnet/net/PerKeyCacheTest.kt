package io.github.yyusufak.yurtnet.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class PerKeyCacheTest {
    private var created = 0
    private val cache = PerKeyCache<Long, Any> { created++; Any() }

    @Test fun `same key reuses one instance`() {
        val a = cache.get(1L, listOf(1L))
        assertSame(a, cache.get(1L, listOf(1L)))
        assertEquals(1, created)
    }

    @Test fun `different keys get different instances`() {
        assertNotSame(cache.get(1L, listOf(1L, 2L)), cache.get(2L, listOf(1L, 2L)))
        assertEquals(2, cache.size())
    }

    @Test fun `entries of vanished keys are evicted`() {
        val old = cache.get(1L, listOf(1L))
        cache.get(2L, listOf(2L))
        assertEquals(1, cache.size())
        assertNotSame(old, cache.get(1L, listOf(1L, 2L)))
        assertEquals(3, created)
    }

    @Test fun `requested key survives even if not in alive list`() {
        val a = cache.get(5L, emptyList())
        assertSame(a, cache.get(5L, emptyList()))
    }
}
