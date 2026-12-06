package com.example.smartpaste

import android.content.ClipboardManager
import android.content.Context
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
    private var typingJob: Job? = null // متغير جديد لحفظ المهمة الجارية
    private var isTyping = false
    private var statusText: TextView? = null
    private var btnPaste: Button? = null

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

        btnPaste?.setOnClickListener {
            if (isTyping) {
                // إذا تم الضغط عليه وهو يكتب، قم بإلغاء المهمة
                typingJob?.cancel()
                return@setOnClickListener
            }
            
            val text = getClipboardText()
            if (text.isNullOrEmpty()) {
                statusText?.text = "الحافظة فارغة!"
            } else {
                simulateHumanTyping(text)
            }
        }
        return view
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

        // حفظ المهمة في المتغير typingJob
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
                // هذا الجزء يعمل عندما يتم إلغاء المهمة بزر الإيقاف
                statusText?.text = "تم الإيقاف ⏹"
                throw e // إعادة رمي الاستثناء لإيقاف المهمة رسمياً
            } finally {
                // هذا الجزء يعمل دائماً (سواء اكتملت الكتابة أو تم إيقافها)
                isTyping = false
                btnPaste?.text = "لصق ذكي"
                btnPaste?.backgroundTintList = android.content.res.ColorStateList.valueOf(0xFF007ACC.toInt())
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
