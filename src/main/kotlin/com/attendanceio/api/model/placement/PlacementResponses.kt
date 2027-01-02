package com.attendanceio.api.model.placement

import com.attendanceio.api.model.college.ExperienceAuthor

data class PlacementListResponse(
    val season: String?,
    val summary: PlacementSeasonSummary,
    val companies: List<PlacementCompanyCard>,
    /** Updates the caller hasn't opened yet, over every company. */
    val unreadUpdates: Int = 0
)

data class PlacementSeasonSummary(
    val companiesOnPortal: Int,
    val companiesWithSelections: Int,
    /** Companies whose result is out but selected no B.Tech student. */
    val companiesWithNoSelection: Int = 0,
    /** One per student (their best offer); allOffers counts every offer, including a student's second one. */
    val offers: Int,
    val allOffers: Int = 0,
    val ppos: Int,
    val campusSelections: Int,
    val studentsSelected: Int,
    /** The B.Tech batch this season places (e.g. "2023"), its size in our student list, and how many of them have an offer. */
    val batchYear: String? = null,
    val batchStudents: Int? = null,
    val batchPlaced: Int? = null,
    /** batchPlaced / batchStudents as a percentage, one decimal. */
    val placedPercent: Double? = null,
    val highestCtcLpa: Double?,
    val highestCtcCompany: String?,
    val averageCtcLpa: Double?,
    val medianCtcLpa: Double?,
    /** Average over PPOs only, and over campus selections only. */
    val averagePpoCtcLpa: Double?,
    val averageCampusCtcLpa: Double?,
    /** Offers that have a package figure; the averages are over these. */
    val offersWithCtc: Int,
    val resultsUpTo: String?,
    val updatedAt: String?,
    val topRecruiters: List<PlacementTopRecruiter>,
    /** Every company that gave PPOs: how many and at what package. */
    val pposByCompany: List<PlacementCompanyOffers> = emptyList(),
    /** Every company with campus selections: how many, and its package. */
    val campusByCompany: List<PlacementCompanyOffers> = emptyList(),
    /** Campus selections by offer type as the company advertised it, e.g. "Internship": 30. */
    val campusByOfferType: Map<String, Int> = emptyMap(),
    /**
     * Companies that came for B.Tech each month (the month their registration first opened) and the average of
     * their advertised packages. A plain average over companies, not over placed students; no PPOs.
     */
    val companiesByMonth: List<PlacementMonth> = emptyList(),
    /** The same average over every company in companiesByMonth. */
    val averageCompanyCtcLpa: Double? = null,
    /**
     * Students placed on campus each month (the month their best offer was announced) and the average of their
     * packages. No PPOs, and only from the month the first campus drive opened, so off-portal results before the
     * season are left out.
     */
    val placedByMonth: List<PlacementPlacedMonth> = emptyList(),
    /** The average package over every student in placedByMonth whose package is known. */
    val averagePlacedByMonthCtcLpa: Double? = null,
    val coverage: String,
    /** Month-by-month charts for the placements page. Only on the list response (the AI tools don't get it). */
    val insights: PlacementInsights? = null
)

data class PlacementInsights(
    /** Every offer by the month it was announced ("2026-08"), campus and PPO apart. */
    val offersByMonth: List<InsightOffersMonth>,
    /** Companies by the month their first B.Tech drive opened: offer type, package tier and how their result went. */
    val companiesByMonth: List<InsightCompanyMonth>,
    /** Placed students by their best offer's package, for those whose package is known. */
    val packageBands: List<InsightBand>,
    /** Companies by the city of their first B.Tech drive, most first. */
    val locations: List<InsightLocation>
)

data class InsightOffersMonth(val month: String, val campus: Int, val ppo: Int)

data class InsightCompanyMonth(
    val month: String,
    val companies: Int,
    /** Average of the advertised packages (a range at its minimum) over companies that announced one. */
    val averageCtcLpa: Double?,
    val internship: Int,
    val job: Int,
    val internshipAndJob: Int,
    val under6: Int,
    val from6To10: Int,
    val from10To20: Int,
    val from20: Int,
    val packageUnknown: Int,
    val selected: Int,
    val noneSelected: Int,
    val awaiting: Int
)

data class InsightBand(val label: String, val students: Int)

data class InsightLocation(val city: String, val companies: Int)

data class PlacementCompanyOffers(val company: String, val offers: Int, val ctc: String?, val stipend: String? = null)

/** [month] is "2026-07"; [companies] counts only those with an announced package. */
data class PlacementMonth(val month: String, val companies: Int, val averageCtcLpa: Double)

/** [students] counts everyone placed that month; the average is over those whose package is known (null when none is). */
data class PlacementPlacedMonth(val month: String, val students: Int, val averageCtcLpa: Double?)

data class PlacementTopRecruiter(val id: String, val name: String, val selected: Int)

/** One row of the company list. */
data class PlacementCompanyCard(
    val id: String,
    val name: String,
    val offerTypes: List<String>,
    val programmes: List<String>,
    val roles: List<String>,
    val maxCtcLpa: Double?,
    val minCtcLpa: Double?,
    val minCpi: Double?,
    val selectedCount: Int,
    val ppoCount: Int,
    /** Result out (selectedCount may be 0 when the placement cell said no B.Tech student was selected). */
    val resultDeclared: Boolean = false,
    val lastActivity: String?,
    val onPortal: Boolean,
    /** Who the company selected, so the list can be searched by student name or roll number. */
    val students: List<PlacementCardStudent> = emptyList(),
    /** Seniors' interview experiences for this company (GET /api/placements/experiences?company=id). */
    val experienceCount: Int = 0,
    /** This company's updates the caller hasn't opened yet, and on which tab of its page they are (roles, selected, timeline). */
    val unreadUpdates: Int = 0,
    val unreadByTab: Map<String, Int> = emptyMap(),
    /** Selected master's students per programme, e.g. {"M.Tech": 2, "M.Sc IT": 1}; [selectedCount] is B.Tech only. */
    val mastersSelected: Map<String, Int> = emptyMap(),
    /** The advertised package for master's students, when the drive gave one. */
    val minPgCtcLpa: Double? = null,
    val maxPgCtcLpa: Double? = null
)

data class PlacementCardStudent(val id: String?, val name: String?)

data class PlacedStudent(
    val studentId: String?,
    val name: String?,
    val companyId: String,
    val company: String,
    val kind: String,
    val role: String?,
    val ctc: String?,
    val ctcLpa: Double?,
    val stipend: String?,
    val offerType: String?,
    val announcedOn: String?,
    val programme: String? = null
)

/** GET /api/placements/experiences: every experience without its text, and how many each company has. */
data class ExperienceListResponse(
    val total: Int,
    val companies: List<ExperienceCompany>,
    val experiences: List<ExperienceSummary>
)

data class ExperienceCompany(val id: String, val name: String, val inPlacements: Boolean, val count: Int, val selected: Int)

data class ExperienceSummary(
    val id: String,
    val companyId: String,
    val company: String,
    val inPlacements: Boolean,
    val season: String?,
    val offerType: String,
    val role: String?,
    val batch: String?,
    val verdict: String,
    val rounds: List<String>,
    val topics: List<String>,
    val summary: String,
    val readMinutes: Int,
    val author: ExperienceAuthor? = null
)
