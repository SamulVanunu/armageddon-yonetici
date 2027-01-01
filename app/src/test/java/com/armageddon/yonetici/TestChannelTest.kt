package com.armageddon.yonetici

import com.armageddon.yonetici.data.Release
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TestChannelTest {
    private val hash = "a".repeat(64)
    private fun release(code: Int, version: String = "1.3.3-test.3"): JSONObject {
        val tag = "test-$code-$version"
        return JSONObject().put("draft", false).put("prerelease", true).put("tag_name", tag)
            .put("body", "- Test")
            .put("assets", JSONArray().put(JSONObject().put("name", "Armageddon-Yonetici-TEST.apk")
                .put("browser_download_url", "https://github.com/SamulVanunu/armageddon-yonetici/releases/download/$tag/Armageddon-Yonetici-TEST.apk")
                .put("digest", "sha256:$hash").put("size", 123456L)))
    }
    @Test fun selectsHighestNewerCodeRegardlessOfOrder() {
        val r = Release.testReleases(JSONArray().put(release(13, "1.3.3-test.4")).put(release(12)).put(release(11)), 11)!!
        assertEquals(13, r.testCode)
        assertEquals("1.3.3-test.4", r.version)
        assertEquals(hash, r.hash)
        assertEquals(r, Release.of(r.json()))
    }
    @Test fun rejectsStableDraftDowngradeAndWrongTag() {
        val a = JSONArray().put(release(12).put("prerelease", false))
            .put(release(13).put("draft", true)).put(release(11))
            .put(release(14).put("tag_name", "v1.4.0"))
        assertNull(Release.testReleases(a, 11))
        assertNull(Release.github(release(12)))
    }
    @Test fun rejectsUntrustedUrlMissingDigestAndDuplicateAssets() {
        val a = release(12); a.getJSONArray("assets").getJSONObject(0).put("browser_download_url", "https://evil.example/TEST.apk")
        val b = release(13); b.getJSONArray("assets").getJSONObject(0).remove("digest")
        val c = release(14); c.getJSONArray("assets").put(c.getJSONArray("assets").getJSONObject(0))
        val d = release(15); d.getJSONArray("assets").getJSONObject(0).put("size", 0)
        assertNull(Release.testReleases(JSONArray().put(a).put(b).put(c).put(d), 11))
    }
    @Test fun rejectsConflictingLatestCodes() {
        assertNull(Release.testReleases(JSONArray().put(release(12)).put(release(12, "1.3.4-test.1")), 11))
    }
}
