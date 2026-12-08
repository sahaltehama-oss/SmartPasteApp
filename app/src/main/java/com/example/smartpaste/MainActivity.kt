package com.example.smartpaste

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import java.security.MessageDigest

class MainActivity : Activity() {
    
    private val secretSalt = "SAHALTEHAMA_2024_SECURE"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val etKey = findViewById<EditText>(R.id.et_activation_key)
        val btnActivate = findViewById<Button>(R.id.btn_activate)
        val tvDeviceCode = findViewById<TextView>(R.id.tv_device_code)
        val tvTelegram = findViewById<TextView>(R.id.tv_telegram_link)
        val tvStatus = findViewById<TextView>(R.id.tv_status)

        // التحقق مما إذا كان التطبيق مفعلاً مسبقاً
        val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        if (prefs.getBoolean("is_activated", false)) {
            tvStatus.text = "التطبيق مفعل بالفعل! يمكنك إغلاق الشاشة."
            tvStatus.setTextColor(0xFF4CAF50.toInt()) // أخضر
            return
        }

        // قراءة كود الجهاز
        var deviceCode = "ERROR123"
        try {
            val androidId = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)
            if (androidId != null && androidId.length >= 8) {
                deviceCode = androidId.take(8).uppercase()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        
        // عرض الكود
        tvDeviceCode.text = deviceCode

        // زر فتح تيليجرام وإرسال الكود
        tvTelegram.setOnClickListener {
            try {
                val message = "مرحباً أبو أحمد، أريد تفعيل تطبيق Smart Paste.\nكود جهازي هو: $deviceCode"
                // رابط فتح تيليجرام مباشرة مع النص
                val url = "https://t.me/HaM_D_Al?text=${Uri.encode(message)}"
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                startActivity(intent)
            } catch (e: Exception) {
                Toast.makeText(this, "تأكد من تثبيت تطبيق تيليجرام", Toast.LENGTH_SHORT).show()
            }
        }

        // زر التفعيل
        btnActivate.setOnClickListener {
            val enteredKey = etKey.text.toString().trim().uppercase()
            val validKey = generateActivationKey(deviceCode)

            if (enteredKey == validKey) {
                prefs.edit().putBoolean("is_activated", true).apply()
                tvStatus.text = "تم التفعيل بنجاح! 🎉 يمكنك العودة للكيبورد الآن."
                tvStatus.setTextColor(0xFF4CAF50.toInt()) // أخضر
                Toast.makeText(this, "تم التفعيل!", Toast.LENGTH_SHORT).show()
                
                // تأخير بسيط ثم إغلاق الشاشة
                android.os.Handler().postDelayed({
                    finish()
                }, 1500)
                
            } else {
                tvStatus.text = "❌ المفتاح غير صحيح! تأكد من كتابته بشكل صحيح."
                tvStatus.setTextColor(0xFFF44336.toInt()) // أحمر
            }
        }
    }

    // دالة توليد المفتاح (MD5)
    private fun generateActivationKey(deviceCode: String): String {
        val input = deviceCode + secretSalt
        val md = MessageDigest.getInstance("MD5")
        val digest = md.digest(input.toByteArray())
        val hexString = digest.joinToString("") { "%02x".format(it) }
        return hexString.substring(0, 10).uppercase()
    }
}
