package com.nikhil.grabit

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class Status { QUEUED, RUNNING, DONE, FAILED }

data class Item(
    val id: String,
    val title: String,
    val url: String,
    val mode: String,            // "page" (yt-dlp / page scan) or "direct"
    val referer: String? = null,
    val status: Status = Status.QUEUED,
    val progress: Int = 0,
    val uri: String? = null,
    val mime: String? = null,
    val error: String? = null,
    val time: Long = System.currentTimeMillis(),
)

object Repo {
    private val _items = MutableStateFlow<List<Item>>(emptyList())
    val items: StateFlow<List<Item>> = _items.asStateFlow()
    private var prefs: SharedPreferences? = null

    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("grabit_items", Context.MODE_PRIVATE)
        val raw = prefs?.getString("items", "[]") ?: "[]"
        val list = ArrayList<Item>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                var st = Status.valueOf(o.getString("status"))
                var err = o.optString("error").ifEmpty { null }
                if (st == Status.QUEUED || st == Status.RUNNING) { st = Status.FAILED; err = "Interrupted" }
                list.add(Item(
                    o.getString("id"), o.getString("title"), o.getString("url"), o.getString("mode"),
                    o.optString("referer").ifEmpty { null }, st, o.optInt("progress"),
                    o.optString("uri").ifEmpty { null }, o.optString("mime").ifEmpty { null }, err,
                    o.optLong("time")
                ))
            }
        } catch (_: Exception) { }
        _items.value = list
    }

    fun get(id: String): Item? = _items.value.firstOrNull { it.id == id }

    fun add(item: Item) {
        _items.value = listOf(item) + _items.value
        save()
    }

    fun update(id: String, persist: Boolean = false, f: (Item) -> Item) {
        _items.value = _items.value.map { if (it.id == id) f(it) else it }
        if (persist) save()
    }

    fun remove(id: String) {
        _items.value = _items.value.filterNot { it.id == id }
        save()
    }

    @Synchronized
    private fun save() {
        val arr = JSONArray()
        _items.value.take(200).forEach {
            arr.put(JSONObject().apply {
                put("id", it.id); put("title", it.title); put("url", it.url); put("mode", it.mode)
                put("referer", it.referer ?: ""); put("status", it.status.name); put("progress", it.progress)
                put("uri", it.uri ?: ""); put("mime", it.mime ?: ""); put("error", it.error ?: "")
                put("time", it.time)
            })
        }
        prefs?.edit()?.putString("items", arr.toString())?.apply()
    }
}
