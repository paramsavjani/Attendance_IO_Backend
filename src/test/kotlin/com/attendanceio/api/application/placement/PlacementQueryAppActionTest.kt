package com.attendanceio.api.application.placement

import com.attendanceio.api.model.college.DMPlacementCompany
import com.attendanceio.api.model.college.PlacementDrive
import com.attendanceio.api.model.college.PlacementProfile
import com.attendanceio.api.model.college.PlacementSelection
import com.attendanceio.api.model.college.PlacementShortlist
import com.attendanceio.api.model.college.PlacementShortlistStudent
import com.attendanceio.api.model.placement.PlacementMonth
import com.attendanceio.api.model.placement.PlacementPlacedMonth
import com.attendanceio.api.repository.college.PlacementCompanyRepository
import com.attendanceio.api.repository.student.StudentRepositoryAppAction
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import kotlin.test.assertEquals

class PlacementQueryAppActionTest {
    private fun sel(name: String, kind: String, ctc: Double?, type: String? = null) =
        PlacementSelection(studentId = name, name = name, kind = kind, ctc = ctc?.toString(), ctcLpa = ctc, offerType = type)

    private val repo = mock(PlacementCompanyRepository::class.java).also {
        `when`(it.findAll()).thenReturn(listOf(
            DMPlacementCompany("google", "2026-27", "Google", selections = listOf(sel("a", "PPO", 55.0), sel("b", "PPO", 55.0)), selectedCount = 2, ppoCount = 2),
            DMPlacementCompany("tekion", "2026-27", "Tekion", onPortal = true, selections = listOf(sel("c", "Campus", 20.0, "Internship"), sel("d", "Campus", null, "Internship")), selectedCount = 2),
            DMPlacementCompany("e2m", "2026-27", "E2M", onPortal = true, selections = listOf(sel("e", "Campus", 7.0, "Job, Internship")), selectedCount = 1)
        ))
    }
    private val action = PlacementQueryAppAction(repo, mock(StudentRepositoryAppAction::class.java), com.attendanceio.api.application.placement.PlacementExperienceQueryAppAction(mock(com.attendanceio.api.repository.college.PlacementExperienceRepository::class.java)))

    @Test
    fun `season summary splits PPO and campus and skips offers without a package`() {
        val s = action.summary()
        assertEquals(5, s.offers)
        assertEquals(2, s.ppos)
        assertEquals(3, s.campusSelections)
        assertEquals(4, s.offersWithCtc)
        assertEquals(34.25, s.averageCtcLpa)
        assertEquals(37.5, s.medianCtcLpa)
        assertEquals(55.0, s.averagePpoCtcLpa)
        assertEquals(13.5, s.averageCampusCtcLpa)
        assertEquals("Google", s.highestCtcCompany)
        assertEquals(listOf("Google" to 2), s.pposByCompany.map { it.company to it.offers })
        assertEquals(listOf("Tekion" to 2, "E2M" to 1), s.campusByCompany.map { it.company to it.offers })
        assertEquals(mapOf("Internship" to 2, "Job, Internship" to 1), s.campusByOfferType)
    }

    @Test
    fun `placed students match every word of the name or the roll number`() {
        assertEquals(listOf("Google"), action.placedStudents("a", null).map { it.company })
        assertEquals(0, action.placedStudents("zzz", null).size)
    }

    @Test
    fun `a company's page shows each selected student's photo, and none for a student without one`() {
        val students = mock(StudentRepositoryAppAction::class.java).also {
            `when`(it.photosBySid(listOf("a", "b"))).thenReturn(mapOf("a" to "https://x/a.jpg"))
        }
        val q = PlacementQueryAppAction(repo, students, com.attendanceio.api.application.placement.PlacementExperienceQueryAppAction(mock(com.attendanceio.api.repository.college.PlacementExperienceRepository::class.java)))
        assertEquals(listOf("https://x/a.jpg", null), q.withPhotos(q.find("google")!!).selections.map { it.pictureUrl })
    }

