package app.mediaauto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {
    @Test
    fun comparesVersionsAsNumbers() {
        assertTrue(isNewer("1.10", "1.9"))
        assertTrue(isNewer("v1.2.0", "1.1.0"))
        assertTrue(isNewer("1.1.1", "1.1"))
        assertFalse(isNewer("v1.2", "1.2.0"))
        assertFalse(isNewer("1.9", "1.10"))
        for (tag in listOf("", "2", "v", "latest", "2.0-beta", "2..0", "vv2.0", "2.0 ", "9999999999.0")) {
            assertFalse(tag, isNewer(tag, "1.0"))
        }
    }

    private val digest = "sha256:" + "AB".repeat(32)
    private val url = "https://github.com/DCDie/mediateka-auto/releases/download/v1.2.0/app.apk"

    private fun asset(name: String = "app.apk", digest: String? = this.digest, url: String = this.url, size: Long = 5) =
        """{"name":"$name","size":$size,"browser_download_url":"$url"""" +
            (digest?.let { ""","digest":"$it"""" } ?: "") + "}"

    private fun release(vararg assets: String, tag: String = "v1.2.0", body: String = "null") =
        """{"tag_name":"$tag","body":$body,"assets":[${assets.joinToString(",")}]}"""

    @Test
    fun readsRelease() {
        assertEquals(
            Release("1.2.0", "", url, 5, "ab".repeat(32)),
            parseRelease(release(asset("notes.txt"), asset())),
        )
        assertEquals(2001, parseRelease(release(asset(), body = "\"${"x".repeat(3000)}\""))!!.notes.length)
    }

    @Test
    fun refusesUnusableRelease() {
        assertNull(parseRelease(release()))
        assertNull(parseRelease(release(asset("notes.txt"))))
        assertNull(parseRelease(release(asset(), asset("other.apk"))))
        assertNull(parseRelease(release(asset(digest = null))))
        assertNull(parseRelease(release(asset(digest = "sha1:abc"))))
        assertNull(parseRelease(release(asset(url = "https://example.com/app.apk"))))
        assertNull(parseRelease(release(asset(size = 300L * 1024 * 1024))))
        assertNull(parseRelease(release(asset(), tag = "nightly")))
    }

    @Test
    fun allowsOnlyGithubOverHttps() {
        assertNotNull(allowedDownloadUrl(url))
        assertNotNull(allowedDownloadUrl("https://release-assets.githubusercontent.com/x?sig=1"))
        for (bad in listOf(
            "http://github.com/a",
            "https://github.com.evil.com/a",
            "https://evilgithub.com/a",
            "https://api.github.com/a",
            "https://githubusercontent.com/a",
            "https://evilgithubusercontent.com/a",
            "https://github.com@evil.com/a",
            "https://user@github.com/a",
            "file:///sdcard/a.apk",
        )) {
            assertNull(bad, allowedDownloadUrl(bad))
        }
    }

    @Test
    fun checksOncePerDay() {
        val day = 24L * 60 * 60 * 1000
        assertTrue(checkDue(now = 10 * day, last = 0))
        assertFalse(checkDue(now = 10 * day, last = 10 * day - day + 1))
        assertTrue(checkDue(now = 10 * day, last = 9 * day))
        assertTrue(checkDue(now = day, last = 2 * day))
    }
}
