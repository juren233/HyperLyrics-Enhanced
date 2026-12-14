/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import com.juren233.hyperlyricsenhanced.common.RootConstants
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class StandbyClockPolicyTest {

    private val shanghaiTz: TimeZone = TimeZone.getTimeZone("Asia/Shanghai")

    private fun millisAt(
        year: Int,
        month: Int,
        day: Int,
        hour: Int = 23,
        minute: Int = 54,
        second: Int = 8,
    ): Long = Calendar.getInstance(shanghaiTz, Locale.CHINA).apply {
        set(year, month - 1, day, hour, minute, second)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Test
    fun `clock mode sanitization and off mode hide display`() {
        assertEquals(RootConstants.STANDBY_CLOCK_MODE_SYSTEM, StandbyClockPolicy.sanitizeClockMode(-1))
        assertEquals(RootConstants.STANDBY_CLOCK_MODE_SYSTEM, StandbyClockPolicy.sanitizeClockMode(99))
        assertEquals(RootConstants.STANDBY_CLOCK_MODE_OFF, StandbyClockPolicy.sanitizeClockMode(0))
        assertEquals(RootConstants.STANDBY_CLOCK_MODE_12H, StandbyClockPolicy.sanitizeClockMode(2))
        assertEquals(RootConstants.STANDBY_CLOCK_MODE_24H, StandbyClockPolicy.sanitizeClockMode(3))
        assertFalse(StandbyClockPolicy.isClockEnabled(RootConstants.STANDBY_CLOCK_MODE_OFF))
        assertTrue(StandbyClockPolicy.isClockEnabled(RootConstants.STANDBY_CLOCK_MODE_SYSTEM))

        val hidden = StandbyClockPolicy.formatClockDisplay(
            timeMillis = millisAt(2026, 12, 14, 23, 54, 8),
            clockMode = RootConstants.STANDBY_CLOCK_MODE_OFF,
            showSeconds = true,
            extraFlags = RootConstants.STANDBY_CLOCK_EXTRA_MONTH_DAY or RootConstants.STANDBY_CLOCK_EXTRA_LUNAR,
            is24HourFormat = true,
            locale = Locale.SIMPLIFIED_CHINESE,
            timeZone = shanghaiTz,
        )
        assertFalse(hidden.visible)
        assertEquals("", hidden.time.fullText)
        assertEquals("", hidden.extraText)
    }

    @Test
    fun `system, 12h, and 24h formats handle midnight, morning, noon, evening, and seconds`() {
        val midnight = millisAt(2026, 12, 14, 0, 5, 7)
        val morning = millisAt(2026, 12, 14, 9, 5, 7)
        val noon = millisAt(2026, 12, 14, 12, 5, 7)
        val evening = millisAt(2026, 12, 14, 23, 54, 8)

        // SYSTEM follows is24HourFormat
        assertEquals(
            "09:05",
            StandbyClockPolicy.formatClockDisplay(
                timeMillis = morning,
                clockMode = RootConstants.STANDBY_CLOCK_MODE_SYSTEM,
                showSeconds = false,
                extraFlags = 0,
                is24HourFormat = true,
                locale = Locale.SIMPLIFIED_CHINESE,
                timeZone = shanghaiTz,
            ).time.fullText,
        )
        assertEquals(
            "上午 9:05",
            StandbyClockPolicy.formatClockDisplay(
                timeMillis = morning,
                clockMode = RootConstants.STANDBY_CLOCK_MODE_SYSTEM,
                showSeconds = false,
                extraFlags = 0,
                is24HourFormat = false,
                locale = Locale.SIMPLIFIED_CHINESE,
                timeZone = shanghaiTz,
            ).time.fullText,
        )

        // 24H with and without seconds
        assertEquals(
            "00:05",
            StandbyClockPolicy.formatClockDisplay(
                timeMillis = midnight,
                clockMode = RootConstants.STANDBY_CLOCK_MODE_24H,
                showSeconds = false,
                extraFlags = 0,
                is24HourFormat = false,
                locale = Locale.SIMPLIFIED_CHINESE,
                timeZone = shanghaiTz,
            ).time.fullText,
        )
        assertEquals(
            "23:54:08",
            StandbyClockPolicy.formatClockDisplay(
                timeMillis = evening,
                clockMode = RootConstants.STANDBY_CLOCK_MODE_24H,
                showSeconds = true,
                extraFlags = 0,
                is24HourFormat = false,
                locale = Locale.SIMPLIFIED_CHINESE,
                timeZone = shanghaiTz,
            ).time.fullText,
        )

        // 12H Chinese always includes 上午 / 下午 and splits amPmText from digitsText
        val zhMidnight = StandbyClockPolicy.formatClockDisplay(
            timeMillis = midnight,
            clockMode = RootConstants.STANDBY_CLOCK_MODE_12H,
            showSeconds = false,
            extraFlags = 0,
            is24HourFormat = true,
            locale = Locale.SIMPLIFIED_CHINESE,
            timeZone = shanghaiTz,
        ).time
        assertEquals("上午", zhMidnight.amPmText)
        assertEquals("12:05", zhMidnight.digitsText)
        assertEquals("上午 12:05", zhMidnight.fullText)

        assertEquals(
            "上午 9:05",
            StandbyClockPolicy.formatClockDisplay(
                timeMillis = morning,
                clockMode = RootConstants.STANDBY_CLOCK_MODE_12H,
                showSeconds = false,
                extraFlags = 0,
                is24HourFormat = true,
                locale = Locale.SIMPLIFIED_CHINESE,
                timeZone = shanghaiTz,
            ).time.fullText,
        )
        assertEquals(
            "下午 12:05",
            StandbyClockPolicy.formatClockDisplay(
                timeMillis = noon,
                clockMode = RootConstants.STANDBY_CLOCK_MODE_12H,
                showSeconds = false,
                extraFlags = 0,
                is24HourFormat = true,
                locale = Locale.SIMPLIFIED_CHINESE,
                timeZone = shanghaiTz,
            ).time.fullText,
        )
        assertEquals(
            "下午 11:54:08",
            StandbyClockPolicy.formatClockDisplay(
                timeMillis = evening,
                clockMode = RootConstants.STANDBY_CLOCK_MODE_12H,
                showSeconds = true,
                extraFlags = 0,
                is24HourFormat = true,
                locale = Locale.SIMPLIFIED_CHINESE,
                timeZone = shanghaiTz,
            ).time.fullText,
        )

        // 12H English places AM / PM after digits
        val enEvening = StandbyClockPolicy.formatClockDisplay(
            timeMillis = evening,
            clockMode = RootConstants.STANDBY_CLOCK_MODE_12H,
            showSeconds = true,
            extraFlags = 0,
            is24HourFormat = true,
            locale = Locale.ENGLISH,
            timeZone = shanghaiTz,
        ).time
        assertEquals("PM", enEvening.amPmText)
        assertEquals("11:54:08", enEvening.digitsText)
        assertFalse(enEvening.amPmBeforeDigits)
        assertEquals("11:54:08 PM", enEvening.fullText)
    }

    @Test
    fun `extra flags sanitize unknown bits and enforce date vs month-day mutual exclusion`() {
        val date = RootConstants.STANDBY_CLOCK_EXTRA_DATE
        val monthDay = RootConstants.STANDBY_CLOCK_EXTRA_MONTH_DAY
        val lunar = RootConstants.STANDBY_CLOCK_EXTRA_LUNAR
        val weekday = RootConstants.STANDBY_CLOCK_EXTRA_WEEKDAY

        assertEquals(0, StandbyClockPolicy.sanitizeExtraFlags(1 shl 20))
        assertEquals(monthDay or lunar, StandbyClockPolicy.sanitizeExtraFlags(date or monthDay or lunar or (1 shl 15)))

        var flags = 0
        flags = StandbyClockPolicy.toggleExtraFlag(flags, date)
        assertEquals(date, flags)
        flags = StandbyClockPolicy.toggleExtraFlag(flags, lunar)
        assertEquals(date or lunar, flags)
        flags = StandbyClockPolicy.toggleExtraFlag(flags, monthDay)
        assertEquals(monthDay or lunar, flags)
        flags = StandbyClockPolicy.toggleExtraFlag(flags, date)
        assertEquals(date or lunar, flags)
        flags = StandbyClockPolicy.toggleExtraFlag(flags, weekday)
        assertEquals(date or lunar or weekday, flags)
        flags = StandbyClockPolicy.toggleExtraFlag(flags, lunar)
        assertEquals(date or weekday, flags)
        flags = StandbyClockPolicy.toggleExtraFlag(flags, date)
        flags = StandbyClockPolicy.toggleExtraFlag(flags, weekday)
        assertEquals(0, flags)
    }

    @Test
    fun `lunar format shows only month and day including chu, shi, nian, sanshi, and leap month`() {
        assertEquals("冬月初六", StandbyClockPolicy.formatLunarMonthDay(millisAt(2026, 12, 14), shanghaiTz))
        assertEquals("正月初一", StandbyClockPolicy.formatLunarMonthDay(millisAt(2026, 2, 17), shanghaiTz))
        assertEquals("正月初十", StandbyClockPolicy.formatLunarMonthDay(millisAt(2026, 2, 26), shanghaiTz))
        assertEquals("正月二十", StandbyClockPolicy.formatLunarMonthDay(millisAt(2026, 3, 8), shanghaiTz))
        assertEquals("正月廿五", StandbyClockPolicy.formatLunarMonthDay(millisAt(2026, 3, 13), shanghaiTz))
        assertEquals("九月三十", StandbyClockPolicy.formatLunarMonthDay(millisAt(2025, 11, 19), shanghaiTz))
        assertEquals("闰六月初一", StandbyClockPolicy.formatLunarMonthDay(millisAt(2025, 7, 25), shanghaiTz))
        val sample = StandbyClockPolicy.formatLunarMonthDay(millisAt(2026, 12, 14), shanghaiTz)
        assertFalse(sample.contains("年"))
    }

    @Test
    fun `weekday uses short zh form across all seven days and never long form`() {
        val expectedZh = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
        val expectedEn = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        for (offset in 0..6) {
            val millis = millisAt(2026, 12, 14 + offset)
            val zh = StandbyClockPolicy.formatClockDisplay(
                timeMillis = millis,
                clockMode = RootConstants.STANDBY_CLOCK_MODE_24H,
                showSeconds = false,
                extraFlags = RootConstants.STANDBY_CLOCK_EXTRA_WEEKDAY,
                is24HourFormat = true,
                locale = Locale.SIMPLIFIED_CHINESE,
                timeZone = shanghaiTz,
            ).extraText
            assertEquals(expectedZh[offset], zh)
            assertFalse(zh.contains("星期"))

            val en = StandbyClockPolicy.formatClockDisplay(
                timeMillis = millis,
                clockMode = RootConstants.STANDBY_CLOCK_MODE_24H,
                showSeconds = false,
                extraFlags = RootConstants.STANDBY_CLOCK_EXTRA_WEEKDAY,
                is24HourFormat = true,
                locale = Locale.ENGLISH,
                timeZone = shanghaiTz,
            ).extraText
            assertEquals(expectedEn[offset], en)
        }
    }

    @Test
    fun `all twelve extra display combinations format in date weekday lunar order with single space`() {
        val sampleMillis = millisAt(2026, 12, 15, 23, 54, 0)
        val date = RootConstants.STANDBY_CLOCK_EXTRA_DATE
        val monthDay = RootConstants.STANDBY_CLOCK_EXTRA_MONTH_DAY
        val lunar = RootConstants.STANDBY_CLOCK_EXTRA_LUNAR
        val weekday = RootConstants.STANDBY_CLOCK_EXTRA_WEEKDAY

        fun extraFor(flags: Int, locale: Locale = Locale.SIMPLIFIED_CHINESE): String =
            StandbyClockPolicy.formatClockDisplay(
                timeMillis = sampleMillis,
                clockMode = RootConstants.STANDBY_CLOCK_MODE_24H,
                showSeconds = false,
                extraFlags = flags,
                is24HourFormat = true,
                locale = locale,
                timeZone = shanghaiTz,
            ).extraText

        // 0 项
        assertEquals("", extraFor(0))
        // 4 种单项
        assertEquals("15日", extraFor(date))
        assertEquals("12月15日", extraFor(monthDay))
        assertEquals("周二", extraFor(weekday))
        assertEquals("冬月初七", extraFor(lunar))
        // 7 种 2+ 项（顺序：日期/月日 → 星期 → 农历，单空格拼接）
        assertEquals("15日 周二", extraFor(date or weekday))
        assertEquals("12月15日 周二", extraFor(monthDay or weekday))
        assertEquals("15日 冬月初七", extraFor(date or lunar))
        assertEquals("12月15日 冬月初七", extraFor(monthDay or lunar))
        assertEquals("周二 冬月初七", extraFor(weekday or lunar))
        assertEquals("15日 周二 冬月初七", extraFor(date or weekday or lunar))
        assertEquals("12月15日 周二 冬月初七", extraFor(monthDay or weekday or lunar))

        // 英文校验
        assertEquals(
            "Dec 15 Tue 冬月初七",
            extraFor(monthDay or weekday or lunar, Locale.ENGLISH),
        )
    }

    @Test
    fun `delay until next tick aligns to second or minute boundary`() {
        assertEquals(266L, StandbyClockPolicy.delayUntilNextTickMillis(12_750L, showSeconds = true))
        assertEquals(1016L, StandbyClockPolicy.delayUntilNextTickMillis(12_000L, showSeconds = true))
        assertEquals(48_050L, StandbyClockPolicy.delayUntilNextTickMillis(12_000L, showSeconds = false))
        assertEquals(60_050L, StandbyClockPolicy.delayUntilNextTickMillis(60_000L, showSeconds = false))
    }
}