    @Test
    fun `a company's page shows shortlisted students' photos too, asking for each student once`() {
        val co = DMPlacementCompany(
            "s", "2026-27", "S", selections = listOf(PlacementSelection(studentId = "a", kind = "Campus")),
            shortlists = listOf(PlacementShortlist("Interview", sharedOn = "2026-09-01", students = listOf(PlacementShortlistStudent("a", "A"), PlacementShortlistStudent("b", "B"))))
        )
        val students = mock(StudentRepositoryAppAction::class.java).also {
            `when`(it.photosBySid(listOf("a", "b"))).thenReturn(mapOf("a" to "https://x/a.jpg"))
        }
        val q = PlacementQueryAppAction(repo, students, com.attendanceio.api.application.placement.PlacementExperienceQueryAppAction(mock(com.attendanceio.api.repository.college.PlacementExperienceRepository::class.java)))
        val shown = q.withPhotos(co)
        assertEquals(listOf("https://x/a.jpg", null), shown.shortlists.single().students.map { it.pictureUrl })
        assertEquals("https://x/a.jpg", shown.selections.single().pictureUrl)
    }

    @Test
    fun `placed percent is the batch's B Tech students with any offer over the batch size`() {
        val ids = listOf("202301001", "202301002", "202303001", "202301001", "202501009")
        val repo2 = mock(PlacementCompanyRepository::class.java).also {
            `when`(it.findAll()).thenReturn(listOf(
                DMPlacementCompany("x", "2026-27", "X", selections = ids.map { id -> PlacementSelection(studentId = id, name = id, kind = "Campus") }, selectedCount = ids.size)
            ))
        }
        val students = mock(StudentRepositoryAppAction::class.java).also {
            `when`(it.countBySidPattern("^2023(01|03|04|05|06)[0-9]{3}$")).thenReturn(40L)
        }
        val s = PlacementQueryAppAction(repo2, students, com.attendanceio.api.application.placement.PlacementExperienceQueryAppAction(mock(com.attendanceio.api.repository.college.PlacementExperienceRepository::class.java))).summary()
        assertEquals("2023", s.batchYear)
        assertEquals(40, s.batchStudents)
        assertEquals(3, s.batchPlaced)
        assertEquals(7.5, s.placedPercent)
    }

    @Test
    fun `a student with two offers counts once at the better one`() {
        val repo2 = mock(PlacementCompanyRepository::class.java).also {
            `when`(it.findAll()).thenReturn(listOf(
                DMPlacementCompany("infosys", "2026-27", "Infosys", selections = listOf(
                    PlacementSelection(studentId = "202303010", name = "Zeel", kind = "Campus", ctc = "7", ctcLpa = 7.0),
                    PlacementSelection(studentId = "202301001", name = "A", kind = "Campus", ctc = "7", ctcLpa = 7.0)
                ), selectedCount = 2),
                DMPlacementCompany("juspay", "2026-27", "JusPay", selections = listOf(
                    PlacementSelection(studentId = "202303010", name = "Zeel", kind = "Campus", ctc = "27", ctcLpa = 27.0)
                ), selectedCount = 1)
            ))
        }
        val s = PlacementQueryAppAction(repo2, mock(StudentRepositoryAppAction::class.java), com.attendanceio.api.application.placement.PlacementExperienceQueryAppAction(mock(com.attendanceio.api.repository.college.PlacementExperienceRepository::class.java))).summary()
        assertEquals(2, s.offers)
        assertEquals(3, s.allOffers)
        assertEquals(2, s.studentsSelected)
        assertEquals(17.0, s.averageCtcLpa)
        assertEquals(27.0, s.highestCtcLpa)
    }

    @Test
    fun `companies by month average the packages of companies whose B Tech registration opened that month`() {
        fun drive(start: String?, openFor: String, vararg ctc: Double?) = PlacementDrive(
            eventId = 1, title = "x", registrationStart = start, openFor = listOf(openFor),
            profiles = ctc.map { PlacementProfile(ugCtcMin = it) }
        )
        fun company(id: String, minLpa: Double?, vararg drives: PlacementDrive) =
            DMPlacementCompany(id, "2026-27", id, minCtcLpa = minLpa, drives = drives.toList())
        val repo2 = mock(PlacementCompanyRepository::class.java).also {
            `when`(it.findAll()).thenReturn(listOf(
                // Two roles: the lower package; a second drive later stays in the first month
                company("a", 12.0, drive("2026-07-10T10:00:00+05:30", "BTech", 12.0, 25.0), drive("2026-09-01T10:00:00+05:30", "BTech", 30.0)),
                company("b", 20.0, drive("2026-07-20T10:00:00+05:30", "BTechMnC", 20.0)),
                // Package known only at company level
                company("c", 8.5, drive("2026-08-02T10:00:00+05:30", "BTech", null)),
                // Not counted: master's only, no package, PPO-only (no drive)
                company("d", 50.0, drive("2026-08-02T10:00:00+05:30", "MTech", null)),
                company("e", null, drive("2026-08-02T10:00:00+05:30", "BTech", null)),
                company("google", 53.0)
            ))
        }
        val s = PlacementQueryAppAction(repo2, mock(StudentRepositoryAppAction::class.java), com.attendanceio.api.application.placement.PlacementExperienceQueryAppAction(mock(com.attendanceio.api.repository.college.PlacementExperienceRepository::class.java))).summary()
        assertEquals(listOf(PlacementMonth("2026-07", 2, 16.0), PlacementMonth("2026-08", 1, 8.5)), s.companiesByMonth)
        assertEquals(13.5, s.averageCompanyCtcLpa)
    }

