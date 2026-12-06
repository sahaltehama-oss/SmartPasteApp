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
    
    // متغيرات الاستئناف
    private var isPaused = false
    private var lastTypedText = ""
    private var currentIndex = 0

    private var statusText: TextView? = null
    private var btnPaste: Button? = null
    private var btnRestart: Button? = null
    private val trialLimit = 3

    override fun onCreateInputView(): View {
        val view = layoutInflater.inflate(R.layout.keyboard_view, null)
        statusText = view.findViewById(R.id.status_text)
        btnPaste = view.findViewById(R.id.btn_smart_paste)
        btnRestart = view.findViewById(R.id.btn_restart)
        
        view.findViewById<Button>(R.id.btn_switch).setOnClickListener {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        }

        // زر الحذف المحدث (يحذف التحديد أو حرفاً واحداً)
        view.findViewById<Button>(R.id.btn_backspace).setOnClickListener {
            val ic = currentInputConnection ?: return@setOnClickListener
            val selectedText = ic.getSelectedText(0)
            
            if (!selectedText.isNullOrEmpty()) {
                // إذا كان هناك نص محدد، احذفه بالكامل
                ic.commitText("", 1)
            } else {
                // إذا لم يكن هناك تحديد، احذف حرفاً واحداً (مع مراعاة الإيموجي)
                val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
                val count = if (before.length >= 2 && Character.isHighSurrogate(before[before.length - 2])) 2 else 1
                ic.deleteSurroundingText(count, 0)
            }
        }

        // زر إعادة البدء من الصفر
        btnRestart?.setOnClickListener {
            if (lastTypedText.isNotEmpty()) {
                currentIndex = 0
                isPaused = false
                simulateHumanTyping(lastTypedText, startFromScratch = true)
            }
        }

        // زر اللصق الرئيسي
        btnPaste?.setOnClickListener {
            val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            val activated = prefs.getBoolean("is_activated", false)
            val used = prefs.getInt("used_count", 0)

            if (!activated && used >= trialLimit) {
                val intent = Intent(this, MainActivity::class.java)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(intent)
                return@setOnClickListener
            }

            if (isTyping) {
                typingJob?.cancel() // إيقاف مؤقت
                return@setOnClickListener
            }
            
            if (isPaused && lastTypedText.isNotEmpty()) {
                // استئناف من حيث توقف
                simulateHumanTyping(lastTypedText, startFromScratch = false)
                return@setOnClickListener
            }

            // بدء عملية جديدة
            val text = getClipboardText()
            if (text.isNullOrEmpty()) {
                statusText?.text = "الحافظة فارغة!"
            } else {
                lastTypedText = text
                if (!activated) {
                    prefs.edit().putInt("used_count", used + 1).apply()
                }
                simulateHumanTyping(text, startFromScratch = true)
            }
        }
        
        updateUiState()
        return view
    }

    private fun updateUiState() {
        val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        val isActivated = prefs.getBoolean("is_activated", false)
        val usedCount = prefs.getInt("used_count", 0)

        if (isTyping) {
            btnPaste?.text = "⏹ إيقاف"
            btnPaste?.backgroundTintList = android.content.res.ColorStateList.valueOf(0xFFCC3333.toInt())
            btnRestart?.visibility = View.GONE
        } else if (isPaused) {
            btnPaste?.text = "▶️ استئناف"
            btnPaste?.backgroundTintList = android.content.res.ColorStateList.valueOf(0xFF4CAF50.toInt()) // أخضر
            btnRestart?.visibility = View.VISIBLE // إظهار زر البدء من جديد
        } else {
            if (!isActivated && usedCount >= trialLimit) {
                btnPaste?.text = "🔒 تفعيل التطبيق"
                btnPaste?.backgroundTintList = android.content.res.ColorStateList.valueOf(0xFFFF9800.toInt())
            } else {
                btnPaste?.text = "لصق ذكي"
                btnPaste?.backgroundTintList = android.content.res.ColorStateList.valueOf(0xFF007ACC.toInt())
            }
            btnRestart?.visibility = View.GONE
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

    private fun simulateHumanTyping(text: String, startFromScratch: Boolean) {
        isTyping = true
        isPaused = false
        if (startFromScratch) currentIndex = 0
        
        updateUiState()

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

                // البدء من مكان التوقف (currentIndex)
                while (currentIndex < total) {
                    val cluster = clusters[currentIndex]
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

                    currentIndex++
                    statusText?.text = "جاري الكتابة... $currentIndex / $total"
                    delay(Random.nextLong(35, 91))
                }
                
                statusText?.text = "تم ✅"
                currentIndex = 0 // تصفير العداد بعد الانتهاء
                lastTypedText = ""
                
            } catch (e: CancellationException) {
                if (currentIndex < lastTypedText.length) {
                    isPaused = true // حفظ حالة التوقف
                    statusText?.text = "تم الإيقاف مؤقتاً ⏸️"
                } else {
                    statusText?.text = "تم الإيقاف ⏹"
                }
                throw e
            } finally {
                isTyping = false
                updateUiState()
            }
        }
    }

    override fun onStartInputView(info: android.view.inputmethod.EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (!isTyping) updateUiState()
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
