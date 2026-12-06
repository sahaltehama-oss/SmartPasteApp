package com.example.smartpaste

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import java.security.MessageDigest

class MainActivity : Activity() {
    
    // الملح السري (لا تنسَ تغييره لاحقاً إذا أردت)
    private val secretSalt = "SAHALTEHAMA_2024_SECURE"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val etKey = findViewById<EditText>(R.id.et_activation_key)
        val btnActivate = findViewById<Button>(R.id.btn_activate)
        val tvDeviceCode = findViewById<TextView>(R.id.tv_device_code)

        try {
            // 1. الحصول على معرف الجهاز (مع وضع قيمة افتراضية في حال فشل القراءة)
            val androidId = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID) ?: "UNKNOWN_DEVICE"
            
            // 2. توليد كود الجهاز المكون من 8 أحرف
            val deviceCode = androidId.take(8).uppercase()
            
            // 3. عرض الكود على الشاشة
            tvDeviceCode.text = deviceCode

            btnActivate.setOnClickListener {
                val enteredKey = etKey.text.toString().trim().uppercase()
                val validKey = generateActivationKey(deviceCode)

                if (enteredKey == validKey) {
                    val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                    prefs.edit().putBoolean("is_activated", true).apply()
                    Toast.makeText(this, "تم تفعيل التطبيق بنجاح! 🎉", Toast.LENGTH_LONG).show()
                    finish() // إغلاق الشاشة
                } else {
                    Toast.makeText(this, "مفتاح التفعيل غير صحيح ❌", Toast.LENGTH_SHORT).show()
                }
            }
            
        } catch (e: Exception) {
            // في حال حدوث أي خطأ غير متوقع، نعرض رسالة بدلاً من التعليق
            tvDeviceCode.text = "خطأ في القراءة"
            Toast.makeText(this, "حدث خطأ: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    // دالة توليد المفتاح (MD5)
    private fun generateActivationKey(deviceCode: String): String {
        val input = deviceCode + secretSalt
        val md = MessageDigest.getInstance("MD5")
        val digest = md.digest(input.toByteArray())
        val hexString = digest.joinToString("") { "%02x".format(it) }
        return hexString.substring(0, 10).uppercase() // أول 10 أحرف
    }
}
