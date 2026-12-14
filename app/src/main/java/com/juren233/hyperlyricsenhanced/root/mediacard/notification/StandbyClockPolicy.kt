/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.icu.util.ChineseCalendar
import android.icu.util.TimeZone as IcuTimeZone
import com.juren233.hyperlyricsenhanced.common.RootConstants
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** Standby 右上角时间的格式化结果；将上午/下午或 AM/PM 拆出以便调整字号比例。 */
internal data class StandbyClockTimeText(
    val digitsText: String,
    val amPmText: String = "",
    val amPmBeforeDigits: Boolean = true,
) {
    val fullText: String
        get() = when {
            digitsText.isEmpty() -> ""
            amPmText.isEmpty() -> digitsText
            amPmBeforeDigits -> "$amPmText $digitsText"
            else -> "$digitsText $amPmText"
        }
}

/** Standby 时钟与额外信息的统一输出快照，运行时与设置页预览共享。 */
internal data class StandbyClockDisplay(
    val visible: Boolean,
    val time: StandbyClockTimeText,
    val extraText: String = "",
) {
    companion object {
        val HIDDEN = StandbyClockDisplay(
            visible = false,
            time = StandbyClockTimeText(digitsText = ""),
            extraText = "",
        )
    }
}

/**
 * 全屏 Standby 右上角时钟、农历/日期/星期格式化与配置清洗的单一来源策略。
 */
internal object StandbyClockPolicy {

    const val ALL_EXTRA_FLAGS: Int =
        RootConstants.STANDBY_CLOCK_EXTRA_DATE or
            RootConstants.STANDBY_CLOCK_EXTRA_MONTH_DAY or
            RootConstants.STANDBY_CLOCK_EXTRA_LUNAR or
            RootConstants.STANDBY_CLOCK_EXTRA_WEEKDAY

    private val LUNAR_MONTHS = arrayOf(
        "正月", "二月", "三月", "四月", "五月", "六月",
        "七月", "八月", "九月", "十月", "冬月", "腊月",
    )

    private val CHINESE_WEEKDAYS = arrayOf(
        "周日", "周一", "周二", "周三", "周四", "周五", "周六",
    )

    private val ENGLISH_WEEKDAYS = arrayOf(
        "Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat",
    )

    private val ENGLISH_MONTHS = arrayOf(
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
    )

    fun sanitizeClockMode(value: Int): Int = when (value) {
        RootConstants.STANDBY_CLOCK_MODE_OFF,
        RootConstants.STANDBY_CLOCK_MODE_SYSTEM,
        RootConstants.STANDBY_CLOCK_MODE_12H,
        RootConstants.STANDBY_CLOCK_MODE_24H -> value
        else -> RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_MODE
    }

    fun isClockEnabled(mode: Int): Boolean =
        sanitizeClockMode(mode) != RootConstants.STANDBY_CLOCK_MODE_OFF

    fun sanitizeExtraFlags(flags: Int): Int {
        val masked = flags and ALL_EXTRA_FLAGS
        return if (
            (masked and RootConstants.STANDBY_CLOCK_EXTRA_DATE) != 0 &&
            (masked and RootConstants.STANDBY_CLOCK_EXTRA_MONTH_DAY) != 0
        ) {
            // 日期与月日互斥，同时出现时保留月日。
            masked and RootConstants.STANDBY_CLOCK_EXTRA_DATE.inv()
        } else {
            masked
        }
    }

    fun toggleExtraFlag(currentFlags: Int, flag: Int): Int {
        val safeCurrent = sanitizeExtraFlags(currentFlags)
        val validFlag = flag and ALL_EXTRA_FLAGS
        if (validFlag == 0) return safeCurrent
        if ((safeCurrent and validFlag) != 0) {
            return sanitizeExtraFlags(safeCurrent and validFlag.inv())
        }
        val toggled = when (validFlag) {
            RootConstants.STANDBY_CLOCK_EXTRA_DATE ->
                (safeCurrent and RootConstants.STANDBY_CLOCK_EXTRA_MONTH_DAY.inv()) or validFlag
            RootConstants.STANDBY_CLOCK_EXTRA_MONTH_DAY ->
                (safeCurrent and RootConstants.STANDBY_CLOCK_EXTRA_DATE.inv()) or validFlag
            else -> safeCurrent or validFlag
        }
        return sanitizeExtraFlags(toggled)
    }

    fun delayUntilNextTickMillis(nowMillis: Long, showSeconds: Boolean): Long {
        return if (showSeconds) {
            val mod = ((nowMillis % 1000L) + 1000L) % 1000L
            (1000L - mod + 16L).coerceAtLeast(16L)
        } else {
            val mod = ((nowMillis % 60_000L) + 60_000L) % 60_000L
            (60_000L - mod + 50L).coerceAtLeast(50L)
        }
    }

    fun formatClockDisplay(
        timeMillis: Long,
        clockMode: Int,
        showSeconds: Boolean,
        extraFlags: Int,
        is24HourFormat: Boolean,
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getDefault(),
    ): StandbyClockDisplay {
        val mode = sanitizeClockMode(clockMode)
        if (mode == RootConstants.STANDBY_CLOCK_MODE_OFF) {
            return StandbyClockDisplay.HIDDEN
        }
        val use24Hour = when (mode) {
            RootConstants.STANDBY_CLOCK_MODE_24H -> true
            RootConstants.STANDBY_CLOCK_MODE_12H -> false
            else -> is24HourFormat
        }
        val cal = Calendar.getInstance(timeZone, locale).apply {
            this.timeInMillis = timeMillis
        }
        val time = formatTime(
            cal = cal,
            use24Hour = use24Hour,
            showSeconds = showSeconds,
            locale = locale,
        )
        val extraText = formatExtra(
            cal = cal,
            timeMillis = timeMillis,
            extraFlags = extraFlags,
            locale = locale,
            timeZone = timeZone,
        )
        return StandbyClockDisplay(
            visible = true,
            time = time,
            extraText = extraText,
        )
    }

