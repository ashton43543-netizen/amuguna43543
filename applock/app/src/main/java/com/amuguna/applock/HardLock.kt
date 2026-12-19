package com.amuguna.applock

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 기한 잠금(집중 모드): 정한 날짜·시각까지는 PIN으로도 풀 수 없어요.
 * 잠긴 앱은 바로 홈으로 내보내고, 원하면 설정·앱 삭제·스토어 화면도 같이 막아요.
 */
object HardLock {

    /**
     * 기한 잠금 중 같이 막는 시스템 화면.
     * 접근성 권한을 끄거나(설정), 이 앱을 지우거나(앱 삭제 화면), 다시 깔아서 푸는 걸(스토어) 막으려고요.
     */
    val SYSTEM_PACKAGES = setOf(
        "com.android.settings",
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
        "com.android.vending",
        "com.sec.android.app.samsungapps",
        "com.samsung.android.lool", // 갤럭시 디바이스 케어 (앱 강제 종료 가능)
    )

    /** 시계를 이만큼 넘게 앞으로 돌리면 그만큼 잠금 시간을 늘려요 (자동 시간 맞춤의 작은 보정은 무시) */
    const val CLOCK_JUMP_TOLERANCE_MS = 5 * 60_000L

    /** 예: "12월 22일 (화) 오후 3:00" */
    fun formatEnd(epochMs: Long, locale: Locale = Locale.KOREAN): String =
        SimpleDateFormat("M월 d일 (E) a h:mm", locale).format(Date(epochMs))

    /** 예: "2일 3시간 12분", "45분", "1분 미만" */
    fun describeRemaining(ms: Long): String {
        if (ms <= 0L) return "0분"
        val totalMinutes = ms / 60_000L
        if (totalMinutes == 0L) return "1분 미만"
        val days = totalMinutes / (24 * 60)
        val hours = (totalMinutes % (24 * 60)) / 60
        val minutes = totalMinutes % 60
        return buildList {
            if (days > 0) add("${days}일")
            if (hours > 0) add("${hours}시간")
            if (minutes > 0) add("${minutes}분")
        }.joinToString(" ")
    }

    /**
     * 사람이 시계를 앞으로 돌린 만큼(ms). 실제로 흐른 시간(elapsedRealtime)과 시계가 움직인 양을 비교해요.
     * 뒤로 돌렸거나 차이가 작으면 0.
     */
    fun forwardClockJump(anchorWall: Long, anchorElapsed: Long, nowWall: Long, nowElapsed: Long): Long {
        val expectedWall = anchorWall + (nowElapsed - anchorElapsed)
        val jump = nowWall - expectedWall
        return if (jump > CLOCK_JUMP_TOLERANCE_MS) jump else 0L
    }
}
