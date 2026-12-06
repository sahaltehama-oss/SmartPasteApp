package com.example.smartpaste

import android.app.Activity
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.Toast

class SnippetActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_snippet)

        val manager = SnippetManager(this)
        val etTitle = findViewById<EditText>(R.id.et_snippet_title)
        val etText = findViewById<EditText>(R.id.et_snippet_text)
        val btnAdd = findViewById<Button>(R.id.btn_add_snippet)
        val listView = findViewById<ListView>(R.id.lv_snippets)

        fun refreshList() {
            val items = manager.getAll()
            val displayList = items.map { "${it.first} ➔ ${it.second.take(20)}..." }
            val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, displayList)
            listView.adapter = adapter
            
            // حذف عند الضغط المطول
            listView.setOnItemLongClickListener { _, _, position, _ ->
                manager.remove(position)
                refreshList()
                Toast.makeText(this, "تم الحذف", Toast.LENGTH_SHORT).show()
                true
            }
        }

        btnAdd.setOnClickListener {
            val title = etTitle.text.toString().trim()
            val text = etText.text.toString().trim()
            if (title.isNotEmpty() && text.isNotEmpty()) {
                manager.add(title, text)
                etTitle.text.clear()
                etText.text.clear()
                refreshList()
                Toast.makeText(this, "تمت الإضافة", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "املأ الحقول أولاً", Toast.LENGTH_SHORT).show()
            }
        }

        refreshList()
    }
}
