package com.amuguna.applock

import java.util.Calendar

/**
 * 잠금이 작동하는 시간대. enabled가 false면 언제나 잠겨요.
 *
 * - startMinute, endMinute: 하루 중 분(0..1439). 끝이 시작보다 이르면 다음 날까지 이어져요 (예: 22:00 ~ 07:00).
 *   시작과 끝이 같으면 고른 요일 하루 종일 잠겨요.
 * - days: 요일 비트 (월=bit0 … 일=bit6). 밤을 넘기는 시간대는 "시작한 요일" 기준이에요.
 */
data class LockSchedule(
    val enabled: Boolean,
    val startMinute: Int,
    val endMinute: Int,
    val days: Int,
) {
    fun isDayOn(dayIndex: Int): Boolean = (days and (1 shl Math.floorMod(dayIndex, 7))) != 0

    /** dayIndex: 월=0 … 일=6, minute: 0..1439 */
    fun isActive(dayIndex: Int, minute: Int): Boolean {
        if (!enabled) return true
        return when {
            startMinute == endMinute -> isDayOn(dayIndex)
            startMinute < endMinute -> isDayOn(dayIndex) && minute >= startMinute && minute < endMinute
            else -> (minute >= startMinute && isDayOn(dayIndex)) ||
                (minute < endMinute && isDayOn(dayIndex - 1))
        }
    }

    fun isActiveAt(cal: Calendar): Boolean =
        isActive(dayIndexOf(cal), cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE))

    fun isActiveNow(): Boolean = isActiveAt(Calendar.getInstance())

    /** 예: "매일 22:00 ~ 다음 날 07:00", "평일 09:00 ~ 18:00", "주말 하루 종일" */
    fun describe(): String {
        if (!enabled) return "항상"
        val time = when {
            startMinute == endMinute -> "하루 종일"
            startMinute < endMinute -> "${formatTime(startMinute)} ~ ${formatTime(endMinute)}"
            else -> "${formatTime(startMinute)} ~ 다음 날 ${formatTime(endMinute)}"
        }
        return "${describeDays()} $time"
    }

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
        val DEFAULT = LockSchedule(enabled = false, startMinute = 22 * 60, endMinute = 7 * 60, days = ALL_DAYS)

        /** Calendar 요일(일=1 … 토=7)을 월=0 … 일=6 으로 바꿔요 */
        fun dayIndexOf(cal: Calendar): Int = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7

        fun formatTime(minute: Int): String = "%02d:%02d".format(minute / 60, minute % 60)
    }
}
