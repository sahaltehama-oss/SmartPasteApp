package com.example.smartpaste

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.TextView
import kotlinx.coroutines.*
import java.text.BreakIterator
import kotlin.random.Random

class SmartPasteIME : InputMethodService() {
    private val serviceScope = CoroutineScope(Dispatchers.Main + Job())
    private var typingJob: Job? = null
    private var isTyping = false
    private var statusText: TextView? = null
    private var btnPaste: Button? = null

    // إعدادات التفعيل: 3 محاولات مجانية
    private val trialLimit = 3 

    override fun onCreateInputView(): View {
        val view = layoutInflater.inflate(R.layout.keyboard_view, null)
        statusText = view.findViewById(R.id.status_text)
        btnPaste = view.findViewById(R.id.btn_smart_paste)
        
        view.findViewById<Button>(R.id.btn_switch).setOnClickListener {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        }

        view.findViewById<Button>(R.id.btn_backspace).setOnClickListener {
            val ic = currentInputConnection ?: return@setOnClickListener
            val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
            val count = if (before.length >= 2 && Character.isHighSurrogate(before[before.length - 2])) 2 else 1
            ic.deleteSurroundingText(count, 0)
        }

        updateUiState()
        return view
    }

    private fun updateUiState() {
        val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        val isActivated = prefs.getBoolean("is_activated", false)
        val usedCount = prefs.getInt("used_count", 0)

        if (!isActivated && usedCount >= trialLimit) {
            // انتهت الفترة التجريبية
            btnPaste?.text = "🔒 تفعيل التطبيق"
            btnPaste?.backgroundTintList = android.content.res.ColorStateList.valueOf(0xFFFF9800.toInt()) // لون برتقالي
            statusText?.text = "يرجى تفعيل التطبيق للاستمرار"
        } else {
            // التطبيق مفعل أو لا يزال في الفترة التجريبية
            btnPaste?.text = "لصق ذكي"
            btnPaste?.backgroundTintList = android.content.res.ColorStateList.valueOf(0xFF007ACC.toInt())
            if (!isActivated) {
                val remaining = trialLimit - usedCount
                statusText?.text = "نسخة تجريبية (متبقي $remaining استخدام)"
            } else {
                statusText?.text = "جاهز للاستخدام (مفعل)"
            }
        }

        btnPaste?.setOnClickListener {
            val currentPrefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            val activated = currentPrefs.getBoolean("is_activated", false)
            val used = currentPrefs.getInt("used_count", 0)

            if (!activated && used >= trialLimit) {
                // فتح شاشة التفعيل
                val intent = Intent(this, MainActivity::class.java)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(intent)
                return@setOnClickListener
            }

            if (isTyping) {
                typingJob?.cancel()
                return@setOnClickListener
            }
            
            val text = getClipboardText()
            if (text.isNullOrEmpty()) {
                statusText?.text = "الحافظة فارغة!"
            } else {
                // زيادة عداد الاستخدام (إذا لم يكن مفعلاً)
                if (!activated) {
                    currentPrefs.edit().putInt("used_count", used + 1).apply()
                }
                simulateHumanTyping(text)
            }
        }
    }

    private fun getClipboardText(): String? {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        if (!cm.hasPrimaryClip()) return null
        val desc = cm.primaryClipDescription ?: return null
        val item = cm.primaryClip?.getItemAt(0) ?: return null
        return if (desc.hasMimeType("text/plain")) item.text?.toString()
        else item.coerceToText(this)?.toString()
    }

    private fun simulateHumanTyping(text: String) {
        isTyping = true
        btnPaste?.text = "⏹ إيقاف"
        btnPaste?.backgroundTintList = android.content.res.ColorStateList.valueOf(0xFFCC3333.toInt())

        typingJob = serviceScope.launch {
            try {
                val clusters = mutableListOf<String>()
                val iter = BreakIterator.getCharacterInstance()
                iter.setText(text)
                var start = iter.first()
                var end = iter.next()
                while (end != BreakIterator.DONE) {
                    clusters.add(text.substring(start, end))
                    start = end
                    end = iter.next()
                }

                val total = clusters.size
                val kcm = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD)
                var done = 0

                for (cluster in clusters) {
                    val ic = currentInputConnection
                    if (ic == null) break

                    try {
                        if (cluster == "\n") {
                            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
                        } else {
                            val events = if (cluster.length <= 2) kcm.getEvents(cluster.toCharArray()) else null
                            if (events != null) {
                                for (e in events) ic.sendKeyEvent(e)
                            } else {
                                ic.commitText(cluster, 1)
                            }
                        }
                    } catch (e: Exception) {
                        ic.commitText(cluster, 1)
                    }

                    done++
                    statusText?.text = "جاري الكتابة... $done / $total"
                    delay(Random.nextLong(35, 91))
                }
                
                statusText?.text = "تم ✅"
                
            } catch (e: CancellationException) {
                statusText?.text = "تم الإيقاف ⏹"
                throw e
            } finally {
                isTyping = false
                updateUiState() // تحديث الزر بعد الانتهاء
            }
        }
    }

    override fun onStartInputView(info: android.view.inputmethod.EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        // تحديث الحالة في كل مرة يفتح فيها الكيبورد
        updateUiState()
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
