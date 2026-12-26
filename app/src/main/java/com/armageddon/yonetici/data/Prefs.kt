package com.armageddon.yonetici.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class TvMode { AUTO, ON, OFF }

data class Settings(
    val theme: ThemeMode = ThemeMode.DARK,
    val grid: Boolean = false,
    val sort: Sort = Sort(),
    val showHidden: Boolean = false,
    val trashDays: Int = 30,
    val appLock: Boolean = false,
    val favorites: List<String> = emptyList(),
    val tv: TvMode = TvMode.AUTO,
)

class Prefs(c: Context) {
    private val sp = c.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<Settings> = _state
    val value get() = _state.value

    private inline fun <reified T : Enum<T>> enumOf(key: String, def: T): T =
        enumValues<T>().firstOrNull { it.name == sp.getString(key, null) } ?: def

    private fun load() = Settings(
        theme = enumOf("theme", ThemeMode.DARK),
        grid = sp.getBoolean("grid", false),
        sort = Sort(enumOf("sortBy", SortBy.NAME), sp.getBoolean("sortDesc", false)),
        showHidden = sp.getBoolean("hidden", false),
        trashDays = sp.getInt("trashDays", 30),
        appLock = sp.getBoolean("appLock", false),
        favorites = runCatching { JSONArray(sp.getString("fav", "[]")).let { a -> List(a.length()) { a.getString(it) } } }.getOrDefault(emptyList()),
        tv = enumOf("tv", TvMode.AUTO),
    )

    fun update(f: (Settings) -> Settings) {
        val s = f(_state.value)
        _state.value = s
        sp.edit().putString("theme", s.theme.name).putString("tv", s.tv.name).putBoolean("grid", s.grid)
            .putString("sortBy", s.sort.by.name).putBoolean("sortDesc", s.sort.descending)
            .putBoolean("hidden", s.showHidden).putInt("trashDays", s.trashDays)
            .putBoolean("appLock", s.appLock).putString("fav", JSONArray(s.favorites).toString()).apply()
    }

    fun toggleFavorite(path: String) = update {
        it.copy(favorites = if (path in it.favorites) it.favorites - path else it.favorites + path)
    }

    /** Taşınan veya adı değişen favoriler yeni yolunu izler. */
    fun moved(old: String, new: String) = update { s ->
        s.copy(favorites = s.favorites.map { if (it == old) new else if (it.startsWith("$old/")) new + it.removePrefix(old) else it }.distinct())
    }

    /** Analiz grafiği için günlük kullanım kaydı. Yalnız telefonda durur. */
    fun recordUsage(used: Long, today: LocalDate = LocalDate.now()) {
        val o = JSONObject(sp.getString("usage", "{}")!!)
        o.put(today.toString(), used)
        o.keys().asSequence().toList().filter { LocalDate.parse(it).isBefore(today.minusDays(30)) }.forEach { o.remove(it) }
        sp.edit().putString("usage", o.toString()).apply()
    }

    fun saveUsage(u: Usage, at: Long) = sp.edit().putString("lastUsage", listOf(u.images, u.videos, u.audio, u.docs, u.other, at).joinToString(",")).apply()
    fun lastUsage(): Pair<Usage, Long>? = runCatching { sp.getString("lastUsage", null)!!.split(',').map { it.toLong() }.let { Usage(it[0], it[1], it[2], it[3], it[4]) to it[5] } }.getOrNull()

    fun usageHistory(today: LocalDate = LocalDate.now()): List<Pair<LocalDate, Long>> {
        val o = JSONObject(sp.getString("usage", "{}")!!)
        return (6 downTo 0).mapNotNull { d -> today.minusDays(d.toLong()).let { day -> if (o.has(day.toString())) day to o.getLong(day.toString()) else null } }
    }
}
