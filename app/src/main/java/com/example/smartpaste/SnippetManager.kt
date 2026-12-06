package com.example.smartpaste

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class SnippetManager(context: Context) {
    private val prefs = context.getSharedPreferences("snippets_prefs", Context.MODE_PRIVATE)

    fun getAll(): List<Pair<String, String>> {
        val json = prefs.getString("snippets", "[]") ?: "[]"
        val arr = JSONArray(json)
        val list = mutableListOf<Pair<String, String>>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            list.add(Pair(obj.getString("title"), obj.getString("text")))
        }
        return list
    }

    fun add(title: String, text: String) {
        val list = getAll().toMutableList()
        list.add(Pair(title, text))
        save(list)
    }

    fun remove(index: Int) {
        val list = getAll().toMutableList()
        if (index in list.indices) {
            list.removeAt(index)
            save(list)
        }
    }

    private fun save(list: List<Pair<String, String>>) {
        val arr = JSONArray()
        list.forEach {
            val obj = JSONObject()
            obj.put("title", it.first)
            obj.put("text", it.second)
            arr.put(obj)
        }
        prefs.edit().putString("snippets", arr.toString()).apply()
    }
}
