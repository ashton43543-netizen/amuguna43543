package com.amuguna.applock

import android.os.Handler
import android.os.Looper

/**
 * 키패드에 붙어서 PIN을 확인해요. 5번 틀리면 30초 동안 입력을 막아요.
 * 잠금 화면과 앱 설정 화면이 같이 써요.
 */
class PinVerifier(
    private val pad: PinPadView,
    private val store: PinStore,
    private val onSuccess: () -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var showingLockout = false
    private val tick = Runnable { refresh() }

    init {
        pad.onPinEntered = ::check
        refresh()
    }

    fun refresh() {
        handler.removeCallbacks(tick)
        val remaining = store.lockoutRemainingMs()
        if (remaining > 0) {
            showingLockout = true
            pad.setInputEnabled(false)
            pad.setMessage("너무 많이 틀렸어요 · ${(remaining + 999) / 1000}초 후에 다시 시도하세요", error = true)
            handler.postDelayed(tick, 500)
        } else {
            pad.setInputEnabled(true)
            if (showingLockout) {
                showingLockout = false
                pad.setMessage("")
            }
        }
    }

    fun dispose() {
        handler.removeCallbacks(tick)
        pad.onPinEntered = null
    }

    private fun check(pin: String) {
        if (store.lockoutRemainingMs() > 0) {
            refresh()
            return
        }
        if (store.checkPin(pin)) {
            store.clearFailures()
            dispose()
            onSuccess()
            return
        }
        pad.shake()
        val left = store.registerFailure()
        if (left == 0) refresh() else pad.setMessage("PIN이 틀렸어요 · ${left}번 남았어요", error = true)
    }
}
