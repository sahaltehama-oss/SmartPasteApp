package com.example.smartpaste

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.Toast

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val etKey = findViewById<EditText>(R.id.et_activation_key)
        val btnActivate = findViewById<Button>(R.id.btn_activate)

        btnActivate.setOnClickListener {
            val enteredKey = etKey.text.toString().trim()
            // هنا يمكنك تغيير المفتاح السري كما تشاء
            val validKey = "MY-SECRET-KEY-2024" 

            if (enteredKey == validKey) {
                val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                prefs.edit().putBoolean("is_activated", true).apply()
                Toast.makeText(this, "تم تفعيل التطبيق بنجاح! 🎉", Toast.LENGTH_LONG).show()
                finish() // إغلاق الشاشة
            } else {
                Toast.makeText(this, "مفتاح التفعيل غير صحيح ❌", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
