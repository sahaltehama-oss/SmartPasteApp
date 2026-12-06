package com.example.smartpaste

import android.content.Context
import org.json.JSONArray

class ClipboardHistory(context: Context) {
    private val prefs = context.getSharedPreferences("clipboard_history", Context.MODE_PRIVATE)
    private val maxItems = 20

    fun add(text: String) {
        if (text.isBlank()) return
        val current = getAll().toMutableList()
        current.remove(text) // إزالة التكرار
        current.add(0, text) // إضافة في المقدمة
        while (current.size > maxItems) current.removeAt(current.size - 1)
        save(current)
    }

    fun getAll(): List<String> {
        val json = prefs.getString("items", "[]") ?: "[]"
        val arr = JSONArray(json)
        val list = mutableListOf<String>()
        for (i in 0 until arr.length()) list.add(arr.getString(i))
        return list
    }

    fun clear() {
        prefs.edit().remove("items").apply()
    }

    private fun save(items: List<String>) {
        val arr = JSONArray()
        items.forEach { arr.put(it) }
        prefs.edit().putString("items", arr.toString()).apply()
    }
}
