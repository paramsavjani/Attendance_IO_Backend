package com.attendanceio.api.application.placement

import com.attendanceio.api.model.college.DMPlacementCompany
import java.time.LocalDate

/**
 * What counts as an update on a company: a drive opening, a shortlist or a result from the last [FRESH_DAYS] days,
 * and every talk, test or interview that is still to come. Each has a key that changes when the update itself does
 * (a moved test, names added to a result), so it counts as new again. Old updates drop out by themselves, so the
 * number never piles up for a student who doesn't open them.
 */
object PlacementUpdates {
    const val FRESH_DAYS = 7L

    fun keys(c: DMPlacementCompany, today: LocalDate): Set<String> {
        val since = today.minusDays(FRESH_DAYS - 1).toString()
        fun fresh(day: String?) = day != null && day.take(10) >= since
        val out = LinkedHashSet<String>()
        c.drives.filter { fresh(it.registrationStart) }.forEach { out += "drive:${it.eventId}" }
        c.shortlists.filter { fresh(it.sharedOn) }
            .forEach { out += "shortlist:${it.sharedOn}:${it.round}:${it.role ?: ""}:${it.extended}:${it.waitlist}:${it.students.size}" }
        val results = c.selections.filter { fresh(it.announcedOn) }.groupingBy { it.announcedOn!! }.eachCount()
        results.forEach { (day, n) -> out += "result:$day:$n" }
        if (fresh(c.resultOn) && c.resultOn !in results) out += "result:${c.resultOn}:0"
        c.schedule.filter { (it.endDate ?: it.date) >= today.toString() }
            .forEach { out += "event:${it.stage}:${it.label}:${it.date}:${it.time ?: ""}" }
        return out
    }

    /** The company page tab an update is on. Each is on one tab only, so the tabs add up to the company's number. */
    fun tabOf(key: String): String = when (key.substringBefore(':')) {
        "drive" -> "roles"
        "result" -> "selected"
        else -> "timeline"
    }
}
