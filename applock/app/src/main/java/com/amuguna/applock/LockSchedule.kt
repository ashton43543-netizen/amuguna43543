package com.amuguna.applock

import java.util.Calendar

/**
 * 잠금이 작동하는 시간대 하나.
 *
 * - startMinute, endMinute: 하루 중 분(0..1439). 끝이 시작보다 이르면 다음 날까지 이어져요 (예: 22:00 ~ 07:00).
 *   시작과 끝이 같으면 고른 요일 하루 종일 잠겨요.
 * - days: 요일 비트 (월=bit0 … 일=bit6). 밤을 넘기는 시간대는 "시작한 요일" 기준이에요.
 */
data class TimeWindow(
    val startMinute: Int,
    val endMinute: Int,
    val days: Int,
) {
    val isOvernight: Boolean get() = endMinute < startMinute

    fun isDayOn(dayIndex: Int): Boolean = (days and (1 shl Math.floorMod(dayIndex, 7))) != 0

    /** dayIndex: 월=0 … 일=6, minute: 0..1439 */
    fun isActive(dayIndex: Int, minute: Int): Boolean = when {
        startMinute == endMinute -> isDayOn(dayIndex)
        startMinute < endMinute -> isDayOn(dayIndex) && minute >= startMinute && minute < endMinute
        else -> (minute >= startMinute && isDayOn(dayIndex)) ||
            (minute < endMinute && isDayOn(dayIndex - 1))
    }

    /** 예: "09:00 ~ 18:00", "22:00 ~ 다음 날 07:00", "하루 종일" */
    fun describeTime(): String = when {
        startMinute == endMinute -> "하루 종일"
        isOvernight -> "${formatTime(startMinute)} ~ 다음 날 ${formatTime(endMinute)}"
        else -> "${formatTime(startMinute)} ~ ${formatTime(endMinute)}"
    }

    /** 예: "매일 22:00 ~ 다음 날 07:00", "평일 09:00 ~ 18:00", "주말 하루 종일" */
    fun describe(): String = "${describeDays()} ${describeTime()}"

    fun describeDays(): String = when (days and ALL_DAYS) {
        ALL_DAYS -> "매일"
        WEEKDAYS -> "평일"
        WEEKEND -> "주말"
        0 -> "요일 없음"
        else -> DAY_NAMES.filterIndexed { i, _ -> isDayOn(i) }.joinToString("·")
    }

    companion object {
        const val ALL_DAYS = 0b1111111
        const val WEEKDAYS = 0b0011111
        const val WEEKEND = 0b1100000
        val DAY_NAMES = listOf("월", "화", "수", "목", "금", "토", "일")

        fun formatTime(minute: Int): String = "%02d:%02d".format(minute / 60, minute % 60)
    }
}

/**
 * 잠금 시간 설정 전체. enabled가 false면 언제나 잠겨요.
 * 켜져 있으면 windows 중 하나라도 해당하는 시간에 잠겨요.
 */
data class LockSchedule(
    val enabled: Boolean,
    val windows: List<TimeWindow>,
) {
    fun isActive(dayIndex: Int, minute: Int): Boolean =
        !enabled || windows.any { it.isActive(dayIndex, minute) }

    fun isActiveAt(cal: Calendar): Boolean =
        isActive(dayIndexOf(cal), cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE))

    fun isActiveNow(): Boolean = isActiveAt(Calendar.getInstance())

    /**
     * 지금부터 잠금이 끝날 때까지 남은 분. 지금 잠금 시간이 아니면 0.
     * 시간 설정이 꺼져 있거나(언제나 잠김) 일주일 내내 잠겨 있으면 null.
     */
    fun minutesUntilInactive(dayIndex: Int, minute: Int): Int? {
        if (!enabled) return null
        var d = Math.floorMod(dayIndex, 7)
        var m = minute
        for (elapsed in 0..7 * 1440) {
            if (!isActive(d, m)) return elapsed
            m++
            if (m == 1440) {
                m = 0
                d = (d + 1) % 7
            }
        }
        return null
    }

    /** 예: "18:00까지", "내일 07:00까지", "월요일 00:00까지". 끝을 알 수 없으면 null. */
    fun describeUntil(dayIndex: Int, minute: Int): String? {
        val left = minutesUntilInactive(dayIndex, minute) ?: return null
        if (left == 0) return null
        val total = minute + left
        val time = TimeWindow.formatTime(total % 1440)
        return when (val dayOffset = total / 1440) {
            0 -> "${time}까지"
            1 -> "내일 ${time}까지"
            else -> "${TimeWindow.DAY_NAMES[Math.floorMod(dayIndex + dayOffset, 7)]}요일 ${time}까지"
        }
    }

    fun describeUntilNow(): String? {
        val cal = Calendar.getInstance()
        return describeUntil(dayIndexOf(cal), cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE))
    }

    /** 한 줄 요약. 예: "항상", "평일 09:00 ~ 18:00", "평일 09:00 ~ 18:00 외 2개" */
    fun describe(): String = when {
        !enabled -> "항상"
        windows.isEmpty() -> "정한 시간 없음"
        windows.size == 1 -> windows[0].describe()
        else -> "${windows[0].describe()} 외 ${windows.size - 1}개"
    }

    /**
     * 요일별로 그날 시작하는 잠금 시간. 예: ["월: 09:00 ~ 18:00, 22:00 ~ 다음 날 07:00", …, "일: 안 잠김"]
     */
    fun describeByDay(): List<String> = TimeWindow.DAY_NAMES.mapIndexed { day, name ->
        val today = windows.filter { it.isDayOn(day) }.sortedBy { it.startMinute }
        val text = if (today.isEmpty()) "안 잠김" else today.joinToString(", ") { it.describeTime() }
        "$name: $text"
    }

    companion object {
        val DEFAULT = LockSchedule(enabled = false, windows = emptyList())

        /** 새 시간대를 추가할 때 처음에 채워 둘 값 */
        fun suggestedWindow(existing: List<TimeWindow>): TimeWindow =
            if (existing.isEmpty()) TimeWindow(22 * 60, 7 * 60, TimeWindow.ALL_DAYS)
            else TimeWindow(9 * 60, 18 * 60, TimeWindow.WEEKDAYS)

        /** Calendar 요일(일=1 … 토=7)을 월=0 … 일=6 으로 바꿔요 */
        fun dayIndexOf(cal: Calendar): Int = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7

        /** 저장용 문자열: "시작,끝,요일;시작,끝,요일" */
        fun encodeWindows(windows: List<TimeWindow>): String =
            windows.joinToString(";") { "${it.startMinute},${it.endMinute},${it.days}" }

        fun decodeWindows(text: String?): List<TimeWindow> {
            if (text.isNullOrBlank()) return emptyList()
            return text.split(';').mapNotNull { part ->
                val n = part.split(',').map { it.trim().toIntOrNull() }
                if (n.size != 3 || n.any { it == null }) return@mapNotNull null
                val (start, end, days) = n.map { it!! }
                if (start !in 0..1439 || end !in 0..1439) return@mapNotNull null
                TimeWindow(start, end, days and TimeWindow.ALL_DAYS)
            }
        }
    }
}
