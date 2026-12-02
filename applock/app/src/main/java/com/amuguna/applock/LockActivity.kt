package com.amuguna.applock

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** 잠긴 앱 위에 뜨는 PIN 입력 화면. */
class LockActivity : Activity() {

    private lateinit var store: PinStore
    private lateinit var pad: PinPadView
    private lateinit var iconView: ImageView
    private lateinit var nameView: TextView
    private var verifier: PinVerifier? = null
    private var targetPackage: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = PinStore(this)

        iconView = ImageView(this)
        nameView = TextView(this).apply {
            textSize = 16f
            setTextColor(Colors.DARK_MUTED)
            gravity = Gravity.CENTER
        }
        pad = PinPadView(this, dark = true)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(16), dp(16), dp(16))
            addView(iconView, LinearLayout.LayoutParams(dp(64), dp(64)))
            addView(nameView, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                topMargin = dp(10)
                bottomMargin = dp(28)
            })
            addView(pad, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        nameView.setTypeface(nameView.typeface, Typeface.BOLD)
        setScreen(content, Colors.DARK_BG, lightBackground = false)

        showTarget(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        showTarget(intent)
    }

    override fun onResume() {
        super.onResume()
        verifier?.refresh()
    }

    private fun showTarget(intent: Intent) {
        val pkg = intent.getStringExtra(EXTRA_PACKAGE)
        if (pkg == null || pkg == LockState.unlockedPackage) {
            finishQuietly()
            return
        }
        // 같은 앱 잠금 화면이 이미 떠 있으면 입력 중인 PIN을 지우지 않아요
        if (pkg == targetPackage && verifier != null) return
        targetPackage = pkg

        val pm = packageManager
        try {
            val info = pm.getApplicationInfo(pkg, 0)
            iconView.setImageDrawable(pm.getApplicationIcon(info))
            nameView.text = "${pm.getApplicationLabel(info)} 잠금"
        } catch (e: PackageManager.NameNotFoundException) {
            iconView.setImageDrawable(null)
            nameView.text = "잠긴 앱"
        }

        pad.clear()
        pad.setTitle("PIN을 입력하세요")
        pad.setMessage("")
        verifier?.dispose()
        verifier = PinVerifier(pad, store) {
            LockState.unlockedPackage = targetPackage
            finishQuietly()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // 잠금을 풀지 않고 나가면 홈 화면으로 보내요
        startActivity(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        finishQuietly()
    }

    override fun onDestroy() {
        verifier?.dispose()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun finishQuietly() {
        finish()
        overridePendingTransition(0, 0)
    }

    companion object {
        const val EXTRA_PACKAGE = "com.amuguna.applock.extra.PACKAGE"
    }
}
