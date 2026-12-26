package com.armageddon.yonetici.data

import android.content.Context
import org.json.JSONObject
import java.io.File

data class Watched(val path: String, val position: Long, val duration: Long, val at: Long) {
    val fraction get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val left get() = (duration - position).coerceAtLeast(0)
}

/** Yarım kalan videolar. Yalnız cihazda durur; kasadaki videolar kaydedilmez. */
class Watch(c: Context) {
    private val sp = c.getSharedPreferences("watch", Context.MODE_PRIVATE)
    fun get(path: String): Watched? = sp.getString(path, null)?.let { s -> runCatching { JSONObject(s).run { Watched(path, getLong("p"), getLong("d"), getLong("t")) } }.getOrNull() }
    fun save(path: String, position: Long, duration: Long, now: Long = System.currentTimeMillis()) {
        if (duration < 60_000) return
        // Başı ve sonu yarım kalmış sayılmaz.
        if (position < 15_000 || position > duration * 95 / 100) { sp.edit().remove(path).apply(); return }
        val e = sp.edit().putString(path, JSONObject().put("p", position).put("d", duration).put("t", now).toString())
        if (sp.all.size > 60) all().drop(40).forEach { e.remove(it.path) }
        e.apply()
    }
    private fun all() = sp.all.keys.mapNotNull { get(it) }.sortedByDescending { it.at }
    fun recent(limit: Int) = all().filter { File(it.path).isFile }.take(limit)
    fun forget(path: String) = sp.edit().remove(path).apply()
}

object Subtitles {
    private val exts = setOf("srt", "vtt", "ass", "ssa")
    /** Videoyla aynı adla başlayan altyazılar: "film.srt", "film.tr.srt". */
    fun find(video: File): List<File> {
        val base = foldText(video.nameWithoutExtension)
        return video.parentFile?.listFiles()?.filter { f ->
            val n = foldText(f.name)
            extOf(f.name) in exts && n.startsWith(base) && (n.length == base.length || !n[base.length].isLetterOrDigit())
        }?.sortedBy { it.name.length }.orEmpty()
    }
    /** "film.tr.srt" içindeki dil kodu. */
    fun language(video: File, sub: File): String? =
        sub.nameWithoutExtension.drop(video.nameWithoutExtension.length).trim('.', '_', '-', ' ').lowercase().takeIf { it.length in 2..3 && it.all { c -> c in 'a'..'z' } }
}
