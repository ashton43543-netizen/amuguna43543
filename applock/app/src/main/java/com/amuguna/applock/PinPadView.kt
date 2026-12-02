package com.amuguna.applock

import android.animation.ObjectAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** 숫자 키패드 + 입력 표시 점. PIN 4자리가 채워지면 onPinEntered가 불려요. */
class PinPadView(context: Context, private val dark: Boolean) : LinearLayout(context) {

    var onPinEntered: ((String) -> Unit)? = null

    private val fg = if (dark) Colors.DARK_TEXT else Colors.TEXT
    private val muted = if (dark) Colors.DARK_MUTED else Colors.MUTED
    private val keyBg = if (dark) 0x26FFFFFF else 0xFFF1F3F5.toInt()

    private val titleView = TextView(context)
    private val messageView = TextView(context)
    private val dotsRow = LinearLayout(context)
    private val entered = StringBuilder()
    private var inputEnabled = true

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL

        titleView.apply {
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(fg)
            gravity = Gravity.CENTER
        }
        addView(titleView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        dotsRow.gravity = Gravity.CENTER
        repeat(PinStore.PIN_LENGTH) {
            dotsRow.addView(View(context), LayoutParams(dp(14), dp(14)).apply {
                marginStart = dp(9)
                marginEnd = dp(9)
            })
        }
        addView(dotsRow, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(24)
        })

        messageView.apply {
            textSize = 14f
            gravity = Gravity.CENTER
            minHeight = dp(40)
        }
        addView(messageView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
        })

        val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("", "0", "⌫"))
        for (row in rows) {
            val line = LinearLayout(context).apply { gravity = Gravity.CENTER }
            for (label in row) line.addView(makeKey(label))
            addView(line, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
        updateDots()
    }

    fun setTitle(text: String) {
        titleView.text = text
    }

    fun setMessage(text: String, error: Boolean = false) {
        messageView.text = text
        messageView.setTextColor(if (error) Colors.ERROR else muted)
    }

    fun setInputEnabled(enabled: Boolean) {
        inputEnabled = enabled
        alpha = if (enabled) 1f else 0.6f
    }

    fun clear() {
        entered.clear()
        updateDots()
    }

    fun shake() {
        ObjectAnimator.ofFloat(dotsRow, "translationX", 0f, 24f, -24f, 16f, -16f, 8f, -8f, 0f)
            .setDuration(400)
            .start()
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    private fun makeKey(label: String): View {
        val size = dp(76)
        val key = TextView(context).apply {
            text = label
            textSize = if (label == "⌫") 22f else 26f
            setTextColor(fg)
            gravity = Gravity.CENTER
        }
        val params = LayoutParams(size, size).apply { setMargins(dp(10), dp(8), dp(10), dp(8)) }
        key.layoutParams = params
        if (label.isEmpty()) return key

        val shape = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (label == "⌫") 0 else keyBg)
        }
        val ripple = if (dark) 0x40FFFFFF else 0x22000000
        key.background = RippleDrawable(ColorStateList.valueOf(ripple), shape, GradientDrawable().apply {
            this.shape = GradientDrawable.OVAL
            setColor(Colors.TEXT)
        })
        key.isClickable = true
        key.contentDescription = if (label == "⌫") "지우기" else label
        key.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            if (label == "⌫") backspace() else press(label[0])
        }
        if (label == "⌫") {
            key.setOnLongClickListener { clear(); true }
        }
        return key
    }

    private fun press(digit: Char) {
        if (!inputEnabled || entered.length >= PinStore.PIN_LENGTH) return
        entered.append(digit)
        updateDots()
        if (entered.length == PinStore.PIN_LENGTH) {
            val pin = entered.toString()
            // 마지막 점이 채워지는 걸 잠깐 보여 준 뒤 확인해요
            postDelayed({
                clear()
                onPinEntered?.invoke(pin)
            }, 120)
        }
    }

    private fun backspace() {
        if (!inputEnabled || entered.isEmpty() || entered.length >= PinStore.PIN_LENGTH) return
        entered.deleteCharAt(entered.length - 1)
        updateDots()
    }

    private fun updateDots() {
        for (i in 0 until dotsRow.childCount) {
            val filled = i < entered.length
            dotsRow.getChildAt(i).background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                if (filled) setColor(if (dark) Colors.DARK_TEXT else Colors.PRIMARY)
                else setStroke(dp(2), muted)
            }
        }
    }

    private fun dp(v: Int) = context.dp(v)
}
