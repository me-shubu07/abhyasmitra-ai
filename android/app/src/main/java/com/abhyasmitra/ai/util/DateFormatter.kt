package com.abhyasmitra.ai.util

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object DateFormatter {

    private val timeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())
    private val dayFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())
    private val fullFormatter = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.getDefault())

    fun relative(millis: Long, now: Long = System.currentTimeMillis()): String {
        if (millis <= 0) return "Unknown date"
        val zone = ZoneId.systemDefault()
        val date = Instant.ofEpochMilli(millis).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return when (date.toLocalDate()) {
            today -> "Today · ${date.format(timeFormatter)}"
            today.minusDays(1) -> "Yesterday · ${date.format(timeFormatter)}"
            else -> date.format(dayFormatter)
        }
    }

    fun full(millis: Long): String {
        if (millis <= 0) return "Unknown date"
        return Instant.ofEpochMilli(millis)
            .atZone(ZoneId.systemDefault())
            .format(fullFormatter)
    }

    fun todayForFile(): String = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))
}
