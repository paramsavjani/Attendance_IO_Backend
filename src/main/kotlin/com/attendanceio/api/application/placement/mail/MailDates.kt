package com.attendanceio.api.application.placement.mail

import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** Dates the way the placement cell writes them: "23rd December (Tomorrow)", "21st and 22nd December, 2026". */
object MailDates {
    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private const val DAY = """(\d{1,2})\s*(?:st|nd|rd|th)?"""
    private val DATE = Regex("""(?i)(?:$DAY\s*(?:-|–|to|and|&|,)\s*)?$DAY\s+(?:of\s+)?(${MONTHS.joinToString("|")})[a-z]*\.?,?\s*(20\d\d)?""")

    /** First and last day named in [said], or one day, or nothing. Without a year it is the one nearest to [received]. */
    fun find(said: String, received: LocalDate): List<LocalDate> = DATE.findAll(said).flatMap { m ->
        val (from, day, month, year) = m.destructured
        val mon = MONTHS.indexOf(month.lowercase()) + 1
        listOf(from, day).filter { it.isNotEmpty() }.mapNotNull { d ->
            runCatching {
                if (year.isNotEmpty()) LocalDate.of(year.toInt(), mon, d.toInt())
                else (-1..1).map { LocalDate.of(received.year + it, mon, d.toInt()) }.minBy { Math.abs(it.toEpochDay() - received.toEpochDay()) }
            }.getOrNull()
        }
    }.toList().let { if (it.size > 2) listOf(it.min(), it.max()) else it.sorted() }

    /** Why the date looks wrong: it disagrees with its own "(Friday)" or "(Tomorrow)", or is far from the mail. */
    fun problem(said: String, date: LocalDate, received: LocalDate): String? {
        val inside = Regex("""\((.*?)\)""").find(said)?.groupValues?.get(1)?.lowercase().orEmpty()
        val day = date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        val named = java.time.DayOfWeek.entries.firstOrNull { inside.contains(it.name.lowercase()) }
        return when {
            named != null && named != date.dayOfWeek -> "\"$said\" is a $day, so the date or the day is wrong."
            inside.contains("tomorrow") && date != received.plusDays(1) || inside.contains("today") && date != received -> "\"$said\" doesn't fit a mail sent on $received."
            date < received || date > received.plusDays(45) -> "$date is far from the day the mail was sent ($received)."
            else -> null
        }
    }

    /** "9:15 A.M" → "9:15 AM", "12:00 PM onwards" → "12:00 PM". */
    fun time(said: String): String? {
        val m = Regex("""(?i)(\d{1,2})(?:[:.](\d\d))?\s*([ap])\.?\s*m\b\.?""").find(said) ?: return said.trim().take(60).takeIf { it.startsWith("after", ignoreCase = true) }
        return "${m.groupValues[1].toInt()}:${m.groupValues[2].ifEmpty { "00" }} ${m.groupValues[3].uppercase()}M"
    }
}
