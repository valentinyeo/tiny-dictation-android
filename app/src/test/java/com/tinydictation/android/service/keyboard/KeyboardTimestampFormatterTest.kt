package com.tinydictation.android.service.keyboard

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale

@DisplayName("KeyboardTimestampFormatter")
class KeyboardTimestampFormatterTest {

    companion object {
        private val ZONE = ZoneOffset.UTC
        private val LOCALE = Locale.US
        private const val YEAR_2025 = 2025
        private const val YEAR_2024 = 2024
        private const val YEAR_2026 = 2026
        private const val MONTH_JAN = 1
        private const val MONTH_FEB = 2
        private const val MONTH_MAR = 3
        private const val MONTH_DEC = 12
        private const val DAY_1 = 1
        private const val DAY_10 = 10
        private const val DAY_14 = 14
        private const val DAY_15 = 15
        private const val DAY_28 = 28
        private const val DAY_29 = 29
        private const val DAY_31 = 31
        private const val HOUR_9 = 9
        private const val HOUR_14 = 14
        private const val HOUR_21 = 21
        private const val MINUTE_5 = 5
        private const val MINUTE_30 = 30
        private const val MINUTE_45 = 45
    }

    private fun epochMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        return ZonedDateTime.of(year, month, day, hour, minute, 0, 0, ZONE).toInstant().toEpochMilli()
    }

    @Test
    @DisplayName("formats timestamps from today as time only")
    fun formatsTodayAsTimeOnly() {
        val now = epochMillis(YEAR_2025, MONTH_MAR, DAY_15, HOUR_14, MINUTE_30)
        val then = epochMillis(YEAR_2025, MONTH_MAR, DAY_15, HOUR_9, MINUTE_5)

        val formatted = KeyboardTimestampFormatter.format(then, now, ZONE, LOCALE)

        assertThat(formatted).isEqualTo("9:05 AM")
    }

    @Test
    @DisplayName("formats yesterday within same month with Yest prefix")
    fun formatsYesterdayWithinMonth() {
        val now = epochMillis(YEAR_2025, MONTH_MAR, DAY_15, HOUR_14, MINUTE_30)
        val then = epochMillis(YEAR_2025, MONTH_MAR, DAY_14, HOUR_21, MINUTE_45)

        val formatted = KeyboardTimestampFormatter.format(then, now, ZONE, LOCALE)

        assertThat(formatted).isEqualTo("Yest 9:45 PM")
    }

    @Test
    @DisplayName("formats yesterday across non-leap month boundary Mar 1 to Feb 28")
    fun formatsYesterdayAcrossMonthBoundary() {
        val now = epochMillis(YEAR_2025, MONTH_MAR, DAY_1, HOUR_9, MINUTE_5)
        val then = epochMillis(YEAR_2025, MONTH_FEB, DAY_28, HOUR_21, MINUTE_30)

        val formatted = KeyboardTimestampFormatter.format(then, now, ZONE, LOCALE)

        assertThat(formatted).isEqualTo("Yest 9:30 PM")
    }

    @Test
    @DisplayName("formats yesterday across leap-year month boundary Mar 1 to Feb 29")
    fun formatsYesterdayAcrossLeapMonthBoundary() {
        val now = epochMillis(YEAR_2024, MONTH_MAR, DAY_1, HOUR_9, MINUTE_5)
        val then = epochMillis(YEAR_2024, MONTH_FEB, DAY_29, HOUR_14, MINUTE_45)

        val formatted = KeyboardTimestampFormatter.format(then, now, ZONE, LOCALE)

        assertThat(formatted).isEqualTo("Yest 2:45 PM")
    }

    @Test
    @DisplayName("formats yesterday across year boundary Jan 1 to Dec 31")
    fun formatsYesterdayAcrossYearBoundary() {
        val now = epochMillis(YEAR_2026, MONTH_JAN, DAY_1, HOUR_9, MINUTE_5)
        val then = epochMillis(YEAR_2025, MONTH_DEC, DAY_31, HOUR_21, MINUTE_45)

        val formatted = KeyboardTimestampFormatter.format(then, now, ZONE, LOCALE)

        assertThat(formatted).isEqualTo("Yest 9:45 PM")
    }

    @Test
    @DisplayName("formats older dates in same year with month, day, and time")
    fun formatsOlderSameYearDate() {
        val now = epochMillis(YEAR_2025, MONTH_MAR, DAY_15, HOUR_14, MINUTE_30)
        val then = epochMillis(YEAR_2025, MONTH_MAR, DAY_10, HOUR_14, MINUTE_5)

        val formatted = KeyboardTimestampFormatter.format(then, now, ZONE, LOCALE)

        assertThat(formatted).isEqualTo("3/10 2:05 PM")
    }

    @Test
    @DisplayName("formats dates from prior years as short numeric date")
    fun formatsPriorYearDate() {
        val now = epochMillis(YEAR_2025, MONTH_MAR, DAY_15, HOUR_14, MINUTE_30)
        val then = epochMillis(YEAR_2024, MONTH_DEC, DAY_31, HOUR_21, MINUTE_45)

        val formatted = KeyboardTimestampFormatter.format(then, now, ZONE, LOCALE)

        assertThat(formatted).isEqualTo("12/31/24")
    }
}