    internal fun formatTime(
        cal: Calendar,
        use24Hour: Boolean,
        showSeconds: Boolean,
        locale: Locale,
    ): StandbyClockTimeText {
        val hour24 = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        val second = cal.get(Calendar.SECOND)
        if (use24Hour) {
            val digits = if (showSeconds) {
                "%02d:%02d:%02d".format(Locale.US, hour24, minute, second)
            } else {
                "%02d:%02d".format(Locale.US, hour24, minute)
            }
            return StandbyClockTimeText(digitsText = digits)
        }
        val isPm = hour24 >= 12
        val hour12 = (hour24 % 12).let { if (it == 0) 12 else it }
        val digits = if (showSeconds) {
            "%d:%02d:%02d".format(Locale.US, hour12, minute, second)
        } else {
            "%d:%02d".format(Locale.US, hour12, minute)
        }
        return if (isChineseLocale(locale)) {
            StandbyClockTimeText(
                digitsText = digits,
                amPmText = if (isPm) "下午" else "上午",
                amPmBeforeDigits = true,
            )
        } else {
            StandbyClockTimeText(
                digitsText = digits,
                amPmText = if (isPm) "PM" else "AM",
                amPmBeforeDigits = false,
            )
        }
    }

    /** 按「日期/月日 → 星期 → 农历」固定顺序单行拼接，项间以单个空格隔开。 */
    internal fun formatExtra(
        cal: Calendar,
        timeMillis: Long,
        extraFlags: Int,
        locale: Locale,
        timeZone: TimeZone,
    ): String {
        val safeFlags = sanitizeExtraFlags(extraFlags)
        if (safeFlags == 0) return ""
        val hasDate = (safeFlags and RootConstants.STANDBY_CLOCK_EXTRA_DATE) != 0
        val hasMonthDay = (safeFlags and RootConstants.STANDBY_CLOCK_EXTRA_MONTH_DAY) != 0
        val hasWeekday = (safeFlags and RootConstants.STANDBY_CLOCK_EXTRA_WEEKDAY) != 0
        val hasLunar = (safeFlags and RootConstants.STANDBY_CLOCK_EXTRA_LUNAR) != 0

        val datePart = when {
            hasMonthDay -> formatMonthDay(cal, locale)
            hasDate -> formatDate(cal, locale)
            else -> null
        }
        val weekdayPart = if (hasWeekday) formatWeekday(cal, locale) else null
        val lunarPart = if (hasLunar) formatLunarMonthDay(timeMillis, timeZone) else null

        return listOfNotNull(datePart, weekdayPart, lunarPart).joinToString(" ")
    }

    internal fun formatDate(cal: Calendar, locale: Locale): String {
        val day = cal.get(Calendar.DAY_OF_MONTH)
        return if (isChineseLocale(locale)) "${day}日" else day.toString()
    }

    internal fun formatMonthDay(cal: Calendar, locale: Locale): String {
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        return if (isChineseLocale(locale)) {
            "${month}月${day}日"
        } else {
            val monthName = ENGLISH_MONTHS.getOrElse(month - 1) { month.toString() }
            "$monthName $day"
        }
    }

    internal fun formatLunarMonthDay(
        timeMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        val lunar = ChineseCalendar(IcuTimeZone.getTimeZone(timeZone.id)).apply {
            this.timeInMillis = timeMillis
        }
        val isLeap = lunar.get(ChineseCalendar.IS_LEAP_MONTH) == 1
        val monthIndex = lunar.get(ChineseCalendar.MONTH).coerceIn(0, LUNAR_MONTHS.lastIndex)
        val day = lunar.get(ChineseCalendar.DAY_OF_MONTH).coerceIn(1, 30)
        val monthStr = if (isLeap) "闰${LUNAR_MONTHS[monthIndex]}" else LUNAR_MONTHS[monthIndex]
        val dayStr = formatLunarDay(day)
        return "$monthStr$dayStr"
    }

    internal fun formatLunarDay(day: Int): String = when (day) {
        in 1..9 -> "初${chineseDigit(day)}"
        10 -> "初十"
        in 11..19 -> "十${chineseDigit(day - 10)}"
        20 -> "二十"
        in 21..29 -> "廿${chineseDigit(day - 20)}"
        30 -> "三十"
        else -> day.toString()
    }

    private fun chineseDigit(value: Int): String = when (value) {
        1 -> "一"
        2 -> "二"
        3 -> "三"
        4 -> "四"
        5 -> "五"
        6 -> "六"
        7 -> "七"
        8 -> "八"
        9 -> "九"
        else -> value.toString()
    }

    internal fun formatWeekday(cal: Calendar, locale: Locale): String {
        val index = (cal.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY).coerceIn(0, 6)
        return if (isChineseLocale(locale)) CHINESE_WEEKDAYS[index] else ENGLISH_WEEKDAYS[index]
    }

    fun resolveLocale(configured: Locale?): Locale = configured ?: Locale.getDefault()

    fun isChineseLocale(locale: Locale): Boolean =
        locale.language.equals("zh", ignoreCase = true)
}
