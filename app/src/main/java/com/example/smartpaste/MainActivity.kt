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
    
    private val secretSalt = "SAHALTEHAMA_2024_SECURE"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val etKey = findViewById<EditText>(R.id.et_activation_key)
        val btnActivate = findViewById<Button>(R.id.btn_activate)
        val tvDeviceCode = findViewById<TextView>(R.id.tv_device_code)

        val androidId = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID) ?: "UNKNOWN_DEVICE"
        val deviceCode = androidId.take(8).uppercase()
        tvDeviceCode.text = deviceCode

        btnActivate.setOnClickListener {
            val enteredKey = etKey.text.toString().trim().uppercase()
            val validKey = generateActivationKey(deviceCode)

            if (enteredKey == validKey) {
                val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                prefs.edit().putBoolean("is_activated", true).apply()
                Toast.makeText(this, "تم تفعيل التطبيق بنجاح! 🎉", Toast.LENGTH_LONG).show()
                
                // إغلاق الشاشة بقوة وإعادتها للخلفية
                finishAffinity()
                moveTaskToBack(true)
                
            } else {
                // للتأكد من رؤية الأخطاء أثناء التطوير
                Toast.makeText(this, "خطأ! أنت أدخلت: $enteredKey والمطلوب: $validKey", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun generateActivationKey(deviceCode: String): String {
        val input = deviceCode + secretSalt
        val md = MessageDigest.getInstance("MD5")
        val digest = md.digest(input.toByteArray())
        val hexString = digest.joinToString("") { "%02x".format(it) }
        return hexString.substring(0, 10).uppercase()
    }
}
