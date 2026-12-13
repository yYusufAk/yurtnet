package io.github.yyusufak.yurtnet.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseParserTest {
    private val json = javaClass.getResource("/fixtures/github_release.json")!!.readText()
    private val hex = "a".repeat(64)
    private val sums = "$hex  yurtnet-1.1.0.apk\n"
    private val apkUrl = "https://github.com/yYusufAk/yurtnet/releases/download/v1.1.0/yurtnet-1.1.0.apk"

    @Test fun parsesTagApkAndDigest() {
        assertEquals(Release("v1.1.0", apkUrl, hex), ReleaseParser.parse(json, sums))
    }

    @Test fun findsTagAndSumsUrl() {
        assertEquals("v1.1.0", ReleaseParser.tag(json))
        assertEquals("https://github.com/yYusufAk/yurtnet/releases/download/v1.1.0/SHA256SUMS", ReleaseParser.sumsUrl(json))
    }

    @Test fun digestIsLowercasedAndOtherLinesAreIgnored() {
        val upper = "ABCDEF0123456789".repeat(4)
        val text = "${"b".repeat(64)}  yurtnet-1.0.0.apk\r\n$upper *yurtnet-1.1.0.apk\r\n"
        assertEquals(upper.lowercase(), ReleaseParser.parse(json, text)?.sha256)
    }

    @Test fun noApkAssetMeansNull() {
        val without = json.replace("yurtnet-1.1.0.apk\",\n      \"size\"", "other.zip\",\n      \"size\"")
        assertNull(ReleaseParser.parse(without, sums))
    }

    @Test fun apkNamedForAnotherVersionMeansNull() {
        assertNull(ReleaseParser.parse(json.replace("\"tag_name\": \"v1.1.0\"", "\"tag_name\": \"v1.2.0\""), sums))
    }

    @Test fun noDigestForTheApkMeansNull() {
        assertNull(ReleaseParser.parse(json, ""))
        assertNull(ReleaseParser.parse(json, "$hex  yurtnet-1.0.0.apk\n"))
        assertNull(ReleaseParser.parse(json, "nothex  yurtnet-1.1.0.apk\n"))
        assertNull(ReleaseParser.parse(json, "${"a".repeat(63)}  yurtnet-1.1.0.apk\n"))
    }

    @Test fun draftsAndPrereleasesAreIgnored() {
        assertNull(ReleaseParser.parse(json.replace("\"draft\": false", "\"draft\": true"), sums))
        assertNull(ReleaseParser.parse(json.replace("\"prerelease\": false", "\"prerelease\": true"), sums))
    }

    @Test fun oddTagsAreRejected() {
        for (bad in listOf("latest", "v1.1.0-beta", "../v1", "")) {
            assertNull(bad, ReleaseParser.parse(json.replace("\"tag_name\": \"v1.1.0\"", "\"tag_name\": \"$bad\""), sums))
            assertNull(bad, ReleaseParser.tag(json.replace("\"tag_name\": \"v1.1.0\"", "\"tag_name\": \"$bad\"")))
        }
    }

    @Test fun garbageNeverThrows() {
        assertNull(ReleaseParser.parse("", sums))
        assertNull(ReleaseParser.parse("not json", sums))
        assertNull(ReleaseParser.parse("[]", sums))
        assertNull(ReleaseParser.parse("{\"message\":\"Not Found\"}", sums))
        assertNull(ReleaseParser.parse("{\"tag_name\":5,\"assets\":\"x\"}", sums))
        assertNull(ReleaseParser.tag("{"))
        assertNull(ReleaseParser.sumsUrl("{"))
    }
}
