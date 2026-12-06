package com.example.smartpaste

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.view.Gravity
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.*
import java.text.BreakIterator
import kotlin.random.Random

class SmartPasteIME : InputMethodService() {
    private val serviceScope = CoroutineScope(Dispatchers.Main + Job())
    private var typingJob: Job? = null
    private var isTyping = false
    private var isPaused = false
    private var lastTypedText = ""
    private var currentIndex = 0

    private var statusText: TextView? = null
    private var btnPaste: Button? = null
    private var btnRestart: Button? = null
    private var mainControls: LinearLayout? = null
    private var historyPanel: LinearLayout? = null
    private var historyList: LinearLayout? = null
    
    private var clipboardHistory: ClipboardHistory? = null
    private var lastClipboardText = ""
    private val trialLimit = 3

    override fun onCreateInputView(): View {
        val view = layoutInflater.inflate(R.layout.keyboard_view, null)
        clipboardHistory = ClipboardHistory(this)
        
        statusText = view.findViewById(R.id.status_text)
        btnPaste = view.findViewById(R.id.btn_smart_paste)
        btnRestart = view.findViewById(R.id.btn_restart)
        mainControls = view.findViewById(R.id.main_controls)
        historyPanel = view.findViewById(R.id.history_panel)
        historyList = view.findViewById(R.id.history_list)
        
        view.findViewById<Button>(R.id.btn_switch).setOnClickListener {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        }

        // زر التأخير (⏱️)
        view.findViewById<Button>(R.id.btn_settings).setOnClickListener {
            val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            val currentDelay = prefs.getInt("start_delay", 0)
            val newDelay = when(currentDelay) { 0 -> 3; 3 -> 5; else -> 0 }
            prefs.edit().putInt("start_delay", newDelay).apply()
            val message = when(newDelay) {
                0 -> "⏱️ بدون تأخير"
                3 -> "⏱️ تأخير 3 ثوانٍ"
                5 -> "⏱️ تأخير 5 ثوانٍ"
                else -> ""
            }
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }

        // زر السرعة (⚡)
        view.findViewById<Button>(R.id.btn_speed).setOnClickListener {
            val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            val currentSpeed = prefs.getInt("typing_speed", 1) // 0: Slow, 1: Normal, 2: Fast
            val newSpeed = (currentSpeed + 1) % 3
            prefs.edit().putInt("typing_speed", newSpeed).apply()
            val message = when(newSpeed) {
                0 -> "🐢 سرعة بطيئة"
                1 -> "🚶 سرعة عادية"
                2 -> "🚀 سرعة سريعة"
                else -> ""
            }
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }

        view.findViewById<Button>(R.id.btn_backspace).setOnClickListener {
            val ic = currentInputConnection ?: return@setOnClickListener
            val selectedText = ic.getSelectedText(0)
            if (!selectedText.isNullOrEmpty()) {
                ic.commitText("", 1)
            } else {
                val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
                val count = if (before.length >= 2 && Character.isHighSurrogate(before[before.length - 2])) 2 else 1
                ic.deleteSurroundingText(count, 0)
            }
        }

        view.findViewById<Button>(R.id.btn_history).setOnClickListener {
            if (historyPanel?.visibility == View.VISIBLE) hideHistoryPanel() else showHistoryPanel()
        }

        view.findViewById<Button>(R.id.btn_close_history).setOnClickListener { hideHistoryPanel() }

        view.findViewById<Button>(R.id.btn_clear_history).setOnClickListener {
            clipboardHistory?.clear()
            showHistoryPanel()
        }

        btnRestart?.setOnClickListener {
            if (lastTypedText.isNotEmpty()) {
                currentIndex = 0
                isPaused = false
                simulateHumanTyping(lastTypedText, startFromScratch = true)
            }
        }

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
                typingJob?.cancel()
                return@setOnClickListener
            }
            
            if (isPaused && lastTypedText.isNotEmpty()) {
                simulateHumanTyping(lastTypedText, startFromScratch = false)
                return@setOnClickListener
            }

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

    // =========== سجل الحافظة ===========
    private fun showHistoryPanel() {
        mainControls?.visibility = View.GONE
        historyPanel?.visibility = View.VISIBLE
        
        historyList?.removeAllViews()
        val items = clipboardHistory?.getAll() ?: emptyList()
        
        if (items.isEmpty()) {
            val empty = TextView(this).apply {
                text = "لا يوجد سجل بعد. انسخ أي نص وسيظهر هنا."
                setTextColor(0xFFAAAAAA.toInt())
                gravity = Gravity.CENTER
                setPadding(0, 40, 0, 40)
                textSize = 13f
            }
            historyList?.addView(empty)
            return
        }
        
        for ((index, item) in items.withIndex()) {
            val displayText = if (item.length > 60) item.take(60) + "..." else item
            val tv = TextView(this).apply {
                text = "${index + 1}. ${displayText.replace("\n", " ")}"
                setTextColor(0xFFFFFFFF.toInt())
                textSize = 13f
                setPadding(16, 14, 16, 14)
                setBackgroundColor(if (index % 2 == 0) 0xFF2A2A2A.toInt() else 0xFF222222.toInt())
                setOnClickListener {
                    lastTypedText = item
                    currentIndex = 0
                    isPaused = false
                    hideHistoryPanel()
                    val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                    val activated = prefs.getBoolean("is_activated", false)
                    val used = prefs.getInt("used_count", 0)
                    if (!activated && used < trialLimit) {
                        prefs.edit().putInt("used_count", used + 1).apply()
                    }
                    simulateHumanTyping(item, startFromScratch = true)
                }
            }
            historyList?.addView(tv)
        }
    }
    
