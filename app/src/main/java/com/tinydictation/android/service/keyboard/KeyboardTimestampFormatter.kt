package com.tinydictation.android.service.keyboard

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object KeyboardTimestampFormatter {

    private const val TIME_PATTERN = "h:mm a"
    private const val SAME_YEAR_PATTERN = "M/d h:mm a"
    private const val OTHER_YEAR_PATTERN = "M/d/yy"
    private const val YESTERDAY_PREFIX = "Yest "

    fun format(
        timestampMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault()
    ): String {
        val thenZoned = Instant.ofEpochMilli(timestampMillis).atZone(zoneId)
        val nowDate = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        val thenDate = thenZoned.toLocalDate()

        return when {
            thenDate == nowDate -> DateTimeFormatter.ofPattern(TIME_PATTERN, locale).format(thenZoned)
            thenDate == nowDate.minusDays(1) ->
                YESTERDAY_PREFIX + DateTimeFormatter.ofPattern(TIME_PATTERN, locale).format(thenZoned)
            thenDate.year == nowDate.year ->
                DateTimeFormatter.ofPattern(SAME_YEAR_PATTERN, locale).format(thenZoned)
            else -> DateTimeFormatter.ofPattern(OTHER_YEAR_PATTERN, locale).format(thenZoned)
        }
    }
}