    @Test
    fun `placed by month counts campus offers from the first drive's month, each student once at the best offer`() {
        fun sel(id: String, ctc: Double?, on: String, kind: String = "Campus") =
            PlacementSelection(studentId = id, name = id, kind = kind, ctc = ctc?.toString(), ctcLpa = ctc, announcedOn = on)
        val drive = PlacementDrive(
            eventId = 1, title = "x", registrationStart = "2026-07-05T10:00:00+05:30", openFor = listOf("BTech"),
            profiles = listOf(PlacementProfile(ugCtcMin = 20.0))
        )
        val repo2 = mock(PlacementCompanyRepository::class.java).also {
            `when`(it.findAll()).thenReturn(listOf(
                // Before the first drive: "b" only has this one, "a" has a better offer later
                DMPlacementCompany("infosys", "2026-27", "Infosys", selections = listOf(sel("a", 7.0, "2026-06-24"), sel("b", 7.0, "2026-06-24"))),
                DMPlacementCompany("x", "2026-27", "X", drives = listOf(drive), selections = listOf(sel("a", 20.0, "2026-07-20"), sel("c", 10.0, "2026-07-21"), sel("d", null, "2026-07-21"))),
                DMPlacementCompany("y", "2026-27", "Y", selections = listOf(sel("e", null, "2026-08-01"))),
                DMPlacementCompany("google", "2026-27", "Google", selections = listOf(sel("f", 53.0, "2026-07-30", "PPO")))
            ))
        }
        val s = PlacementQueryAppAction(repo2, mock(StudentRepositoryAppAction::class.java), com.attendanceio.api.application.placement.PlacementExperienceQueryAppAction(mock(com.attendanceio.api.repository.college.PlacementExperienceRepository::class.java))).summary()
        assertEquals(listOf(PlacementPlacedMonth("2026-07", 3, 15.0), PlacementPlacedMonth("2026-08", 1, null)), s.placedByMonth)
        assertEquals(15.0, s.averagePlacedByMonthCtcLpa)
    }

    @Test
    fun `master's selections show on the card but never change the B Tech numbers`() {
        val btech = PlacementSelection(studentId = "202301901", name = "A", kind = "Campus", ctcLpa = 10.0)
        fun pg(id: String) = PlacementSelection(studentId = id, name = id, kind = "Campus", ctcLpa = 40.0)
        val mtechOnly = PlacementDrive(eventId = 2, title = "y", openFor = listOf("MTech"), profiles = listOf(PlacementProfile(pgCtcMin = 14.0, pgCtcMax = 18.0)))
        val repo2 = mock(PlacementCompanyRepository::class.java).also {
            `when`(it.findAll()).thenReturn(listOf(
                DMPlacementCompany("x", "2026-27", "X", onPortal = true, selections = listOf(btech), selectedCount = 1, mastersSelections = listOf(pg("202511901"), pg("202511902"), pg("202512901"), pg("202519901"))),
                DMPlacementCompany("y", "2026-27", "Y", onPortal = true, resultDeclared = true, drives = listOf(mtechOnly), mastersSelections = listOf(pg("202511903")))
            ))
        }
        val q = PlacementQueryAppAction(repo2, mock(StudentRepositoryAppAction::class.java), PlacementExperienceQueryAppAction(mock(com.attendanceio.api.repository.college.PlacementExperienceRepository::class.java)))
        val list = q.list()
        assertEquals(listOf<Any?>(1, 10.0, 10.0, 1, 0), list.summary.run { listOf(studentsSelected, averageCtcLpa, highestCtcLpa, companiesOnPortal, companiesWithNoSelection) })
        val cards = list.companies.associateBy { it.id }
        assertEquals(mapOf("M.Tech" to 2, "M.Sc IT" to 1, "Master's" to 1), cards.getValue("x").mastersSelected)
        assertEquals(1, cards.getValue("x").selectedCount)
        assertEquals(14.0 to 18.0, cards.getValue("y").run { minPgCtcLpa to maxPgCtcLpa })
        assertEquals("X", q.bestOffers(listOf("202511901")).getValue("202511901").company)
    }

