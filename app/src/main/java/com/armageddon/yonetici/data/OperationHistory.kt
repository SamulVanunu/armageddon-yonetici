package com.armageddon.yonetici.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class HistoryKind { COPY, MOVE, DELETE, RESTORE, RENAME }
enum class HistoryStatus { COMPLETED, FAILED, CANCELLED, PERMISSION }
data class HistoryEntry(val kind: HistoryKind, val status: HistoryStatus, val timestamp: Long)

/** App-private, bounded and name/path/content-free. No remote operations or vault details are recorded. */
class OperationHistory(context: Context, private val now: () -> Long = { System.currentTimeMillis() }) {
    private val prefs = context.getSharedPreferences("local_operation_history", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(load())
    val entries = mutable.asStateFlow()

    init { persist(mutable.value) }

    private fun retained(entries: List<HistoryEntry>): List<HistoryEntry> {
        val current = now()
        return entries.filter { it.timestamp in (current - 30L * 24 * 60 * 60 * 1000)..current }.take(150)
    }
    private fun load(): List<HistoryEntry> = runCatching {
        val a = JSONArray(prefs.getString("entries", "[]") ?: "[]")
        retained((0 until minOf(a.length(), 150)).mapNotNull { i ->
            runCatching {
                val o = a.getJSONObject(i)
                HistoryEntry(HistoryKind.valueOf(o.getString("kind")), HistoryStatus.valueOf(o.getString("status")), o.getLong("time"))
            }.getOrNull()
        })
    }.getOrDefault(emptyList())

    private fun persist(items: List<HistoryEntry>) {
        val a = JSONArray()
        items.forEach { a.put(JSONObject().put("kind", it.kind.name).put("status", it.status.name).put("time", it.timestamp)) }
        prefs.edit().putString("entries", a.toString()).apply()
    }

    @Synchronized fun append(kind: HistoryKind, status: HistoryStatus) {
        val items = retained(listOf(HistoryEntry(kind, status, now())) + mutable.value)
        persist(items); mutable.value = items
    }
    @Synchronized fun refresh() {
        val items = retained(mutable.value)
        if (items != mutable.value) { persist(items); mutable.value = items }
    }
    @Synchronized fun clear() { persist(emptyList()); mutable.value = emptyList() }
}
