package com.amuguna.applock

import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** PIN(해시로만 저장), 잠긴 앱 목록, 틀린 횟수를 이 앱 전용 저장소에 보관해요. */
class PinStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("applock", Context.MODE_PRIVATE)

    fun hasPin(): Boolean = prefs.contains(KEY_HASH)

    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs.edit()
            .putString(KEY_SALT, encode(salt))
            .putString(KEY_HASH, encode(hash(pin, salt)))
            .apply()
    }

    fun checkPin(pin: String): Boolean {
        val salt = prefs.getString(KEY_SALT, null)?.let(::decode) ?: return false
        val expected = prefs.getString(KEY_HASH, null)?.let(::decode) ?: return false
        return MessageDigest.isEqual(expected, hash(pin, salt))
    }

    fun lockedPackages(): Set<String> = prefs.getStringSet(KEY_LOCKED, null) ?: emptySet()

    fun isLocked(pkg: String): Boolean = pkg in lockedPackages()

    fun setLocked(pkg: String, locked: Boolean) {
        val updated = HashSet(lockedPackages())
        if (locked) updated.add(pkg) else updated.remove(pkg)
        prefs.edit().putStringSet(KEY_LOCKED, updated).apply()
    }

    fun schedule(): LockSchedule {
        val d = LockSchedule.DEFAULT
        val windows = if (prefs.contains(KEY_SCHED_WINDOWS)) {
            LockSchedule.decodeWindows(prefs.getString(KEY_SCHED_WINDOWS, null))
        } else if (prefs.contains(KEY_SCHED_START)) {
            // 예전 버전(시간대 1개)에서 저장한 값을 그대로 가져와요
            listOf(
                TimeWindow(
                    prefs.getInt(KEY_SCHED_START, 22 * 60),
                    prefs.getInt(KEY_SCHED_END, 7 * 60),
                    prefs.getInt(KEY_SCHED_DAYS, TimeWindow.ALL_DAYS),
                ),
            )
        } else {
            d.windows
        }
        return LockSchedule(enabled = prefs.getBoolean(KEY_SCHED_ON, d.enabled), windows = windows)
    }

    fun setSchedule(s: LockSchedule) {
        prefs.edit()
            .putBoolean(KEY_SCHED_ON, s.enabled)
            .putString(KEY_SCHED_WINDOWS, LockSchedule.encodeWindows(s.windows))
            .remove(KEY_SCHED_START)
            .remove(KEY_SCHED_END)
            .remove(KEY_SCHED_DAYS)
            .apply()
    }

    // ───── 기한 잠금 ─────

    /** 기한 잠금이 끝나는 시각(epoch ms). 기한 잠금 중이 아니면 0. */
    fun hardLockUntil(): Long = prefs.getLong(KEY_HARD_UNTIL, 0L)

    fun hardLockRemainingMs(): Long = (hardLockUntil() - System.currentTimeMillis()).coerceAtLeast(0L)

    fun isHardLocked(): Boolean = hardLockRemainingMs() > 0L

    /** 기한 잠금 중 설정·앱 삭제·스토어 화면도 막는지 */
    fun hardLockBlocksSystem(): Boolean = prefs.getBoolean(KEY_HARD_SYSTEM, true)

    fun startHardLock(untilEpochMs: Long, blockSystem: Boolean) {
        // commit: 바로 디스크에 써서, 직후에 꺼져도 잠금이 남아 있게 해요
        prefs.edit()
            .putLong(KEY_HARD_UNTIL, untilEpochMs)
            .putBoolean(KEY_HARD_SYSTEM, blockSystem)
            .commit()
    }

    /** 시계를 앞으로 돌린 만큼 잠금을 늘려요 */
    fun extendHardLock(byMs: Long) {
        val until = hardLockUntil()
        if (until <= 0L || byMs <= 0L) return
        prefs.edit().putLong(KEY_HARD_UNTIL, until + byMs).commit()
    }

    /** 잠긴 앱을 열었을 때: PIN 물어보기(MODE_PIN) 또는 바로 홈으로 내보내기(MODE_BLOCK) */
    fun lockMode(): String = prefs.getString(KEY_MODE, MODE_PIN) ?: MODE_PIN

    fun setLockMode(mode: String) {
        prefs.edit().putString(KEY_MODE, mode).apply()
    }

    /** 연속으로 틀려서 입력이 막힌 남은 시간(ms). 막혀 있지 않으면 0. */
    fun lockoutRemainingMs(): Long =
        (prefs.getLong(KEY_LOCKOUT_UNTIL, 0L) - System.currentTimeMillis()).coerceAtLeast(0L)

    /** 틀린 시도를 기록하고 남은 기회를 돌려줘요. 0이면 지금부터 잠시 입력이 막혀요. */
    fun registerFailure(): Int {
        val fails = prefs.getInt(KEY_FAILS, 0) + 1
        if (fails >= MAX_ATTEMPTS) {
            prefs.edit()
                .putInt(KEY_FAILS, 0)
                .putLong(KEY_LOCKOUT_UNTIL, System.currentTimeMillis() + LOCKOUT_MS)
                .apply()
            return 0
        }
        prefs.edit().putInt(KEY_FAILS, fails).apply()
        return MAX_ATTEMPTS - fails
    }

    fun clearFailures() {
        prefs.edit().putInt(KEY_FAILS, 0).putLong(KEY_LOCKOUT_UNTIL, 0L).apply()
    }

    private fun hash(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun decode(text: String): ByteArray = Base64.decode(text, Base64.NO_WRAP)

    companion object {
        const val PIN_LENGTH = 4
        const val MAX_ATTEMPTS = 5
        const val LOCKOUT_MS = 30_000L
        private const val ITERATIONS = 20_000

        private const val KEY_SALT = "pin_salt"
        private const val KEY_HASH = "pin_hash"
        private const val KEY_LOCKED = "locked_packages"
        private const val KEY_FAILS = "failed_attempts"
        private const val KEY_LOCKOUT_UNTIL = "lockout_until"
        private const val KEY_SCHED_ON = "schedule_enabled"
        private const val KEY_SCHED_START = "schedule_start"
        private const val KEY_SCHED_END = "schedule_end"
        private const val KEY_SCHED_DAYS = "schedule_days"
        private const val KEY_SCHED_WINDOWS = "schedule_windows"
        private const val KEY_MODE = "lock_mode"
        private const val KEY_HARD_UNTIL = "hard_lock_until"
        private const val KEY_HARD_SYSTEM = "hard_lock_block_system"

        const val MODE_PIN = "pin"
        const val MODE_BLOCK = "block"
    }
}
