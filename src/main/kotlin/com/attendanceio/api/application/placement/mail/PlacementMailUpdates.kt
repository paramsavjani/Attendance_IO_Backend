package com.attendanceio.api.application.placement.mail

import com.attendanceio.api.application.placement.PlacementProgrammes
import com.attendanceio.api.model.college.DMPlacementCompany
import com.attendanceio.api.model.college.PlacementShortlist
import com.attendanceio.api.model.placement.PlacementMailUpdate
import com.attendanceio.api.repository.placement.PlacementMailRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

/**
 * Adds approved mail updates on top of the imported placement collection. They are never written into it, so the
 * nightly rebuild can replace the collection freely; once it holds an update, the update is no longer added here.
 */
@Component
class PlacementMailUpdates(private val mails: PlacementMailRepository, private val json: JsonMapper) {
    private val log = LoggerFactory.getLogger(PlacementMailUpdates::class.java)

    fun addTo(companies: List<DMPlacementCompany>): List<DMPlacementCompany> {
        val updates = mails.findByStatusAndImportedAtIsNullOrderByReceivedAtAsc("APPROVED").mapNotNull { m ->
            runCatching { json.readValue(m.payload, PlacementMailUpdate::class.java) }
                .onFailure { log.error("Placement mail {} can't be read back", m.id, it) }.getOrNull()
        }
        // One bad update must not take the whole placements page down
        return updates.fold(companies) { all, u -> runCatching { apply(all, u) }.onFailure { log.error("Placement mail update for {} skipped", u.companyId, it) }.getOrDefault(all) }
    }

    companion object {
        private const val SEASON = "2026-27"

        fun apply(companies: List<DMPlacementCompany>, u: PlacementMailUpdate): List<DMPlacementCompany> {
            val id = u.companyId ?: return companies
            val old = companies.firstOrNull { it.id == id }
                // Only a new drive may create a company
                ?: u.drive?.let { DMPlacementCompany(id, companies.firstOrNull()?.season ?: SEASON, u.companyName ?: it.title, onPortal = true) }
                ?: return companies
            val new = merge(old, u)
            return if (companies.any { it.id == id }) companies.map { if (it.id == id) new else it } else companies + new
        }

        /** Whether the app already shows all of [u]. A changed time or venue is not the same. */
        fun shown(companies: List<DMPlacementCompany>, u: PlacementMailUpdate): Boolean {
            val old = companies.firstOrNull { it.id == u.companyId } ?: return false
            val new = merge(old, u)
            return new.drives == old.drives && new.selections == old.selections && new.mastersSelections == old.mastersSelections && new.shortlists.size == old.shortlists.size &&
                new.resultDeclared == old.resultDeclared && new.resultNote == old.resultNote &&
                u.events.all { e -> old.schedule.any { it.copy(note = null) == e.copy(note = null) } }
        }

        /** The same mail's list. One imported before master's were kept has none of them, so B.Tech decides when there are any. */
        private fun same(a: PlacementShortlist, b: PlacementShortlist): Boolean {
            fun ids(l: PlacementShortlist) = l.students.ifEmpty { l.masters }.map { it.studentId }.toSet()
            return a.sharedOn == b.sharedOn && ids(a) == ids(b)
        }

        private fun merge(c: DMPlacementCompany, u: PlacementMailUpdate): DMPlacementCompany {
            val drives = if (u.drive == null || c.drives.any { it.eventId == u.drive.eventId || it.registrationStart != null && it.registrationStart == u.drive.registrationStart }) c.drives
            else listOf(u.drive) + c.drives
            val have = c.selections.mapNotNull { it.studentId }.toSet()
            val added = u.selections.filter { it.studentId !in have }
            val selections = c.selections + added
            val haveMasters = c.mastersSelections.mapNotNull { it.studentId }.toSet()
            val addedMasters = u.mastersSelections.filter { it.studentId !in haveMasters }
            val joined = added + addedMasters
            val shortlists = if (u.shortlist == null || c.shortlists.any { same(it, u.shortlist) }) c.shortlists
            else (c.shortlists + u.shortlist).sortedBy { it.sharedOn }
            val kept = if (u.movesEvents) c.schedule.filterNot { e -> u.events.any { it.stage == e.stage && it.label == e.label } } else c.schedule
            val schedule = (kept + u.events.filterNot { e -> kept.any { it.stage == e.stage && it.label == e.label && it.date == e.date } }).sortedBy { it.date }
            val profiles = drives.flatMap { it.profiles }
            val offered = selections.mapNotNull { it.ctcLpa }
            val low = profiles.mapNotNull { it.ugCtcMin } + offered
            val high = profiles.flatMap { listOfNotNull(it.ugCtcMax, it.ugCtcMin) } + offered
            val merged = c.copy(drives = drives, selections = selections, mastersSelections = c.mastersSelections + addedMasters)
            return merged.copy(
                shortlists = shortlists, schedule = schedule,
                offerTypes = (c.offerTypes + u.drive?.offerType.orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() } + joined.filter { it.kind == "PPO" }.map { "PPO" }).distinct().sorted(),
                programmes = (c.programmes + u.drive?.openForLabels.orEmpty()).distinct().sorted(),
                roles = (c.roles + u.drive?.profiles.orEmpty().mapNotNull { it.name } + joined.mapNotNull { it.role }).distinct(),
                locations = (c.locations + listOfNotNull(u.drive?.location)).distinct().sorted(),
                minCpi = drives.mapNotNull { if (PlacementProgrammes.mastersOnly(merged)) it.pgCpi else it.ugCpi }.minOrNull(),
                minCtcLpa = low.minOrNull() ?: c.minCtcLpa ?: profiles.mapNotNull { it.pgCtcMin }.minOrNull(),
                maxCtcLpa = high.maxOrNull() ?: c.maxCtcLpa ?: profiles.flatMap { listOfNotNull(it.pgCtcMax, it.pgCtcMin) }.maxOrNull(),
                selectedCount = selections.size, ppoCount = selections.count { it.kind == "PPO" },
                resultDeclared = c.resultDeclared || u.resultOn != null,
                resultOn = u.resultOn ?: c.resultOn,
                resultNote = if (selections.isNotEmpty()) null else u.resultNote ?: c.resultNote,
                lastActivity = listOfNotNull(c.lastActivity, u.drive?.registrationStart, u.resultOn).maxOrNull()
            )
        }
    }
}
