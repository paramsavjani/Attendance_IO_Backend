package com.attendanceio.api.application.placement

import com.attendanceio.api.model.college.DMPlacementCompany
import com.attendanceio.api.model.college.PlacementDrive
import com.attendanceio.api.model.college.PlacementEvent
import com.attendanceio.api.model.college.PlacementShortlist
import java.time.LocalDate

/** One update on a company. */
sealed interface PlacementUpdate {
    val key: String

    data class Drive(val drive: PlacementDrive) : PlacementUpdate {
        override val key = "drive:${drive.eventId}"
    }

    data class Shortlist(val list: PlacementShortlist) : PlacementUpdate {
        override val key = list.run { "shortlist:$sharedOn:$round:${role ?: ""}:$extended:$waitlist:${students.size}" }
    }

    /** [masters] isn't part of the key: a result already announced must not be announced again for it. */
    data class Result(val day: String, val selected: Int, val masters: Int = 0) : PlacementUpdate {
        override val key = "result:$day:$selected"
    }

    data class Event(val event: PlacementEvent) : PlacementUpdate {
        override val key = event.run { "event:$stage:$label:$date:${time ?: ""}" }
    }
}

/**
 * What counts as an update on a company: a drive opening, a shortlist or a result from the last [FRESH_DAYS] days,
 * and every talk, test or interview that is still to come. Each has a key that changes when the update itself does
 * (a moved test, names added to a result), so it counts as new again. Old updates drop out by themselves, so the
 * number never piles up for a student who doesn't open them.
 */
object PlacementUpdates {
    const val FRESH_DAYS = 7L

    fun of(c: DMPlacementCompany, today: LocalDate): List<PlacementUpdate> {
        val since = today.minusDays(FRESH_DAYS - 1).toString()
        fun fresh(day: String?) = day != null && day.take(10) >= since
        val results = c.selections.filter { fresh(it.announcedOn) }.groupingBy { it.announcedOn!! }.eachCount()
        fun masters(day: String) = c.mastersSelections.count { it.announcedOn == day }
        return buildList {
            c.drives.filter { fresh(it.registrationStart) }.forEach { add(PlacementUpdate.Drive(it)) }
            c.shortlists.filter { fresh(it.sharedOn) }.forEach { add(PlacementUpdate.Shortlist(it)) }
            results.forEach { (day, n) -> add(PlacementUpdate.Result(day, n, masters(day))) }
            c.resultOn?.takeIf { fresh(it) && it !in results }?.let { add(PlacementUpdate.Result(it, 0, masters(it))) }
            c.schedule.filter { (it.endDate ?: it.date) >= today.toString() }.forEach { add(PlacementUpdate.Event(it)) }
        }.distinctBy { it.key }
    }

    fun keys(c: DMPlacementCompany, today: LocalDate): Set<String> = of(c, today).mapTo(LinkedHashSet()) { it.key }

    /** The company page tab an update is on. Each is on one tab only, so the tabs add up to the company's number. */
    fun tabOf(key: String): String = when (key.substringBefore(':')) {
        "drive" -> "roles"
        "result" -> "selected"
        else -> "timeline"
    }
}
