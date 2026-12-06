package com.example.smartpaste

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.inputmethodservice.InputMethodService
import android.view.Gravity
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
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

        view.findViewById<Button>(R.id.btn_close_history).setOnClickListener {
            hideHistoryPanel()
        }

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

                    // --- محاكاة الخطأ البشري ---
                    // نختار خطأ فقط إذا كان الحرف عادياً (ليس مسافة أو إيموجي)
                    val isNormalChar = cluster.length == 1 && cluster[0].isLetterOrDigit()
                    val shouldMakeTypo = isNormalChar && Random.nextInt(100) < 3 // نسبة الخطأ 3%

                    if (shouldMakeTypo) {
                        // 1. كتابة حرف خاطئ عشوائي
                        val wrongChar = ('a'..'z').random()
                        ic.commitText(wrongChar.toString(), 1)
                        
                        // 2. التوقف قليلاً (كأن الإنسان انتبه لخطئه)
                        delay(Random.nextLong(150, 300))
                        
                        // 3. حذف الحرف الخاطئ
                        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
                        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
                        
                        // 4. التوقف قليلاً قبل كتابة الحرف الصحيح
                        delay(Random.nextLong(100, 200))
                    }
                    // ----------------------------

                    // كتابة الحرف الصحيح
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

    // =========== دورة الحياة ===========
    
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
