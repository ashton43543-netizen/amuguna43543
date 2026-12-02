package com.amuguna.applock

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.Collator
import java.util.Locale

/** 앱을 열면 나오는 화면: PIN 설정/확인 → 잠글 앱 고르기. */
class MainActivity : Activity() {

    private enum class Screen { NONE, SETUP, VERIFY, CHANGE, MAIN }

    private class AppEntry(val packageName: String, val label: String, val icon: Drawable)

    private lateinit var store: PinStore
    private var screen = Screen.NONE
    private var authed = false
    private var verifier: PinVerifier? = null

    // 설정 화면(접근성 권한)에 다녀오는 동안은 PIN을 다시 묻지 않아요 (최대 3분)
    private var leftForSettings = false
    private var stoppedAt = 0L

    private var apps: List<AppEntry> = emptyList()
    private var query = ""
    private val adapter = AppAdapter()
    private var statusCard: LinearLayout? = null
    private var statusTitle: TextView? = null
    private var statusBody: TextView? = null
    private var statusButtons: LinearLayout? = null
    private var emptyView: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = PinStore(this)
    }

    override fun onStart() {
        super.onStart()
        if (stoppedAt > 0L) {
            val grace = if (leftForSettings) 3 * 60_000L else 0L
            if (System.currentTimeMillis() - stoppedAt > grace) authed = false
            stoppedAt = 0L
            leftForSettings = false
        }
        when {
            !store.hasPin() -> if (screen != Screen.SETUP) showSetPin(initial = true)
            !authed -> if (screen != Screen.VERIFY) showVerify()
            screen == Screen.MAIN -> refreshStatus()
            screen != Screen.CHANGE -> showMain()
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) stoppedAt = System.currentTimeMillis()
    }

    override fun onDestroy() {
        verifier?.dispose()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (screen == Screen.CHANGE) showMain() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    // ───────── PIN 화면 ─────────

    private fun showSetPin(initial: Boolean) {
        verifier?.dispose()
        verifier = null
        screen = if (initial) Screen.SETUP else Screen.CHANGE

        val pad = PinPadView(this, dark = false)
        val askFirst = if (initial) "사용할 PIN 4자리를 정하세요" else "새 PIN 4자리를 입력하세요"
        pad.setTitle(askFirst)
        pad.setMessage(if (initial) "잠긴 앱을 열 때 이 PIN을 입력하게 돼요" else "")

        var first: String? = null
        pad.onPinEntered = { pin ->
            when {
                first == null -> {
                    first = pin
                    pad.setTitle("한 번 더 입력하세요")
                    pad.setMessage("")
                }
                first == pin -> {
                    store.setPin(pin)
                    store.clearFailures()
                    authed = true
                    toast(if (initial) "PIN을 정했어요" else "PIN을 바꿨어요")
                    showMain()
                }
                else -> {
                    first = null
                    pad.shake()
                    pad.setTitle(askFirst)
                    pad.setMessage("두 번 입력한 PIN이 달라요. 처음부터 다시 입력하세요", error = true)
                }
            }
        }
        setScreen(centered(pad), Colors.LIGHT_BG, lightBackground = true)
    }

    private fun showVerify() {
        verifier?.dispose()
        screen = Screen.VERIFY
        val pad = PinPadView(this, dark = false)
        pad.setTitle("PIN을 입력하세요")
        verifier = PinVerifier(pad, store) {
            verifier = null
            authed = true
            showMain()
        }
        setScreen(centered(pad), Colors.LIGHT_BG, lightBackground = true)
    }

    private fun centered(pad: View): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(16), dp(16), dp(16))
        addView(pad, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    // ───────── 메인 화면 ─────────

    private fun showMain() {
        screen = Screen.MAIN
        query = ""

        val title = TextView(this).apply {
            text = "앱잠금"
            textSize = 26f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Colors.TEXT)
        }
        val subtitle = TextView(this).apply {
            text = "켜 둔 앱을 열면 PIN을 물어봐요"
            textSize = 14f
            setTextColor(Colors.MUTED)
        }

        statusTitle = TextView(this).apply {
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Colors.TEXT)
        }
        statusBody = TextView(this).apply {
            textSize = 13f
            setTextColor(Colors.TEXT)
            setLineSpacing(0f, 1.25f)
        }
        statusButtons = LinearLayout(this).apply {
            addView(button("접근성 설정 열기") { openSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
            addView(button("앱 정보 열기") {
                openSettings(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")),
                )
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(8) })
        }
        statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            addView(statusTitle)
            addView(statusBody, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) })
            addView(statusButtons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) })
        }

        val changePin = button("PIN 바꾸기") { showSetPin(initial = false) }

        val search = EditText(this).apply {
            hint = "앱 이름 검색"
            setSingleLine()
            textSize = 15f
            background = roundRect(0xFFF1F3F5.toInt(), dp(12).toFloat())
            setPadding(dp(14), dp(12), dp(14), dp(12))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    query = s?.toString()?.trim().orEmpty()
                    adapter.notifyDataSetChanged()
                }
            })
        }

        emptyView = TextView(this).apply {
            text = "앱 목록을 불러오는 중…"
            textSize = 14f
            setTextColor(Colors.MUTED)
            gravity = Gravity.CENTER
            setPadding(0, dp(32), 0, dp(32))
        }
        val list = ListView(this).apply {
            adapter = this@MainActivity.adapter
            divider = null
            setOnItemClickListener { _, _, position, _ -> toggle(this@MainActivity.adapter.getItem(position)) }
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), 0)
            isFocusableInTouchMode = true // 처음에 키보드가 튀어나오지 않게
            addView(title)
            addView(subtitle, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(2) })
            addView(statusCard, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) })
            addView(changePin, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(10) })
            addView(search, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) })
            addView(emptyView, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(list, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = dp(4) })
        }
        list.emptyView = emptyView
        setScreen(content, Colors.LIGHT_BG, lightBackground = true)
        content.requestFocus()

        refreshStatus()
        loadApps()
    }

    private fun refreshStatus() {
        val card = statusCard ?: return
        val count = store.lockedPackages().size
        if (isServiceEnabled()) {
            card.background = roundRect(Colors.CARD_OK, dp(14).toFloat())
            statusTitle?.text = "✅ 잠금이 작동 중이에요 · ${count}개 앱 잠김"
            statusBody?.text = "💡 '설정' 앱도 잠가 두면 다른 사람이 잠금을 끄거나 이 앱을 지우기 어려워져요."
            statusButtons?.visibility = View.GONE
        } else {
            card.background = roundRect(Colors.CARD_WARN, dp(14).toFloat())
            statusTitle?.text = "⚠️ 접근성 권한을 켜야 잠금이 작동해요"
            statusBody?.text = "1. [접근성 설정 열기] → 설치된 앱 → 앱잠금 → 사용 켜기\n" +
                "2. '제한된 설정' 안내가 뜨면 [앱 정보 열기] → 오른쪽 위 ⋮ → '제한된 설정 허용'을 누른 뒤 1번을 다시 하세요."
            statusButtons?.visibility = View.VISIBLE
        }
    }

    private fun isServiceEnabled(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?: return false
        val me = ComponentName(this, AppLockService::class.java)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    private fun openSettings(intent: Intent) {
        leftForSettings = true
        try {
            startActivity(intent)
        } catch (e: Exception) {
            leftForSettings = false
            toast("설정 화면을 열 수 없어요")
        }
    }

    private fun loadApps() {
        Thread {
            val pm = packageManager
            // 홈 화면 앱은 잠그면 휴대폰을 못 쓰게 되니 목록에서 빼요
            val homes = pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0,
            ).map { it.activityInfo.packageName }.toSet()
            val locked = store.lockedPackages()
            val collator = Collator.getInstance(Locale.KOREAN)
            val loaded = pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0,
            )
                .map { it.activityInfo.applicationInfo }
                .distinctBy { it.packageName }
                .filter { it.packageName != packageName && it.packageName !in homes }
                .map { AppEntry(it.packageName, pm.getApplicationLabel(it).toString(), pm.getApplicationIcon(it)) }
                .sortedWith(
                    compareBy<AppEntry> { it.packageName !in locked }
                        .thenComparator { a, b -> collator.compare(a.label, b.label) },
                )
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                apps = loaded
                emptyView?.text = "앱이 없어요"
                adapter.notifyDataSetChanged()
            }
        }.start()
    }

    private fun toggle(app: AppEntry) {
        val nowLocked = !store.isLocked(app.packageName)
        store.setLocked(app.packageName, nowLocked)
        adapter.notifyDataSetChanged()
        refreshStatus()
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private inner class AppAdapter : BaseAdapter() {
        private fun visible(): List<AppEntry> =
            if (query.isEmpty()) apps
            else apps.filter { it.label.contains(query, ignoreCase = true) || it.packageName.contains(query, ignoreCase = true) }

        override fun getCount() = visible().size
        override fun getItem(position: Int) = visible()[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = (convertView as? LinearLayout) ?: makeRow()
            val app = getItem(position)
            (row.getChildAt(0) as ImageView).setImageDrawable(app.icon)
            (row.getChildAt(1) as TextView).text = app.label
            (row.getChildAt(2) as Switch).isChecked = store.isLocked(app.packageName)
            return row
        }

        private fun makeRow() = LinearLayout(this@MainActivity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(10), dp(4), dp(10))
            addView(ImageView(context), LinearLayout.LayoutParams(dp(40), dp(40)))
            addView(TextView(context).apply {
                textSize = 16f
                setTextColor(Colors.TEXT)
                setSingleLine()
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(14) })
            addView(Switch(context).apply {
                isClickable = false
                isFocusable = false
            })
        }
    }
}
