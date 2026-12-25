package com.attendanceio.api.application.placement

import com.attendanceio.api.model.college.DMPlacementCompany
import com.attendanceio.api.model.college.PlacementProfile
import com.attendanceio.api.model.college.PlacementShortlist
import java.text.DecimalFormat

/** The words of a placement notification. Gives counts only, never a student's name: it shows on a locked screen. */
object PlacementNotificationText {
    data class Message(val title: String, val body: String, val route: String)

    /** One message for everything new on a company, or null when nothing in it notifies: new dates, and a known company opening registration again. */
    fun forCompany(c: DMPlacementCompany, updates: List<PlacementUpdate>): Message? {
        val results = updates.filterIsInstance<PlacementUpdate.Result>()
        val shortlists = updates.filterIsInstance<PlacementUpdate.Shortlist>()
        val drives = updates.filterIsInstance<PlacementUpdate.Drive>().takeIf { it.size == c.drives.size }.orEmpty()
        val title = when {
            results.isNotEmpty() -> "${c.name} results are out"
            shortlists.isNotEmpty() -> "${c.name} shortlist is out"
            drives.isNotEmpty() -> "New company: ${c.name}"
            else -> return null
        }
        val lines = results.map(::result) +
            shortlists.map { shortlist(it.list) } +
            listOfNotNull(drives.takeIf { it.isNotEmpty() }?.let { new ->
                val pay = pay(new.flatMap { d -> d.drive.profiles })
                // Most who get this are B.Tech students, so say it first when they can't apply
                if (new.any { PlacementProgrammes.openForBtech(it.drive) }) pay
                else "Only for ${new.flatMap { it.drive.openForLabels }.distinct().joinToString(", ").ifEmpty { "master's" }}. $pay"
            })
        return Message(title, lines.joinToString(" "), "/placements/${c.id}")
    }

    /** For a big batch of news at once, so phones don't get a pile of notifications. */
    fun forMany(names: List<String>): Message =
        Message("${names.size} companies have placement updates", names.take(3).joinToString(", ") + " and ${names.size - 3} more", "/placements")

    private fun result(r: PlacementUpdate.Result): String = when {
        r.selected == 0 && r.masters == 0 -> "No B.Tech student was selected."
        r.masters == 0 -> "${students(r.selected, "B.Tech ")} selected."
        r.selected == 0 -> "${students(r.masters, "master's ")} selected."
        else -> "${students(r.selected, "B.Tech ")} and ${students(r.masters, "master's ")} selected."
    }

    private fun shortlist(s: PlacementShortlist): String {
        val what = if (s.waitlist) "waitlisted" else "shortlisted"
        val who = when {
            s.students.isEmpty() -> "Master's students"
            else -> students(s.students.size, if (s.extended) "more " else "")
        }
        val round = if (s.round == "Next round") "the next round" else s.round.replaceFirstChar { it.lowercase() }
        return "$who $what for $round${s.role?.let { " ($it)" } ?: ""}."
    }

    private fun students(n: Int, kind: String) = "$n ${kind}student${if (n == 1) "" else "s"}"

    /** "CTC ₹24 LPA · Stipend ₹50,000–1,00,000/month", over every role; what the mail didn't give is left out. */
    private fun pay(profiles: List<PlacementProfile>): String {
        val ug = profiles.flatMap { listOfNotNull(it.ugCtcMin, it.ugCtcMax) }
        val pg = profiles.flatMap { listOfNotNull(it.pgCtcMin, it.pgCtcMax) }
        val lpa = DecimalFormat("0.##")
        val ctc = when {
            ug.isNotEmpty() -> "CTC ₹${range(ug.min(), ug.max(), lpa::format)} LPA"
            pg.isNotEmpty() -> "CTC ₹${range(pg.min(), pg.max(), lpa::format)} LPA (PG)"
            else -> null
        }
        return listOfNotNull(ctc, stipend(profiles.mapNotNull { it.stipend })).joinToString(" · ").ifEmpty { "Tap to see the roles and who can apply." }
    }

    /** The fixed monthly stipend, from texts like "20000-30000", "₹10,000 per month" or "5,000 per month (fixed) + 2,000 ...". */
    private fun stipend(texts: List<String>): String? {
        val fixed = texts.map { it.replace(Regex("""\(.*?\)"""), " ").substringBefore('+').trim() }
        val amounts = fixed.flatMap { Regex("""\d[\d,]*""").findAll(it).map { m -> m.value.replace(",", "").toLongOrNull() ?: 0 } }
        if (amounts.none { it > 0 }) return null
        // Shorthand such as "10-15k": the numbers can't be trusted alone, so show it as the mail wrote it
        if (amounts.any { it in 1..999 }) {
            return "Stipend ₹" + fixed.first { it.any(Char::isDigit) }.replace(Regex("(?i)₹|INR|per month"), "").trim() + "/month"
        }
        val paid = amounts.filter { it > 0 }
        return "Stipend ₹${range(paid.min(), paid.max(), ::rupees)}/month"
    }

    private fun <T : Comparable<T>> range(low: T, high: T, text: (T) -> String) = if (low == high) text(low) else "${text(low)}–${text(high)}"

    /** Indian grouping: 100000 → 1,00,000. */
    private fun rupees(n: Long): String {
        val s = n.toString()
        if (s.length <= 3) return s
        return s.dropLast(3).reversed().chunked(2).joinToString(",").reversed() + "," + s.takeLast(3)
    }
}
