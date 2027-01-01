package com.armageddon.yonetici

import com.armageddon.yonetici.data.Prefs
import com.armageddon.yonetici.data.Release
import com.armageddon.yonetici.data.ThemeMode
import com.armageddon.yonetici.data.Trash
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class StableUpgradeTest {
    @Test fun saved132SettingsArePreservedWithoutMigrationOrReset() {
        assumeFalse(BuildConfig.TEST_CHANNEL)
        val app = RuntimeEnvironment.getApplication()
        val store = app.getSharedPreferences("settings", 0)
        val sample = "/storage/emulated/0/Documents/fixture"
        assertTrue(store.edit().putString("theme", "LIGHT")
            .putBoolean("grid", true).putBoolean("askDelete", false)
            .putInt("trashDays", 7).putBoolean("updates", true)
            .putString("fav", JSONArray(listOf(sample)).toString()).commit())
        val before = store.all.toMap()
        val current = Prefs(app).value
        assertEquals(ThemeMode.LIGHT, current.theme)
        assertTrue(current.grid)
        assertFalse(current.askDelete)
        assertEquals(7, current.trashDays)
        assertEquals(listOf(sample), current.favorites)
        assertTrue(current.updates)
        assertEquals(before, store.all)
        assertEquals(".armageddon_trash", Trash.DIR)
        assertEquals("com.armageddon.yonetici", BuildConfig.APPLICATION_ID)
        assertEquals(10, BuildConfig.VERSION_CODE)
        assertEquals("1.3.3", BuildConfig.VERSION_NAME)
    }

    @Test fun stableUpdaterRecognizesNewStableReleaseButNeverTestPrerelease() {
        val url = "https://github.com/SamulVanunu/armageddon-yonetici/releases/download/v1.3.3/Armageddon-Yonetici-1.3.3.apk"
        val release = JSONObject().put("tag_name", "v1.3.3").put("prerelease", false)
            .put("draft", false).put("assets", JSONArray().put(JSONObject()
                .put("name", "Armageddon-Yonetici-1.3.3.apk").put("browser_download_url", url)
                .put("digest", "sha256:" + "a".repeat(64)).put("size", 15_000_000L)))
        val parsed = requireNotNull(Release.github(release))
        assertEquals(url, parsed.url)
        assertEquals("1.3.3", parsed.version)
        assertTrue(Release.newer(parsed.version, "1.3.2"))
        assertFalse(Release.newer(parsed.version, "1.3.3"))
        assertNull(Release.github(release.put("prerelease", true)))
    }
}
