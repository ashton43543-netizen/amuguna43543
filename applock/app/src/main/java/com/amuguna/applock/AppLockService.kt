package com.amuguna.applock

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

/**
 * 새 앱 화면(Activity)이 열릴 때마다 알림을 받아서,
 * 잠가 둔 앱이면 그 위에 PIN 잠금 화면을 띄워요.
 */
class AppLockService : AccessibilityService() {

    private lateinit var store: PinStore
    private var receiverRegistered = false

    /** 마지막으로 앞에 나와 있던 앱. 화면을 다시 켰을 때 잠금 여부를 판단하는 데 써요. */
    private var foregroundPackage: String? = null

    /** "패키지/클래스"가 실제 앱 화면(Activity)인지 캐시. 팝업·키보드·알림창은 무시하려고요. */
    private val activityCache = HashMap<String, Boolean>()

    /**
     * 잠긴 앱을 쓰는 도중에 잠금 시간대가 시작될 수 있어서, 화면이 켜져 있는 동안 30초마다 다시 확인해요.
     * (앱을 새로 열지 않으면 접근성 알림이 오지 않기 때문이에요)
     */
    private val handler = Handler(Looper.getMainLooper())
    private val scheduleTick = object : Runnable {
        override fun run() {
            val power = getSystemService(PowerManager::class.java)
            if (power?.isInteractive != false && store.schedule().enabled) {
                foregroundPackage?.let { maybeLock(it) }
            }
            handler.postDelayed(this, SCHEDULE_CHECK_MS)
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                // 화면이 꺼지면 풀려 있던 앱도 다시 잠가요
                Intent.ACTION_SCREEN_OFF -> LockState.unlockedPackage = null
                // 화면을 다시 켰는데 잠긴 앱이 떠 있으면 잠금 화면을 띄워요
                Intent.ACTION_USER_PRESENT, Intent.ACTION_SCREEN_ON ->
                    foregroundPackage?.let { maybeLock(it) }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        store = PinStore(this)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenReceiver, filter)
        }
        receiverRegistered = true
        handler.postDelayed(scheduleTick, SCHEDULE_CHECK_MS)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return // 우리 잠금 화면/설정 화면
        val cls = event.className?.toString() ?: return
        if (!isActivity(pkg, cls)) return

        foregroundPackage = pkg
        if (pkg == LockState.unlockedPackage) return

        // 다른 앱으로 넘어왔으니 이전에 풀어 둔 앱은 다시 잠가요
        LockState.unlockedPackage = null
        maybeLock(pkg)
    }

    private fun maybeLock(pkg: String) {
        if (!::store.isInitialized) return
        if (pkg == packageName || pkg == LockState.unlockedPackage) return
        if (!store.isLocked(pkg)) return
        val schedule = store.schedule()
        if (!schedule.isActiveNow()) return // 지금은 잠금 시간이 아니에요
        if (store.lockMode() == PinStore.MODE_BLOCK) {
            kickOut(pkg, schedule)
            return
        }
        val intent = Intent(this, LockActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            .putExtra(LockActivity.EXTRA_PACKAGE, pkg)
        startActivity(intent)
    }

    /** 바로 내보내기: PIN 화면 없이 홈 화면으로 보내고, 언제까지 못 쓰는지 잠깐 알려 줘요. */
    private fun kickOut(pkg: String, schedule: LockSchedule) {
        performGlobalAction(GLOBAL_ACTION_HOME)

        // 같은 앱을 연달아 열 때 알림이 쌓이지 않게 2초에 한 번만 띄워요
        val now = System.currentTimeMillis()
        if (pkg == lastKickPackage && now - lastKickAt < 2_000L) return
        lastKickPackage = pkg
        lastKickAt = now

        val label = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (e: PackageManager.NameNotFoundException) {
            "이 앱"
        }
        val until = schedule.describeUntilNow()?.let { " ($it)" } ?: ""
        Toast.makeText(this, "⛔ $label · 지금은 쓸 수 없는 시간이에요$until", Toast.LENGTH_LONG).show()
    }

    private var lastKickPackage: String? = null
    private var lastKickAt = 0L

    private fun isActivity(pkg: String, cls: String): Boolean =
        activityCache.getOrPut("$pkg/$cls") {
            try {
                packageManager.getActivityInfo(ComponentName(pkg, cls), 0)
                true
            } catch (e: PackageManager.NameNotFoundException) {
                false
            }
        }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        handler.removeCallbacks(scheduleTick)
        if (receiverRegistered) {
            unregisterReceiver(screenReceiver)
            receiverRegistered = false
        }
        LockState.unlockedPackage = null
        super.onDestroy()
    }

    companion object {
        private const val SCHEDULE_CHECK_MS = 30_000L
    }
}
