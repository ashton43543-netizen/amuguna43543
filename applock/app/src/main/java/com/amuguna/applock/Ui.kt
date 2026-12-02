package com.amuguna.applock

import android.app.Activity
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsetsController
import android.widget.FrameLayout
import kotlin.math.roundToInt

object Colors {
    const val PRIMARY = 0xFF3B5BDB.toInt()
    const val TEXT = 0xFF111827.toInt()
    const val MUTED = 0xFF6B7280.toInt()
    const val ERROR = 0xFFE03131.toInt()
    const val LIGHT_BG = 0xFFFFFFFF.toInt()
    const val CARD_OK = 0xFFEBFBEE.toInt()
    const val CARD_WARN = 0xFFFFF4E6.toInt()
    const val DARK_BG = 0xFF111827.toInt()
    const val DARK_TEXT = 0xFFFFFFFF.toInt()
    const val DARK_MUTED = 0xFF9CA3AF.toInt()
}

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

fun roundRect(color: Int, radiusPx: Float): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusPx
    }

/** 상태바·내비게이션바 영역을 피해서 화면을 채우고, 시스템 아이콘 색을 배경에 맞춰요. */
fun Activity.setScreen(content: View, background: Int, lightBackground: Boolean) {
    val root = FrameLayout(this).apply {
        fitsSystemWindows = true
        setBackgroundColor(background)
        addView(
            content,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
    }
    setContentView(root)

    @Suppress("DEPRECATION")
    window.statusBarColor = background
    @Suppress("DEPRECATION")
    window.navigationBarColor = background

    if (Build.VERSION.SDK_INT >= 30) {
        val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (lightBackground) mask else 0, mask)
    } else {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (lightBackground) {
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        } else {
            0
        }
    }
}
