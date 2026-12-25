package com.attendanceio.api.application.placement

import com.attendanceio.api.application.placement.mail.PlacementMailUpdates
import com.attendanceio.api.model.college.DMPlacementCompany
import com.attendanceio.api.model.college.DMPlacementExperience
import com.attendanceio.api.model.college.PlacementSelection
import com.attendanceio.api.model.placement.ExperienceListResponse
import com.attendanceio.api.model.placement.PlacedStudent
import com.attendanceio.api.model.search.StudentSearchPlacement
import com.attendanceio.api.model.placement.PlacementCompanyOffers
import com.attendanceio.api.model.placement.PlacementCardStudent
import com.attendanceio.api.model.placement.PlacementCompanyCard
import com.attendanceio.api.model.placement.PlacementListResponse
import com.attendanceio.api.model.placement.PlacementMonth
import com.attendanceio.api.model.placement.InsightBand
import com.attendanceio.api.model.placement.InsightCompanyMonth
import com.attendanceio.api.model.placement.InsightLocation
import com.attendanceio.api.model.placement.InsightOffersMonth
import com.attendanceio.api.model.placement.PlacementInsights
import com.attendanceio.api.model.placement.PlacementPlacedMonth
import com.attendanceio.api.model.placement.PlacementSeasonSummary
import com.attendanceio.api.model.placement.PlacementTopRecruiter
import com.attendanceio.api.application.subject.actions.GetBatchAnalysisAppAction
import com.attendanceio.api.repository.college.PlacementCompanyRepository
import com.attendanceio.api.repository.student.StudentRepositoryAppAction
import org.springframework.stereotype.Component
import java.util.concurrent.atomic.AtomicReference

/**
 * The current placement season (companies, their drives and who they selected), shared by the
 * /api/placements endpoints and the assistant's placement tools. The collection is small (under a
 * hundred companies) and only changes on a re-import, so it is read once and kept for a few minutes.
 */
