package com.amuguna.applock

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ComponentName
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.Collator
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** 앱을 열면 나오는 화면: PIN 설정/확인 → 잠글 앱 고르기. */
class MainActivity : Activity() {

    companion object {
        private const val MAX_HARD_LOCK_MS = 30L * 24 * 60 * 60 * 1000
    }

    private enum class Screen { NONE, SETUP, VERIFY, CHANGE, MAIN, HARD }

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
    private val handler = Handler(Looper.getMainLooper())
    private var hardTick: Runnable? = null
    private var statusCard: LinearLayout? = null
    private var statusTitle: TextView? = null
    private var statusBody: TextView? = null
    private var statusButtons: LinearLayout? = null
    private var emptyView: TextView? = null
    private var scheduleText: TextView? = null
    private var modeText: TextView? = null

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
        route()
    }

    private fun route() {
        when {
            // 기한 잠금 중에는 PIN도 묻지 않고 남은 시간만 보여 줘요
            store.isHardLocked() -> showHardLocked()
            !store.hasPin() -> if (screen != Screen.SETUP) showSetPin(initial = true)
            !authed -> if (screen != Screen.VERIFY) showVerify()
            screen == Screen.MAIN -> refreshStatus()
            screen != Screen.CHANGE -> showMain()
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) stoppedAt = System.currentTimeMillis()
        hardTick?.let { handler.removeCallbacks(it) }
    }

    override fun onDestroy() {
        hardTick?.let { handler.removeCallbacks(it) }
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
            text = "잠금"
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

        scheduleText = TextView(this).apply {
            textSize = 14f
            setTextColor(Colors.TEXT)
            setLineSpacing(0f, 1.2f)
        }
        val scheduleRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = roundRect(0xFFF1F3F5.toInt(), dp(14).toFloat())
            setPadding(dp(16), dp(8), dp(8), dp(8))
            addView(scheduleText, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(button("시간 정하기") { showScheduleDialog() })
        }

        modeText = TextView(this).apply {
            textSize = 14f
            setTextColor(Colors.TEXT)
            setLineSpacing(0f, 1.2f)
        }
        val modeRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = roundRect(0xFFF1F3F5.toInt(), dp(14).toFloat())
            setPadding(dp(16), dp(8), dp(8), dp(8))
            addView(modeText, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(button("바꾸기") { showModeDialog() })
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
            addView(scheduleRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) })
            addView(modeRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
            addView(LinearLayout(context).apply {
                addView(changePin)
                addView(button("🔒 기한 잠금") { showHardLockDialog() },
                    LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(8) })
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(10) })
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
            statusBody?.text = "1. [접근성 설정 열기] → 설치된 앱 → 잠금 → 사용 켜기\n" +
                "2. '제한된 설정' 안내가 뜨면 [앱 정보 열기] → 오른쪽 위 ⋮ → '제한된 설정 허용'을 누른 뒤 1번을 다시 하세요."
            statusButtons?.visibility = View.VISIBLE
        }

        val schedule = store.schedule()
        scheduleText?.text = if (!schedule.enabled) {
            "⏰ 잠금 시간: 항상"
        } else {
            val shown = schedule.windows.take(3).joinToString("\n") { "· ${it.describe()}" }
            val more = if (schedule.windows.size > 3) "\n· 외 ${schedule.windows.size - 3}개" else ""
            val now = if (schedule.isActiveNow()) "지금은 잠기는 시간이에요" else "지금은 잠기지 않는 시간이에요"
            "⏰ 잠금 시간\n$shown$more\n$now"
        }
        modeText?.text = if (store.lockMode() == PinStore.MODE_BLOCK) {
            "⛔ 잠긴 앱을 열면: 바로 내보내기\nPIN 입력 없이 홈 화면으로 나가져요"
        } else {
            "🔢 잠긴 앱을 열면: PIN 물어보기"
        }
    }

    // ───────── 기한 잠금 ─────────

    /** 기한 잠금 중 화면: 남은 시간만 보여 주고 아무것도 바꿀 수 없어요. */
    private fun showHardLocked() {
        verifier?.dispose()
        verifier = null
        authed = false
        screen = Screen.HARD

        val remaining = TextView(this).apply {
            textSize = 18f
            setTextColor(Colors.TEXT)
            gravity = Gravity.CENTER
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
            addView(TextView(context).apply {
                text = "🔒"
                textSize = 56f
                gravity = Gravity.CENTER
            })
            addView(TextView(context).apply {
                text = "${HardLock.formatEnd(store.hardLockUntil())}까지\n잠겨 있어요"
                textSize = 22f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Colors.TEXT)
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(16) })
            addView(remaining, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(12) })
            addView(TextView(context).apply {
                text = "이 시간 전에는 PIN으로도 풀 수 없어요."
                textSize = 14f
                setTextColor(Colors.MUTED)
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(20) })
        }
        setScreen(content, Colors.LIGHT_BG, lightBackground = true)

        hardTick?.let { handler.removeCallbacks(it) }
        val tick = object : Runnable {
            override fun run() {
                val left = store.hardLockRemainingMs()
                if (left <= 0L) {
                    // 끝났으면 평소처럼 PIN 화면으로
                    hardTick = null
                    screen = Screen.NONE
                    route()
                    return
                }
                remaining.text = "남은 시간: ${HardLock.describeRemaining(left)}"
                handler.postDelayed(this, 15_000L)
            }
        }
        hardTick = tick
        tick.run()
    }

    /** 기한 잠금 시작: 날짜·시각을 고르고, 한 번 더 확인한 뒤 시작해요. */
    private fun showHardLockDialog() {
        if (!isServiceEnabled()) {
            toast("먼저 접근성 권한을 켜 주세요")
            return
        }
        val cal = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        var blockSystem = true

        val dateButton = Button(this).apply { isAllCaps = false }
        val timeButton = Button(this).apply { isAllCaps = false }
        val systemSwitch = Switch(this).apply {
            text = "설정·앱 삭제·스토어도 막기 (추천)"
            textSize = 15f
            setTextColor(Colors.TEXT)
            isChecked = blockSystem
        }
        val summary = TextView(this).apply {
            textSize = 14f
            setLineSpacing(0f, 1.25f)
        }

        fun render() {
            dateButton.text = SimpleDateFormat("M월 d일 (E)", Locale.KOREAN).format(cal.time)
            timeButton.text = SimpleDateFormat("a h:mm", Locale.KOREAN).format(cal.time)
            val left = cal.timeInMillis - System.currentTimeMillis()
            summary.setTextColor(if (left <= 0L) Colors.ERROR else Colors.MUTED)
            val apps = store.lockedPackages().size
            summary.text = if (left <= 0L) {
                "지금보다 나중 시각을 골라 주세요."
            } else {
                "${HardLock.formatEnd(cal.timeInMillis)}까지 (${HardLock.describeRemaining(left)})\n" +
                    "잠긴 앱 ${apps}개" + (if (blockSystem) "와 설정·앱 삭제·스토어를" else "를") +
                    " 쓸 수 없어요. 그 전에는 PIN으로도 못 풀고, 이 앱에서도 아무것도 바꿀 수 없어요." +
                    (if (!blockSystem) "\n⚠️ 설정을 막지 않으면 접근성 권한을 꺼서 풀 수 있어요." else "")
            }
        }

        dateButton.setOnClickListener {
            DatePickerDialog(this, { _, y, m, d ->
                cal.set(y, m, d)
                render()
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).apply {
                datePicker.minDate = System.currentTimeMillis() - 1000L
                datePicker.maxDate = System.currentTimeMillis() + MAX_HARD_LOCK_MS
            }.show()
        }
        timeButton.setOnClickListener {
            TimePickerDialog(this, { _, h, min ->
                cal.set(Calendar.HOUR_OF_DAY, h)
                cal.set(Calendar.MINUTE, min)
                render()
            }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), false).show()
        }
        systemSwitch.setOnCheckedChangeListener { _, checked ->
            blockSystem = checked
            render()
        }

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(8))
            addView(TextView(context).apply {
                text = "언제까지 잠글까요?"
                textSize = 15f
                setTextColor(Colors.TEXT)
            })
            addView(LinearLayout(context).apply {
                addView(dateButton, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(timeButton, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
            addView(systemSwitch, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) })
            addView(summary, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) })
        }
        render()

        val dialog = AlertDialog.Builder(this)
            .setTitle("🔒 기한 잠금")
            .setView(ScrollView(this).apply { addView(body) })
            .setNegativeButton("취소", null)
            .setPositiveButton("다음", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val until = cal.timeInMillis
                val left = until - System.currentTimeMillis()
                when {
                    left <= 60_000L -> toast("지금보다 나중 시각을 골라 주세요")
                    left > MAX_HARD_LOCK_MS -> toast("최대 30일까지만 잠글 수 있어요")
                    store.lockedPackages().isEmpty() && !blockSystem -> toast("잠글 앱을 먼저 골라 주세요")
                    else -> {
                        dialog.dismiss()
                        confirmHardLock(until, blockSystem)
                    }
                }
            }
        }
        dialog.show()
    }

    private fun confirmHardLock(until: Long, blockSystem: Boolean) {
        val left = until - System.currentTimeMillis()
        val what = if (blockSystem) "잠긴 앱, 설정, 앱 삭제, 스토어" else "잠긴 앱"
        AlertDialog.Builder(this)
            .setTitle("정말 시작할까요?")
            .setMessage(
                "${HardLock.formatEnd(until)}까지 (${HardLock.describeRemaining(left)}) $what 를 쓸 수 없어요.\n\n" +
                    "시작하면 그 시각 전에는 PIN을 알아도 풀 수 없고, 되돌릴 수 없어요.",
            )
            .setNegativeButton("취소", null)
            .setPositiveButton("시작") { _, _ ->
                store.startHardLock(until, blockSystem)
                LockState.unlockedPackage = null
                showHardLocked()
            }
            .show()
    }

    // ───────── 잠금 방식 ─────────

    private fun showModeDialog() {
        val modes = arrayOf(PinStore.MODE_PIN, PinStore.MODE_BLOCK)
        val labels = arrayOf(
            "🔢 PIN 물어보기\nPIN을 맞게 넣으면 열려요",
            "⛔ 바로 내보내기\nPIN 입력 화면 없이 그냥 홈 화면으로 나가져요",
        )
        var chosen = modes.indexOf(store.lockMode()).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("잠긴 앱을 열면")
            .setSingleChoiceItems(labels, chosen) { _, which -> chosen = which }
            .setNegativeButton("취소", null)
            .setPositiveButton("저장") { _, _ ->
                val mode = modes[chosen]
                store.setLockMode(mode)
                LockState.unlockedPackage = null // 풀어 둔 앱이 있어도 새 방식으로 다시 잠가요
                refreshStatus()
                if (mode == PinStore.MODE_BLOCK) warnAboutBlockMode()
            }
            .show()
    }

    /** 바로 내보내기는 되돌릴 방법이 이 앱뿐이라, 주의할 점을 한 번 알려 줘요. */
    private fun warnAboutBlockMode() {
        val notes = mutableListOf<String>()
        if (!store.schedule().enabled) {
            notes += "• 잠금 시간을 정하지 않아서 잠긴 앱을 언제나 못 써요. ⏰ [시간 정하기]에서 시간을 정해 두는 걸 추천해요."
        }
        if (store.lockedPackages().any { it == "com.android.settings" }) {
            notes += "• '설정' 앱도 잠겨 있어서, 잠금 시간에는 설정에도 못 들어가요."
        }
        notes += "• 다시 쓰고 싶으면 이 잠금 앱에서 PIN을 넣고 방식을 'PIN 물어보기'로 바꾸면 돼요."
        AlertDialog.Builder(this)
            .setTitle("바로 내보내기로 바꿨어요")
            .setMessage(notes.joinToString("\n\n"))
            .setPositiveButton("확인", null)
            .show()
    }

    // ───────── 잠금 시간대 ─────────

    /** 잠금 시간대 목록: 여러 개를 추가·수정·삭제하고, 요일별로 언제 잠기는지 보여 줘요. */
    private fun showScheduleDialog() {
        val saved = store.schedule()
        var enabled = saved.enabled
        val windows = saved.windows.toMutableList()

        val enabledSwitch = Switch(this).apply {
            text = "정한 시간에만 잠그기"
            textSize = 16f
            setTextColor(Colors.TEXT)
            isChecked = enabled
        }
        val hint = TextView(this).apply {
            textSize = 14f
            setLineSpacing(0f, 1.25f)
        }
        val listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val weeklyTitle = TextView(this).apply {
            text = "요일별 잠금 시간 · [+]를 누르면 그날에만 시간대를 더 넣어요"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Colors.TEXT)
        }
        val weekly = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var render: () -> Unit
        val addButton = button("+ 시간대 추가") {
            showWindowEditor(LockSchedule.suggestedWindow(windows), isNew = true) { added ->
                windows.add(added)
                render()
            }
        }
        val detail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(listBox, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) })
            addView(addButton, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) })
            addView(weeklyTitle, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) })
            addView(weekly, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) })
        }

        render = {
            listBox.removeAllViews()
            if (windows.isEmpty()) {
                listBox.addView(TextView(this).apply {
                    text = "아직 정한 시간대가 없어요"
                    textSize = 14f
                    setTextColor(Colors.MUTED)
                    setPadding(0, dp(6), 0, dp(6))
                })
            }
            windows.forEachIndexed { index, window ->
                val label = TextView(this).apply {
                    text = window.describe()
                    textSize = 15f
                    setTextColor(Colors.TEXT)
                }
                val delete = smallButton("삭제") {
                    windows.removeAt(index)
                    render()
                }.apply { setTextColor(Colors.ERROR) }
                val row = LinearLayout(this).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    background = roundRect(0xFFF1F3F5.toInt(), dp(12).toFloat())
                    setPadding(dp(14), dp(2), dp(2), dp(2))
                    isClickable = true
                    setOnClickListener {
                        showWindowEditor(window, isNew = false) { edited ->
                            windows[index] = edited
                            render()
                        }
                    }
                    addView(label, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    addView(delete)
                }
                listBox.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(6) })
            }

            detail.visibility = if (enabled) View.VISIBLE else View.GONE
            hint.setTextColor(if (enabled && windows.isEmpty()) Colors.ERROR else Colors.MUTED)
            hint.text = when {
                !enabled -> "꺼 두면 잠긴 앱은 언제나 잠겨요.\n켜면 요일마다 잠글 시간을 여러 개 정할 수 있어요."
                windows.isEmpty() -> "시간대를 하나 이상 추가해 주세요."
                else -> "아래 시간대 중 하나라도 해당하면 잠기고, 그 밖의 시간에는 PIN 없이 열려요. 누르면 고칠 수 있어요."
            }
            weekly.removeAllViews()
            LockSchedule(true, windows.toList()).describeByDay().forEachIndexed { day, line ->
                val text = TextView(this).apply {
                    this.text = line
                    textSize = 14f
                    setTextColor(if (line.endsWith("안 잠김")) Colors.MUTED else Colors.TEXT)
                }
                val add = smallButton("+") {
                    // 그 요일에만 해당하는 시간대를 새로 만들어요
                    showWindowEditor(TimeWindow(9 * 60, 18 * 60, 1 shl day), isNew = true) { added ->
                        windows.add(added)
                        render()
                    }
                }.apply {
                    textSize = 18f
                    contentDescription = "${TimeWindow.DAY_NAMES[day]}요일 시간대 추가"
                }
                weekly.addView(LinearLayout(this).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(text, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    addView(add, LinearLayout.LayoutParams(dp(48), dp(40)))
                })
            }
        }

        enabledSwitch.setOnCheckedChangeListener { _, checked ->
            enabled = checked
            render()
        }

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(8))
            addView(enabledSwitch)
            addView(hint, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
            addView(detail)
        }
        render()

        val dialog = AlertDialog.Builder(this)
            .setTitle("잠금 시간대")
            .setView(ScrollView(this).apply { addView(body) })
            .setNegativeButton("취소", null)
            .setPositiveButton("저장", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                // 켜 놓고 시간대가 하나도 없으면 아무 때도 안 잠기니까 저장하지 않아요
                if (enabled && windows.isEmpty()) {
                    toast("시간대를 하나 이상 추가해 주세요")
                    return@setOnClickListener
                }
                val schedule = LockSchedule(enabled, windows.toList())
                store.setSchedule(schedule)
                refreshStatus()
                toast(if (enabled) "잠금 시간 ${windows.size}개를 저장했어요" else "이제 언제나 잠겨요")
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    /** 시간대 하나 고치기: 시작·끝 시각과 요일 */
    private fun showWindowEditor(initial: TimeWindow, isNew: Boolean, onDone: (TimeWindow) -> Unit) {
        var draft = initial

        val startButton = Button(this).apply { isAllCaps = false }
        val endButton = Button(this).apply { isAllCaps = false }
        val dayViews = TimeWindow.DAY_NAMES.map { name ->
            TextView(this).apply {
                text = name
                textSize = 15f
                gravity = Gravity.CENTER
            }
        }
        val summary = TextView(this).apply {
            textSize = 14f
            setLineSpacing(0f, 1.25f)
        }

        fun render() {
            startButton.text = "시작  ${TimeWindow.formatTime(draft.startMinute)}"
            val nextDay = if (draft.isOvernight) "다음 날 " else ""
            endButton.text = "끝  $nextDay${TimeWindow.formatTime(draft.endMinute)}"
            dayViews.forEachIndexed { i, v ->
                val on = draft.isDayOn(i)
                v.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (on) Colors.PRIMARY else 0xFFF1F3F5.toInt())
                }
                v.setTextColor(if (on) Colors.DARK_TEXT else Colors.MUTED)
            }
            summary.setTextColor(if (draft.days == 0) Colors.ERROR else Colors.MUTED)
            summary.text = if (draft.days == 0) {
                "요일을 하나 이상 골라 주세요."
            } else {
                val overnight = if (draft.isOvernight) "\n밤을 넘기는 시간은 시작하는 요일 기준이에요. (예: 금 22:00 → 토 07:00)" else ""
                "${draft.describe()}에 잠겨요.$overnight\n시작과 끝을 같게 하면 하루 종일 잠겨요."
            }
        }

        fun pickTime(current: Int, onPicked: (Int) -> Unit) {
            TimePickerDialog(this, { _, h, m -> onPicked(h * 60 + m); render() }, current / 60, current % 60, true).show()
        }

        startButton.setOnClickListener { pickTime(draft.startMinute) { draft = draft.copy(startMinute = it) } }
        endButton.setOnClickListener { pickTime(draft.endMinute) { draft = draft.copy(endMinute = it) } }
        dayViews.forEachIndexed { i, v ->
            v.setOnClickListener {
                draft = draft.copy(days = draft.days xor (1 shl i))
                render()
            }
        }

        val times = LinearLayout(this).apply {
            addView(startButton, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(endButton, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
        }
        val daysRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            for (v in dayViews) addView(v, LinearLayout.LayoutParams(dp(36), dp(36)).apply {
                marginStart = dp(3)
                marginEnd = dp(3)
            })
        }
        val presets = LinearLayout(this).apply {
            addView(smallButton("매일") { draft = draft.copy(days = TimeWindow.ALL_DAYS); render() })
            addView(smallButton("평일") { draft = draft.copy(days = TimeWindow.WEEKDAYS); render() })
            addView(smallButton("주말") { draft = draft.copy(days = TimeWindow.WEEKEND); render() })
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(8))
            addView(times)
            addView(daysRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(14) })
            addView(presets, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                topMargin = dp(6)
                gravity = Gravity.CENTER_HORIZONTAL
            })
            addView(summary, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) })
        }
        render()

        val dialog = AlertDialog.Builder(this)
            .setTitle(if (isNew) "시간대 추가" else "시간대 고치기")
            .setView(ScrollView(this).apply { addView(body) })
            .setNegativeButton("취소", null)
            .setPositiveButton("확인", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (draft.days == 0) {
                    toast("요일을 하나 이상 골라 주세요")
                    return@setOnClickListener
                }
                onDone(draft)
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun smallButton(label: String, onClick: () -> Unit) =
        Button(this, null, android.R.attr.borderlessButtonStyle).apply {
            text = label
            isAllCaps = false
            setTextColor(Colors.PRIMARY)
            setOnClickListener { onClick() }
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