    @Test
    fun `list cards carry the selected students`() {
        val cards = action.list().companies.associateBy { it.id }
        assertEquals(listOf("c", "d"), cards.getValue("tekion").students.map { it.name })
        assertEquals(listOf("a", "b"), cards.getValue("google").students.map { it.id })
    }
}

class PlacementInsightsTest {
    private fun drive(month: String, type: String, lpa: Double?, location: String?) = PlacementDrive(
        eventId = month.hashCode(), title = "t", offerType = type, location = location, openFor = listOf("BTech"),
        registrationStart = "$month-05T10:00:00+05:30", profiles = listOf(PlacementProfile(ugCtcMin = lpa))
    )

    private val companies = listOf(
        DMPlacementCompany("a", "2026-27", "A", drives = listOf(drive("2026-08", "Internship", 5.0, "BENGALURU, Karnataka")),
            selections = listOf(PlacementSelection(studentId = "1", kind = "Campus", ctcLpa = 5.0, announcedOn = "2026-08-20")), selectedCount = 1, resultDeclared = true),
        DMPlacementCompany("b", "2026-27", "B", drives = listOf(drive("2026-08", "Job, Internship", 22.0, "Bangalore")), resultDeclared = true),
        DMPlacementCompany("c", "2026-27", "C", drives = listOf(drive("2026-09", "Job", null, "Ahmedabad"))),
        DMPlacementCompany("g", "2026-27", "G", selections = listOf(
            PlacementSelection(studentId = "1", kind = "PPO", ctcLpa = 30.0, announcedOn = "2026-09-01"),
            PlacementSelection(studentId = "2", kind = "PPO", ctcLpa = 12.0, announcedOn = "2026-09-02")
        ), selectedCount = 2)
    )
    private val repo = mock(PlacementCompanyRepository::class.java).also { `when`(it.findAll()).thenReturn(companies) }
    private val action = PlacementQueryAppAction(repo, mock(StudentRepositoryAppAction::class.java), PlacementExperienceQueryAppAction(mock(com.attendanceio.api.repository.college.PlacementExperienceRepository::class.java)))

    @Test
    fun `companies are grouped by the month their first drive opened`() {
        val i = action.insights()
        val aug = i.companiesByMonth.first { it.month == "2026-08" }
        assertEquals(2, aug.companies)
        assertEquals(13.5, aug.averageCtcLpa)
        assertEquals(1 to 1, aug.internship to aug.internshipAndJob)
        assertEquals(listOf(1, 0, 0, 1), listOf(aug.under6, aug.from6To10, aug.from10To20, aug.from20))
        assertEquals(Triple(1, 1, 0), Triple(aug.selected, aug.noneSelected, aug.awaiting))
        val sep = i.companiesByMonth.first { it.month == "2026-09" }
        assertEquals(1 to null, sep.job to sep.averageCtcLpa)
        assertEquals(1, sep.packageUnknown + sep.awaiting - 1)
    }

    @Test
    fun `offers by month split campus and PPO, bands count each student once at their best`() {
        val i = action.insights()
        assertEquals(listOf(Triple("2026-08", 1, 0), Triple("2026-09", 0, 2)), i.offersByMonth.map { Triple(it.month, it.campus, it.ppo) })
        assertEquals(mapOf("Under 6" to 0, "6–10" to 0, "10–15" to 1, "15–25" to 0, "25+" to 1), i.packageBands.associate { it.label to it.students })
        assertEquals(listOf("Bengaluru" to 2, "Ahmedabad" to 1), i.locations.map { it.city to it.companies })
    }
}