@Component
class PlacementQueryAppAction(
    private val repository: PlacementCompanyRepository,
    private val students: StudentRepositoryAppAction,
    private val experiences: PlacementExperienceQueryAppAction,
    /** Approved mail updates the imported collection doesn't have yet. */
    private val mailUpdates: PlacementMailUpdates? = null
) {
    private data class Snapshot(val at: Long, val companies: List<DMPlacementCompany>)
    private data class BatchCount(val at: Long, val pattern: String, val count: Int)

    private val cache = AtomicReference<Snapshot?>(null)
    private val batchCache = AtomicReference<BatchCount?>(null)

    /** SIDs of one batch's B.Tech branches (year + branch code + 3 digits). */
    private fun btechPattern(year: String) =
        "^$year(${GetBatchAnalysisAppAction.BRANCH_LABELS.keys.joinToString("|")})[0-9]{3}$"

    private fun batchSize(pattern: String): Int {
        val now = System.currentTimeMillis()
        batchCache.get()?.takeIf { it.pattern == pattern && now - it.at < CACHE_MS }?.let { return it.count }
        val n = students.countBySidPattern(pattern).toInt()
        batchCache.set(BatchCount(now, pattern, n))
        return n
    }

    companion object {
        private const val CACHE_MS = 5 * 60 * 1000L

        /** One spelling per city in the locations chart. */
        private val CITY_ALIASES = mapOf("bangalore" to "Bengaluru", "bengaluru" to "Bengaluru", "gurgaon" to "Gurugram", "work from home" to "Remote", "wfh" to "Remote")

        /** What students type for a programme → the portal's label, compared without spaces or dots. */
        private val PROGRAMME_ALIASES = mapOf(
            "btech" to "btech", "ug" to "btech", "ict" to "btech", "cs" to "btech", "csai" to "btech", "evd" to "btech", "ece" to "btech",
            "mnc" to "btechmnc", "btechmnc" to "btechmnc",
            "mtech" to "mtech", "mtechec" to "mtechec", "ec" to "mtechec", "vlsi" to "mtechec",
            "mscit" to "mscit", "it" to "mscit", "mscds" to "mscds", "ds" to "mscds", "mscaa" to "mscaa", "aa" to "mscaa",
            "mdes" to "mdes", "des" to "mdes", "design" to "mdes"
        )

        fun norm(s: String): String = s.lowercase().replace(Regex("[^a-z0-9]"), "")
    }

    fun all(): List<DMPlacementCompany> {
        val now = System.currentTimeMillis()
        cache.get()?.takeIf { now - it.at < CACHE_MS }?.let { return it.companies }
        val fresh = repository.findAll().let { mailUpdates?.addTo(it) ?: it }.sortedBy { it.name.lowercase() }
        cache.set(Snapshot(now, fresh))
        return fresh
    }

    fun list(): PlacementListResponse {
        val companies = all()
        val cards = companies
            .sortedWith(compareByDescending<DMPlacementCompany> { it.lastActivity ?: "" }.thenBy { it.name.lowercase() })
            .let { list -> experiences.countsByCompany().let { counts -> list.map { it.toCard(counts[it.id] ?: 0) } } }
        return PlacementListResponse(companies.firstOrNull()?.season, summary(companies).copy(insights = insights(companies)), cards)
    }

    /** The B.Tech season: master's selections, and companies that came only for master's, are left out of every number. */
    fun summary(everyone: List<DMPlacementCompany> = all()): PlacementSeasonSummary {
        val companies = everyone.filterNot(PlacementProgrammes::mastersOnly)
        val allOffers = companies.flatMap { c -> c.selections.map { c to it } }
        // House rule: a student with several offers counts once, at their best offer (highest package; if none has
        // a package, the earliest). Every headline number below is per student; company pages still list every offer.
        val selections = allOffers
            .groupBy { it.second.studentId?.trim()?.takeIf { id -> id.isNotEmpty() } ?: "${it.first.id}:${it.second.name}" }
            .values.map { offers ->
                offers.maxWithOrNull(
                    compareBy<Pair<DMPlacementCompany, PlacementSelection>> { it.second.ctcLpa ?: -1.0 }
                        .thenByDescending { it.second.announcedOn ?: "" }
                )!!
            }
        val withCtc = selections.filter { it.second.ctcLpa != null }
        val best = withCtc.maxByOrNull { it.second.ctcLpa!! }
        fun avg(rows: List<Pair<DMPlacementCompany, PlacementSelection>>) =
            rows.takeIf { it.isNotEmpty() }?.let { r -> Math.round(r.sumOf { it.second.ctcLpa!! } / r.size * 100) / 100.0 }
        val sorted = withCtc.map { it.second.ctcLpa!! }.sorted()
        val median = if (sorted.isEmpty()) null else if (sorted.size % 2 == 1) sorted[sorted.size / 2] else (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2
        fun byCompany(kindPpo: Boolean) = companies.mapNotNull { c ->
            val rows = c.selections.filter { (it.kind == "PPO") == kindPpo }
            if (rows.isEmpty()) null else PlacementCompanyOffers(
                company = c.name,
                offers = rows.size,
                ctc = rows.mapNotNull { it.ctc }.filter { it.any(Char::isDigit) }.distinct().joinToString(" / ").ifEmpty { null },
                stipend = rows.mapNotNull { it.stipend }.distinct().joinToString(" / ").ifEmpty { null }
            )
        }.sortedWith(compareByDescending<PlacementCompanyOffers> { it.offers }.thenBy { it.company })
        val campus = selections.filter { it.second.kind != "PPO" }
        // The batch being placed is the one most selected students belong to; percent = its students with any offer.
        val placedIds = allOffers.mapNotNull { it.second.studentId?.trim() }.toSet()
        val batchYear = placedIds.mapNotNull { id -> id.take(4).takeIf { it.length == 4 && it.all(Char::isDigit) } }
            .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        val batchRegex = batchYear?.let { Regex(btechPattern(it)) }
        val batchStudents = batchYear?.let { runCatching { batchSize(btechPattern(it)) }.getOrNull() }?.takeIf { it > 0 }
        val batchPlaced = batchRegex?.let { r -> placedIds.count { r.matches(it) } }
        val arrivals = companies.mapNotNull { arrival(it) }
        val seasonStart = arrivals.minOfOrNull { it.first }
        val placed = campus.mapNotNull { (_, s) -> s.announcedOn?.take(7)?.takeIf { seasonStart != null && it >= seasonStart }?.let { it to s.ctcLpa } }
        fun avgKnown(packages: List<Double?>) = packages.filterNotNull().takeIf { it.isNotEmpty() }?.let { round2(it.average()) }
        return PlacementSeasonSummary(
            companiesOnPortal = companies.count { it.onPortal },
            companiesWithSelections = companies.count { it.selectedCount > 0 },
            companiesWithNoSelection = companies.count { it.resultDeclared && it.selectedCount == 0 },
            offers = selections.size,
            allOffers = allOffers.size,
            ppos = selections.size - campus.size,
            campusSelections = campus.size,
            studentsSelected = selections.mapNotNull { it.second.studentId }.distinct().size,
            batchYear = batchYear,
            batchStudents = batchStudents,
            batchPlaced = batchPlaced,
            placedPercent = if (batchStudents != null && batchPlaced != null) Math.round(batchPlaced * 1000.0 / batchStudents) / 10.0 else null,
            highestCtcLpa = best?.second?.ctcLpa,
            highestCtcCompany = best?.first?.name,
            averageCtcLpa = avg(withCtc),
            medianCtcLpa = median,
            averagePpoCtcLpa = avg(withCtc.filter { it.second.kind == "PPO" }),
            averageCampusCtcLpa = avg(withCtc.filter { it.second.kind != "PPO" }),
            offersWithCtc = withCtc.size,
            resultsUpTo = selections.mapNotNull { it.second.announcedOn }.maxOrNull(),
            updatedAt = companies.mapNotNull { it.updatedAt }.maxOrNull(),
            topRecruiters = companies.filter { it.selectedCount > 0 }.sortedByDescending { it.selectedCount }.take(6)
                .map { PlacementTopRecruiter(it.id, it.name, it.selectedCount) },
            pposByCompany = byCompany(true),
            campusByCompany = byCompany(false),
            campusByOfferType = campus.groupingBy { (it.second.offerType ?: "Not stated").trim() }.eachCount(),
            companiesByMonth = arrivals.groupBy({ it.first }, { it.second }).toSortedMap()
                .map { (month, packages) -> PlacementMonth(month, packages.size, round2(packages.average())) },
            placedByMonth = placed.groupBy({ it.first }, { it.second }).toSortedMap()
                .map { (month, packages) -> PlacementPlacedMonth(month, packages.size, avgKnown(packages)) },
            averagePlacedByMonthCtcLpa = avgKnown(placed.map { it.second }),
            averageCompanyCtcLpa = arrivals.takeIf { it.isNotEmpty() }?.let { a -> round2(a.map { it.second }.average()) },
            coverage = "Selections cover the B.Tech 2023 batch as announced by the placement cell; PPO packages are as reported by students. " +
                "Company packages are the advertised figures on the placement portal, not individual offer letters. " +
                "A package given as a range counts at its minimum. A student with more than one offer counts once, at their best offer, " +
                "in the offer count and every average. Averages exclude offers with no package figure."
        )
    }

    private fun round2(v: Double) = Math.round(v * 100) / 100.0

    /** The numbers behind the placements page's month-by-month charts. */
    fun insights(companies: List<DMPlacementCompany> = all()): PlacementInsights {
        val offers = companies.flatMap { it.selections }.filter { it.announcedOn != null }
        val offersByMonth = offers.groupBy { it.announcedOn!!.take(7) }.toSortedMap().map { (month, rows) ->
            InsightOffersMonth(month, rows.count { it.kind != "PPO" }, rows.count { it.kind == "PPO" })
        }

        class Arrival(val month: String, val lpa: Double?, val type: String, val city: String?, val company: DMPlacementCompany)
        val arrivals = companies.mapNotNull { c ->
            val drives = c.drives.filter { d -> d.registrationStart != null && d.openFor.any { it.startsWith("BTech") } }
            val first = drives.minByOrNull { it.registrationStart!! } ?: return@mapNotNull null
            val lpa = drives.flatMap { it.profiles }.mapNotNull { it.ugCtcMin }.filter { it > 0 }.minOrNull() ?: c.minCtcLpa
            val types = drives.mapNotNull { it.offerType?.lowercase() }.joinToString(" ")
            val type = when {
                "job" in types && "intern" in types -> "both"
                "job" in types -> "job"
                else -> "internship"
            }
            Arrival(first.registrationStart!!.take(7), lpa, type, city(first.location), c)
        }
        val companiesByMonth = arrivals.groupBy { it.month }.toSortedMap().map { (month, rows) ->
            val known = rows.mapNotNull { it.lpa }
            InsightCompanyMonth(
                month = month,
                companies = rows.size,
                averageCtcLpa = known.takeIf { it.isNotEmpty() }?.let { round2(it.average()) },
                internship = rows.count { it.type == "internship" },
                job = rows.count { it.type == "job" },
                internshipAndJob = rows.count { it.type == "both" },
                under6 = known.count { it < 6 },
                from6To10 = known.count { it >= 6 && it < 10 },
                from10To20 = known.count { it >= 10 && it < 20 },
                from20 = known.count { it >= 20 },
                packageUnknown = rows.size - known.size,
                selected = rows.count { it.company.selectedCount > 0 },
                noneSelected = rows.count { it.company.selectedCount == 0 && it.company.resultDeclared },
                awaiting = rows.count { it.company.selectedCount == 0 && !it.company.resultDeclared }
            )
        }

        // Each student once, at their best known package (the same house rule as the summary)
        val best = companies.flatMap { it.selections }
            .filter { it.ctcLpa != null && !it.studentId.isNullOrBlank() }
            .groupBy { it.studentId!!.trim() }
            .values.map { rows -> rows.maxOf { it.ctcLpa!! } }
        val bands = listOf(
            "Under 6" to { v: Double -> v < 6 },
            "6–10" to { v: Double -> v >= 6 && v < 10 },
            "10–15" to { v: Double -> v >= 10 && v < 15 },
            "15–25" to { v: Double -> v >= 15 && v < 25 },
            "25+" to { v: Double -> v >= 25 }
        ).map { (label, test) -> InsightBand(label, best.count(test)) }

        val locations = arrivals.mapNotNull { it.city }.groupingBy { it }.eachCount()
            .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(8).map { InsightLocation(it.key, it.value) }

        return PlacementInsights(offersByMonth, companiesByMonth, bands, locations)
    }

    /** "BENGALURU, Karnataka" / "Bangalore/Pune" → "Bengaluru"; one spelling per city. */
    private fun city(location: String?): String? {
        val first = location?.split(',', '/', '(', '&', ';')?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val name = first.lowercase().split(Regex("\\s+")).joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        return CITY_ALIASES[name.lowercase()] ?: name
    }

    /**
     * When a company came for B.Tech (the month, "2026-07", its registration first opened) and its package, a range
     * at its minimum. Null for PPO-only and off-portal companies (no drive) and when no package was announced.
     */
    private fun arrival(c: DMPlacementCompany): Pair<String, Double>? {
        val drives = c.drives.filter { d -> d.registrationStart != null && d.openFor.any { it.startsWith("BTech") } }
        val month = drives.minOfOrNull { it.registrationStart!! }?.take(7) ?: return null
        val lpa = drives.flatMap { it.profiles }.mapNotNull { it.ugCtcMin }.filter { it > 0 }.minOrNull() ?: c.minCtcLpa ?: return null
        return month to lpa
    }

    /** By id, exact name or alias, then the shortest name containing the text. */
    fun find(nameOrId: String): DMPlacementCompany? {
        val all = all()
        val n = norm(nameOrId)
        if (n.isEmpty()) return null
        all.firstOrNull { it.id == nameOrId.trim().lowercase() }?.let { return it }
        all.firstOrNull { norm(it.name) == n || it.aliases.any { a -> norm(a) == n } }?.let { return it }
        val hits = all.filter { c -> norm(c.name).contains(n) || c.aliases.any { norm(it).contains(n) } || (n.length >= 4 && n.contains(norm(c.name))) }
        return hits.minByOrNull { it.name.length }
    }

    fun search(query: String?, programme: String?, offerType: String?, minLpa: Double?, sortBy: String?): List<DMPlacementCompany> {
        val q = query?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val p = programme?.let { PROGRAMME_ALIASES[norm(it)] ?: norm(it) }?.takeIf { it.isNotEmpty() }
        val t = offerType?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        return all()
            .filter { c -> p == null || c.programmes.any { norm(it) == p } }
            .filter { c -> t == null || c.offerTypes.any { it.lowercase().startsWith(t.take(3)) } }
            .filter { c -> minLpa == null || (c.maxCtcLpa ?: 0.0) >= minLpa }
            .filter { c ->
                q == null || q.split(Regex("\\s+")).all { w ->
                    (listOf(c.name) + c.aliases + c.roles + c.locations +
                        c.drives.flatMap { d -> d.profiles.mapNotNull { it.description } + d.jdFiles.map { it.text } })
                        .joinToString(" ").lowercase().contains(w)
                }
            }
            .sortedWith(
                when (sortBy?.lowercase()) {
                    "ctc", "package", "lpa" -> compareByDescending<DMPlacementCompany> { it.maxCtcLpa ?: -1.0 }.thenBy { it.name }
                    "selected", "selections", "offers" -> compareByDescending<DMPlacementCompany> { it.selectedCount }.thenBy { it.name }
                    else -> compareByDescending<DMPlacementCompany> { it.lastActivity ?: "" }.thenBy { it.name }
                }
            )
    }

    /** Named writers' current profile photos filled in; anonymous experiences stay exactly as they are. */
    fun withAuthorPhotos(list: ExperienceListResponse): ExperienceListResponse {
        val photos = students.photosBySid(list.experiences.mapNotNull { it.author?.roll })
        return list.copy(experiences = list.experiences.map { e -> e.copy(author = e.author?.let { it.copy(pictureUrl = photos[it.roll.trim()]) }) })
    }

    fun withAuthorPhoto(e: DMPlacementExperience): DMPlacementExperience {
        val author = e.author ?: return e
        return e.copy(author = author.copy(pictureUrl = students.photosBySid(listOf(author.roll))[author.roll.trim()]))
    }

    /** The company with each selected and shortlisted student's current profile photo filled in, for its page. */
    fun withPhotos(company: DMPlacementCompany): DMPlacementCompany {
        val shortlisted = company.shortlists.flatMap { l -> (l.students + l.masters).map { it.studentId } }
        val photos = students.photosBySid(((company.selections + company.mastersSelections).mapNotNull { it.studentId } + shortlisted).distinct())
        return company.copy(
            selections = company.selections.map { it.copy(pictureUrl = photos[it.studentId?.trim()]) },
            mastersSelections = company.mastersSelections.map { it.copy(pictureUrl = photos[it.studentId?.trim()]) },
            shortlists = company.shortlists.map { l ->
                l.copy(
                    students = l.students.map { it.copy(pictureUrl = photos[it.studentId.trim()]) },
                    masters = l.masters.map { it.copy(pictureUrl = photos[it.studentId.trim()]) }
                )
            }
        )
    }

    /**
     * Best announced offer (highest CTC, a PPO before a campus offer at equal CTC) per roll number, for the given
     * roll numbers. Missing = nothing announced yet, never "not placed".
     */
    fun bestOffers(rollNumbers: Collection<String>): Map<String, StudentSearchPlacement> {
        val wanted = rollNumbers.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (wanted.isEmpty()) return emptyMap()
        return all()
            .flatMap { co -> (co.selections + co.mastersSelections).mapNotNull { s -> s.studentId?.trim()?.takeIf { it in wanted }?.let { it to (co to s) } } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, offers) ->
                val (co, s) = offers.maxWith(compareBy<Pair<DMPlacementCompany, PlacementSelection>> { it.second.ctcLpa ?: -1.0 }.thenBy { if (it.second.kind == "PPO") 1 else 0 })
                StudentSearchPlacement(companyId = co.id, company = co.name, kind = s.kind, ctcLpa = s.ctcLpa, offers = offers.size)
            }
    }

    /** Offers held by students whose name or roll number matches, optionally at one company. */
    fun placedStudents(query: String?, company: String?): List<PlacedStudent> {
        val q = query?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val c = company?.let { find(it) }
        return all()
            .filter { c == null || it.id == c.id }
            .flatMap { co -> (co.selections + co.mastersSelections).map { co to it } }
            .filter { (_, s) -> q == null || (s.studentId ?: "").contains(q) || q.split(Regex("\\s+")).all { w -> (s.name ?: "").lowercase().contains(w) } }
            .sortedWith(compareBy<Pair<DMPlacementCompany, PlacementSelection>> { it.second.name ?: "" }.thenBy { it.second.announcedOn ?: "" })
            .map { (co, s) -> PlacedStudent(s.studentId, s.name, co.id, co.name, s.kind, s.role, s.ctc, s.ctcLpa, s.stipend, s.offerType, s.announcedOn, s.programme) }
    }

    private fun DMPlacementCompany.toCard(experienceCount: Int) = PlacementCompanyCard(
        id = id,
        name = name,
        offerTypes = offerTypes,
        programmes = programmes,
        roles = roles.take(4),
        maxCtcLpa = maxCtcLpa,
        minCtcLpa = minCtcLpa,
        minCpi = minCpi,
        selectedCount = selectedCount,
        ppoCount = ppoCount,
        resultDeclared = resultDeclared || selectedCount > 0,
        lastActivity = lastActivity,
        onPortal = onPortal,
        students = (selections + mastersSelections).map { PlacementCardStudent(it.studentId?.trim(), it.name) },
        experienceCount = experienceCount,
        mastersSelected = mastersSelections.groupingBy { PlacementProgrammes.mastersLabel(it.studentId) }.eachCount(),
        minPgCtcLpa = drives.flatMap { it.profiles }.mapNotNull { it.pgCtcMin }.minOrNull(),
        maxPgCtcLpa = drives.flatMap { it.profiles }.flatMap { listOfNotNull(it.pgCtcMin, it.pgCtcMax) }.maxOrNull()
    )
}
