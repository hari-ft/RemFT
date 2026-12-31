package com.ftapps.remft.domain.repeat

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.MonthDay

data class RepeatSeason(val from: MonthDay, val to: MonthDay) {
    val crossesNewYear: Boolean get() = to < from

    fun startIn(year: Int): LocalDate = from.atYear(year)

    fun endOfSeasonStartedIn(year: Int): LocalDate = to.atYear(if (crossesNewYear) year + 1 else year)

    fun startYearOf(day: LocalDate): Int? = listOf(day.year, day.year - 1)
        .firstOrNull { day >= startIn(it) && day <= endOfSeasonStartedIn(it) }

    fun onOrAfter(day: LocalDate): LocalDate =
        if (startYearOf(day) != null) day else listOf(day.year, day.year + 1).map(::startIn).first { it > day }

    fun toJson(): JsonObject = buildJsonObject {
        put("from", key(from))
        put("to", key(to))
    }

    companion object {
        private val pattern = Regex("^(\\d{2})-(\\d{2})$")

        fun fromJson(value: JsonElement?): RepeatSeason? {
            if (value !is JsonObject) return null
            val from = parse(value["from"].stringOrNull()) ?: return null
            val to = parse(value["to"].stringOrNull()) ?: return null
            return RepeatSeason(from, to)
        }

        private fun key(day: MonthDay): String =
            "${day.monthValue.toString().padStart(2, '0')}-${day.dayOfMonth.toString().padStart(2, '0')}"

        private fun parse(text: String?): MonthDay? {
            val match = pattern.matchEntire(text ?: return null) ?: return null
            return runCatching { MonthDay.of(match.groupValues[1].toInt(), match.groupValues[2].toInt()) }.getOrNull()
        }
    }
}