    private fun hideHistoryPanel() {
        mainControls?.visibility = View.VISIBLE
        historyPanel?.visibility = View.GONE
        updateUiState()
    }

    // =========== منطق الكتابة ===========
    private fun updateUiState() {
        if (isTyping) {
            btnPaste?.text = "⏹ إيقاف"
            btnPaste?.backgroundTintList = android.content.res.ColorStateList.valueOf(0xFFCC3333.toInt())
            btnRestart?.visibility = View.GONE
            return
        }
        if (isPaused) {
            btnPaste?.text = "▶️ استئناف"
            btnPaste?.backgroundTintList = android.content.res.ColorStateList.valueOf(0xFF4CAF50.toInt())
            btnRestart?.visibility = View.VISIBLE
            return
        }
        val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        val isActivated = prefs.getBoolean("is_activated", false)
        val usedCount = prefs.getInt("used_count", 0)
        
        if (!isActivated && usedCount >= trialLimit) {
            btnPaste?.text = "🔒 تفعيل التطبيق"
            btnPaste?.backgroundTintList = android.content.res.ColorStateList.valueOf(0xFFFF9800.toInt())
        } else {
            btnPaste?.text = "لصق ذكي"
            btnPaste?.backgroundTintList = android.content.res.ColorStateList.valueOf(0xFF007ACC.toInt())
        }
        btnRestart?.visibility = View.GONE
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
                val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                
                // 1. العد التنازلي
                val delaySeconds = prefs.getInt("start_delay", 0)
                if (delaySeconds > 0 && startFromScratch) {
                    for (i in delaySeconds downTo 1) {
                        statusText?.text = "البدء خلال $i..."
                        delay(1000)
                    }
                }

                // 2. قراءة إعدادات السرعة
                val speedPref = prefs.getInt("typing_speed", 1) // 0: Slow, 1: Normal, 2: Fast

                // 3. تقسيم النص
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

                while (currentIndex < total) {
                    val cluster = clusters[currentIndex]
                    val ic = currentInputConnection
                    if (ic == null) break

                    // محاكاة الخطأ البشري
                    val isNormalChar = cluster.length == 1 && cluster[0].isLetterOrDigit()
                    val shouldMakeTypo = isNormalChar && Random.nextInt(100) < 3
                    
                    if (shouldMakeTypo && speedPref != 2) { // لا نخطئ في الوضع السريع
                        val wrongChar = ('a'..'z').random()
                        ic.commitText(wrongChar.toString(), 1)
                        delay(Random.nextLong(150, 300))
                        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
                        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
                        delay(Random.nextLong(100, 200))
                    }

                    // كتابة الحرف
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
                    
                    // 4. حساب السرعة بناءً على الإعداد
                    val progress = currentIndex.toFloat() / total
                    var baseDelay = when (speedPref) {
                        0 -> Random.nextLong(120, 200) // 🐢 بطيء
                        2 -> Random.nextLong(10, 30)   // 🚀 سريع
                        else -> {                      // 🚶 عادي (ديناميكي)
                            when {
                                progress < 0.1f -> Random.nextLong(90, 140)
                                progress > 0.9f -> Random.nextLong(80, 120)
                                else -> Random.nextLong(30, 60)
                            }
                        }
                    }
                    
                    // إضافة وقفة للترقيم (تتأثر بالسرعة)
                    if (cluster in listOf(" ", ".", ",", "،", "؛", "!", "?", "\n")) {
                        val extraPause = if (speedPref == 2) Random.nextLong(10, 30) else Random.nextLong(60, 150)
                        baseDelay += extraPause
                    }
                    
                    delay(baseDelay)
                }
                
                statusText?.text = "تم ✅"
                currentIndex = 0
                lastTypedText = ""
                
            } catch (e: CancellationException) {
                if (currentIndex < lastTypedText.length) {
                    isPaused = true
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
        val currentClip = getClipboardText()
        if (!currentClip.isNullOrBlank() && currentClip != lastClipboardText) {
            lastClipboardText = currentClip
            clipboardHistory?.add(currentClip)
        }
        if (historyPanel?.visibility == View.VISIBLE) hideHistoryPanel()
        if (!isTyping) updateUiState()
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
