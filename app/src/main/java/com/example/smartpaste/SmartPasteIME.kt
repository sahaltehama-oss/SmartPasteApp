package com.example.smartpaste

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.inputmethodservice.InputMethodService
import android.view.Gravity
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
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
    private var deleteJob: Job? = null
    private var pressStartTime = 0L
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
    private var snippetsPanel: LinearLayout? = null
    private var snippetsList: LinearLayout? = null
    
    private var clipboardHistory: ClipboardHistory? = null
    private var snippetManager: SnippetManager? = null
    private var lastClipboardText = ""
    private val trialLimit = 3

    private var btnSpdSlow: Button? = null
    private var btnSpdNorm: Button? = null
    private var btnSpdFast: Button? = null
    private var btnDel0: Button? = null
    private var btnDel3: Button? = null
    private var btnDel5: Button? = null

    override fun onCreateInputView(): View {
        val view = layoutInflater.inflate(R.layout.keyboard_view, null)
        clipboardHistory = ClipboardHistory(this)
        snippetManager = SnippetManager(this)
        
        statusText = view.findViewById(R.id.status_text)
        btnPaste = view.findViewById(R.id.btn_smart_paste)
        btnRestart = view.findViewById(R.id.btn_restart)
        mainControls = view.findViewById(R.id.main_controls)
        historyPanel = view.findViewById(R.id.history_panel)
        historyList = view.findViewById(R.id.history_list)
        snippetsPanel = view.findViewById(R.id.snippets_panel)
        snippetsList = view.findViewById(R.id.snippets_list)
        
        btnSpdSlow = view.findViewById(R.id.btn_spd_slow)
        btnSpdNorm = view.findViewById(R.id.btn_spd_norm)
        btnSpdFast = view.findViewById(R.id.btn_spd_fast)
        btnDel0 = view.findViewById(R.id.btn_del_0)
        btnDel3 = view.findViewById(R.id.btn_del_3)
        btnDel5 = view.findViewById(R.id.btn_del_5)

        setupSpeedDelayButtons()
        setupMainButtons(view)
        
        updateUiState()
        return view
    }

    private fun setupSpeedDelayButtons() {
        val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        
        fun updateSettingsUI() {
            val speed = prefs.getInt("typing_speed", 1)
            val activeColor = android.content.res.ColorStateList.valueOf(0xFF007ACC.toInt())
            val inactiveColor = android.content.res.ColorStateList.valueOf(0xFF444444.toInt())

            btnSpdSlow?.backgroundTintList = if(speed==0) activeColor else inactiveColor
            btnSpdNorm?.backgroundTintList = if(speed==1) activeColor else inactiveColor
            btnSpdFast?.backgroundTintList = if(speed==2) activeColor else inactiveColor

            val delay = prefs.getInt("start_delay", 0)
            btnDel0?.backgroundTintList = if(delay==0) activeColor else inactiveColor
            btnDel3?.backgroundTintList = if(delay==3) activeColor else inactiveColor
            btnDel5?.backgroundTintList = if(delay==5) activeColor else inactiveColor
        }

        updateSettingsUI()

        btnSpdSlow?.setOnClickListener { prefs.edit().putInt("typing_speed", 0).apply(); updateSettingsUI() }
        btnSpdNorm?.setOnClickListener { prefs.edit().putInt("typing_speed", 1).apply(); updateSettingsUI() }
        btnSpdFast?.setOnClickListener { prefs.edit().putInt("typing_speed", 2).apply(); updateSettingsUI() }
        
        btnDel0?.setOnClickListener { prefs.edit().putInt("start_delay", 0).apply(); updateSettingsUI() }
        btnDel3?.setOnClickListener { prefs.edit().putInt("start_delay", 3).apply(); updateSettingsUI() }
        btnDel5?.setOnClickListener { prefs.edit().putInt("start_delay", 5).apply(); updateSettingsUI() }
    }

    private fun setupMainButtons(view: View) {
        view.findViewById<Button>(R.id.btn_switch).setOnClickListener {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        }

        view.findViewById<Button>(R.id.btn_edit_snippets).setOnClickListener {
            val intent = Intent(this, SnippetActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        }

        view.findViewById<Button>(R.id.btn_snippets).setOnClickListener {
            if (snippetsPanel?.visibility == View.VISIBLE) hidePanels() else showSnippetsPanel()
        }

        view.findViewById<Button>(R.id.btn_history).setOnClickListener {
            if (historyPanel?.visibility == View.VISIBLE) hidePanels() else showHistoryPanel()
        }

        view.findViewById<Button>(R.id.btn_close_history).setOnClickListener { hidePanels() }
        view.findViewById<Button>(R.id.btn_close_snippets).setOnClickListener { hidePanels() }

        view.findViewById<Button>(R.id.btn_clear_history).setOnClickListener {
            clipboardHistory?.clear()
            showHistoryPanel()
        }

        val btnBackspace = view.findViewById<Button>(R.id.btn_backspace)
        btnBackspace.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    pressStartTime = System.currentTimeMillis()
                    deleteJob?.cancel()
                    deleteJob = serviceScope.launch {
                        delay(350)
                        while (isActive) {
                            performDelete()
                            delay(40)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    deleteJob?.cancel()
                    if (System.currentTimeMillis() - pressStartTime < 350) {
                        performDelete()
                    }
                    true
                }
                else -> false
            }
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
    }

    private fun performDelete() {
        val ic = currentInputConnection ?: return
        val selectedText = ic.getSelectedText(0)
        if (!selectedText.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
            val count = if (before.length >= 2 && Character.isHighSurrogate(before[before.length - 2])) 2 else 1
            ic.deleteSurroundingText(count, 0)
        }
    }

    private fun showHistoryPanel() {
        mainControls?.visibility = View.GONE
        historyPanel?.visibility = View.VISIBLE
        snippetsPanel?.visibility = View.GONE
        
        historyList?.removeAllViews()
        val items = clipboardHistory?.getAll() ?: emptyList()
        
        if (items.isEmpty()) {
            val empty = TextView(this).apply {
                text = "لا يوجد سجل بعد."; setTextColor(0xFFAAAAAA.toInt()); gravity = Gravity.CENTER; setPadding(0, 40, 0, 40); textSize = 13f
            }
            historyList?.addView(empty)
            return
        }
        
        for ((index, item) in items.withIndex()) {
            val displayText = if (item.length > 60) item.take(60) + "..." else item
            val tv = TextView(this).apply {
                text = "${index + 1}. ${displayText.replace("\n", " ")}"
                setTextColor(0xFFFFFFFF.toInt()); textSize = 13f; setPadding(16, 14, 16, 14)
                setBackgroundColor(if (index % 2 == 0) 0xFF2A2A2A.toInt() else 0xFF222222.toInt())
                setOnClickListener {
                    hidePanels()
                    startTypingFromSource(item)
                }
            }
            historyList?.addView(tv)
        }
    }

    private fun showSnippetsPanel() {
        mainControls?.visibility = View.GONE
        historyPanel?.visibility = View.GONE
        snippetsPanel?.visibility = View.VISIBLE
        
        snippetsList?.removeAllViews()
        val items = snippetManager?.getAll() ?: emptyList()
        
        if (items.isEmpty()) {
            val empty = TextView(this).apply {
                text = "لا توجد اختصارات. اضغط على ✏️ للإضافة."; setTextColor(0xFFAAAAAA.toInt()); gravity = Gravity.CENTER; setPadding(0, 40, 0, 40); textSize = 13f
            }
            snippetsList?.addView(empty)
            return
        }
        
        for ((index, item) in items.withIndex()) {
            val tv = TextView(this).apply {
                text = "🔤 ${item.first}"
                setTextColor(0xFF4CAF50.toInt()); textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(16, 12, 16, 12)
                setBackgroundColor(if (index % 2 == 0) 0xFF2A2A2A.toInt() else 0xFF222222.toInt())
                setOnClickListener {
                    hidePanels()
                    startTypingFromSource(item.second)
                }
            }
            snippetsList?.addView(tv)
        }
    }
    
    private fun hidePanels() {
        mainControls?.visibility = View.VISIBLE
        historyPanel?.visibility = View.GONE
        snippetsPanel?.visibility = View.GONE
        updateUiState()
    }

    private fun startTypingFromSource(text: String) {
        lastTypedText = text
        currentIndex = 0
        isPaused = false
        val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        val activated = prefs.getBoolean("is_activated", false)
        val used = prefs.getInt("used_count", 0)
        if (!activated && used < trialLimit) {
            prefs.edit().putInt("used_count", used + 1).apply()
        }
        simulateHumanTyping(text, startFromScratch = true)
    }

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
            btnPaste?.text = "🔒 تفعيل"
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

    // --- دالة جديدة لتوليد حرف خاطئ بنفس لغة النص ---
    private fun getRandomTypoChar(originalChar: Char): Char {
        // التحقق مما إذا كان الحرف عربياً (بناءً على نطاق اليونيكود العربي)
        val isArabic = originalChar in '\u0600'..'\u06FF'
        return if (isArabic) {
            // حروف عربية شائعة للخطأ
            "أبتثجحخدذرزسشصضطظعغفقكلمنهوي".random()
        } else {
            // حروف إنجليزية
            ('a'..'z').random()
        }
    }

    private fun simulateHumanTyping(text: String, startFromScratch: Boolean) {
        isTyping = true
        isPaused = false
        if (startFromScratch) currentIndex = 0
        updateUiState()

        typingJob = serviceScope.launch {
            try {
                val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                val delaySeconds = prefs.getInt("start_delay", 0)
                if (delaySeconds > 0 && startFromScratch) {
                    for (i in delaySeconds downTo 1) { statusText?.text = "البدء خلال $i..."; delay(1000) }
                }

                val speedPref = prefs.getInt("typing_speed", 1)
                val clusters = mutableListOf<String>()
                val iter = BreakIterator.getCharacterInstance()
                iter.setText(text)
                var start = iter.first()
                var end = iter.next()
                while (end != BreakIterator.DONE) {
                    clusters.add(text.substring(start, end)); start = end; end = iter.next()
                }

                val total = clusters.size
                val kcm = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD)

                while (currentIndex < total) {
                    val cluster = clusters[currentIndex]
                    val ic = currentInputConnection ?: break

                    val isNormalChar = cluster.length == 1 && cluster[0].isLetterOrDigit()
                    val shouldMakeTypo = isNormalChar && Random.nextInt(100) < 3
                    
                    if (shouldMakeTypo && speedPref != 2) {
                        // استخدام الدالة الجديدة لاختيار حرف خاطئ من نفس اللغة
                        val wrongChar = getRandomTypoChar(cluster[0])
                        ic.commitText(wrongChar.toString(), 1)
                        delay(Random.nextLong(150, 300))
                        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
                        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
                        delay(Random.nextLong(100, 200))
                    }

                    try {
                        if (cluster == "\n") {
                            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
                        } else {
                            val events = if (cluster.length <= 2) kcm.getEvents(cluster.toCharArray()) else null
                            if (events != null) { for (e in events) ic.sendKeyEvent(e) } else { ic.commitText(cluster, 1) }
                        }
                    } catch (e: Exception) { ic.commitText(cluster, 1) }

                    currentIndex++
                    statusText?.text = "جاري الكتابة... $currentIndex / $total"
                    
                    val progress = currentIndex.toFloat() / total
                    var baseDelay = when (speedPref) {
                        0 -> Random.nextLong(120, 200)
                        2 -> Random.nextLong(10, 30)
                        else -> {
                            when {
                                progress < 0.1f -> Random.nextLong(90, 140)
                                progress > 0.9f -> Random.nextLong(80, 120)
                                else -> Random.nextLong(30, 60)
                            }
                        }
                    }
                    
                    if (cluster in listOf(" ", ".", ",", "،", "؛", "!", "?", "\n")) {
                        baseDelay += if (speedPref == 2) Random.nextLong(10, 30) else Random.nextLong(60, 150)
                    }
                    delay(baseDelay)
                }
                statusText?.text = "تم ✅"; currentIndex = 0; lastTypedText = ""
            } catch (e: CancellationException) {
                if (currentIndex < lastTypedText.length) { isPaused = true; statusText?.text = "تم الإيقاف مؤقتاً ⏸️" } else { statusText?.text = "تم الإيقاف ⏹" }
                throw e
            } finally {
                isTyping = false; updateUiState()
            }
        }
    }

    override fun onStartInputView(info: android.view.inputmethod.EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val currentClip = getClipboardText()
        if (!currentClip.isNullOrBlank() && currentClip != lastClipboardText) {
            lastClipboardText = currentClip; clipboardHistory?.add(currentClip)
        }
        hidePanels()
        if (!isTyping) updateUiState()
    }

    override fun onDestroy() {
        super.onDestroy(); serviceScope.cancel()
    }
}
