package com.attendanceio.api.application.placement.mail

import com.attendanceio.api.model.college.DMPlacementCompany
import com.attendanceio.api.model.college.PlacementDrive
import com.attendanceio.api.model.college.PlacementEvent
import com.attendanceio.api.model.college.PlacementProfile
import com.attendanceio.api.model.placement.PlacementMailUpdate
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Mails shaped like the placement cell's, with made-up students. */
class PlacementMailReaderTest {
    private val day = LocalDate.of(2026, 12, 22)
    private val acme = DMPlacementCompany(
        "acme-technologies-llp", "2026-27", "Acme Technologies LLP",
        drives = listOf(PlacementDrive(1, "Acme Technologies LLP", offerType = "Internship", profiles = listOf(PlacementProfile("Engineer", ugPackage = "4 - 5.25", ugCtcMin = 4.0, ugCtcMax = 5.25, stipend = "15,000 per month"))))
    )
    private val names = mapOf("202301901" to "Asha Mehta", "202301902" to "Ravi Kumar Shah")
    private val reader = PlacementMailReader(listOf(acme)) { names.filterKeys(it::contains) }

    @Test
    fun `a results table keeps B-Tech and master's students apart`() {
        val body = MailText.own(
            "<div>Hello Everyone,<br><br>PFB the students selected for<b> Acme</b>.</div><table><tr><td>Sr. No</td><td>Student ID</td><td>Name</td><td>Profile</td></tr>" +
                "<tr><td>1</td><td>202301901</td><td><p>Asha\nMehta</p></td><td>Engineer</td></tr><tr><td>2</td><td>202512999</td><td>Some Master</td><td>Engineer</td></tr></table><div>Congratulations", null
        )
        val r = reader.read("[Acme Technologies] Results", body, day)
        assertTrue(r.ready, r.notes.toString())
        assertEquals("acme-technologies-llp", r.update.companyId)
        val s = r.update.selections.single()
        assertEquals(listOf("202301901", "Asha Mehta", "Engineer", "4 - 5.25", "Campus"), listOf(s.studentId, s.name, s.role, s.ctc, s.kind))
        assertEquals(4.0, s.ctcLpa)
        assertEquals("2026-12-22", r.update.resultOn)
        // The drive gave no PG package, so the UG one is not passed off as theirs
        val m = r.update.mastersSelections.single()
        assertEquals(listOf("202512999", "M.Sc IT (2025 batch)", null), listOf(m.studentId, m.programme, m.ctc))
    }

    @Test
    fun `an M-Tech only result and shortlist are kept, and the B-Tech count stays zero`() {
        val r = reader.read("[Acme] Results", "1 202511901 Mira Rao", day)
        assertTrue(r.ready, r.notes.toString())
        assertEquals("M.Tech (2025 batch)", r.update.mastersSelections.single().programme)
        val once = PlacementMailUpdates.apply(listOf(acme), r.update)
        assertEquals(once, PlacementMailUpdates.apply(once, r.update))
        assertTrue(PlacementMailUpdates.shown(once, r.update))
        assertEquals(listOf(0, 1), once.single().let { listOf(it.selectedCount, it.mastersSelections.size) })
        val l = reader.read("[Acme] Interview Shortlist", "1 202511901 Mira Rao", day)
        assertTrue(l.ready, l.notes.toString())
        assertEquals(listOf(0, 1), l.update.shortlist!!.let { listOf(it.students.size, it.masters.size) })
        // Another batch is neither
        assertFalse(reader.read("[Acme] Results", "1 202401901 Some One", day).ready)
    }

    @Test
    fun `nobody selected is a result, a result mail without names is not usable`() {
        val none = reader.read("[Acme Tech] Results", "Hello Everyone,\nThis is to inform you that unfortunately, no one has been selected for Acme.", day)
        assertTrue(none.ready)
        assertEquals("The placement cell announced that no one was selected.", none.update.resultNote)
        assertFalse(reader.read("[Acme Tech] Results", "PFA the results.", day, unread = listOf("list.pdf")).ready)
    }

    @Test
    fun `a wrong roll number next to a name is pointed out`() {
        val r = reader.read("[Acme] Results", "Selected:\n1 202301902 Asha Mehta\n2 202301901 Asha Mehta", day)
        assertEquals(1, r.notes.count { it.startsWith("Check 202301902") })
    }

    @Test
    fun `run-together text and the quoted earlier mail`() {
        val body = MailText.own(null, "PFB the extended interim results for *Acme*.\n\n*Sr. No.Student IDName1202301901Asha Mehta2202511999Some One*\nCongratulations\n\nOn Thu, Dec 10, 2026 at 7:31 PM SPC <spc@dau.ac.in> wrote:\n\n> 1202301902Ravi Shah")
        val r = reader.read("Re: [Acme] Interim Results", body, day)
        assertEquals(listOf("202301901" to "Asha Mehta"), r.update.selections.map { it.studentId to it.name })
        assertTrue(r.notes.any { "interim" in it })
    }

    @Test
    fun `a shortlist with its interview`() {
        val body = "Hello Everyone,\nPFB the shortlist and tentative schedule for the further process of\nAcme.\nInterviews:\nDate: 23rd December (Tomorrow)\nTime: 1:30 PM onwards\nVenue: Any convenient location\n" +
            "Sr. No. | Student ID | Name\n1 | 202301901 | ASHA MEHTA\n2 | 202512032 | Some Master"
        val r = reader.read("[Acme Technologies] Tentative Schedule & Shortlist", body, day)
        assertTrue(r.ready, r.notes.toString())
        assertEquals(PlacementEvent("interview", "Interviews", "2026-12-23", time = "1:30 PM"), r.update.events.single())
        val l = r.update.shortlist!!
        assertEquals(listOf("Interview", 1, "Asha Mehta"), listOf(l.round, l.others, l.students.single().name))
        assertFalse(l.extended)
        assertEquals(emptyList(), r.notes)
    }

    @Test
    fun `a corrected schedule with a weekday that doesn't match`() {
        val body = "Hello Everyone,\nPFB the updated tentative schedule for the process of Acme.\nOnline Assessment:\nDate: 22nd December, 2026 (Friday)\nTime: 9:15 A.M\nVenue: LT-1\nInterviews:\nDate: Will be shared later.\nTime: Will be shared later"
        val r = reader.read("Re: [Acme (Phase 2)] Tentative Schedule", body, LocalDate.of(2026, 12, 17))
        assertEquals("SCHEDULE", r.kind)
        assertEquals(PlacementEvent("test", "Online test", "2026-12-22", time = "9:15 AM", venue = "LT-1"), r.update.events.single())
        assertTrue(r.update.movesEvents)
        assertContains(r.notes.single(), "is a Tuesday")
    }

    @Test
    fun `a registration mail becomes a new company`() {
        val body = "Dear Students,Upcoming placement drive of the company Nova.tech is\nscheduled on 2026-00-00 00:00:00Details of the drive: Registration Starts on : 2026-12-22 16:55:00 Registration\nEnds on : 2026-12-23 09:00:00 Offer Type : Internship Category : A Open for\n: BTech, BTechMnC, MTech Posting\nLocation(s) : Ahmedabad UG Criteria : 7UG Criteria : 7PG Criteria :\nNoneCompany Profile Details: Profile 1 Name: Full stack developer\nDescription: Stipend:&nbsp;?15,000 to ?30,000 per month (depends)Skills required: Python UG Package(LPA): 4 - 5.25 PG Package(LPA): 4 -\n5.25 " +
            "Profile 2 Name: Tester\nDescription: Stipend: 50,000 per monthVacancy: 01 UG Package(LPA): 24 PG Package(LPA): 24The job description files are attached"
        val r = reader.read("Registration is open for Nova.tech ", MailText.own(null, body), day)
        assertTrue(r.ready, r.notes.toString())
        val d = r.update.drive!!
        assertEquals("nova-tech", r.update.companyId)
        assertEquals(listOf("2026-12-22T16:55:00+05:30", "2026-12-23T09:00:00+05:30", null, "Internship", "A", "Ahmedabad", 7.0, null), listOf(d.registrationStart, d.registrationEnd, d.driveDate, d.offerType, d.category, d.location, d.ugCpi, d.pgCpi))
        assertEquals(listOf("BTech", "BTechMnC", "MTech"), d.openFor)
        assertEquals(listOf("Full stack developer", "Tester"), d.profiles.map { it.name })
        assertEquals(listOf("₹15,000 to ₹30,000 per month", "50,000 per month"), d.profiles.map { it.stipend })
        assertEquals(listOf(4.0 to 5.25, 24.0 to 24.0), d.profiles.map { it.ugCtcMin to it.ugCtcMax })
        val pg = reader.read("Registration is open for X", body.replace("BTech, BTechMnC, ", ""), day)
        assertTrue(pg.ready && !pg.ignore, pg.notes.toString())
        assertEquals(listOf("M.Tech"), pg.update.drive!!.openForLabels)
    }

    @Test
    fun `reports and events are left alone, a reply on a registration needs a person`() {
        assertTrue(reader.read("Re: [Placements] Weekly Report", "PFA the report", day).ignore)
        assertTrue(reader.read("Library timings", "x", day).ignore)
        val r = reader.read("Re: Registration is open for Acme", "The updated ctc for this role is 6 LPA.", day)
        assertEquals("OTHER", r.kind)
        assertFalse(r.ready || r.ignore)
        assertEquals("Acme Technologies LLP", r.update.companyName)
    }

    @Test
    fun `an attached sheet with whole numbers written as decimals`() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            fun put(n: String, s: String) { z.putNextEntry(ZipEntry(n)); z.write(s.toByteArray()); z.closeEntry() }
            put("xl/worksheets/sheet1.xml", """<worksheet xmlns="x"><sheetData><row><c r="A1" t="s"><v>0</v></c><c r="C1" t="s"><v>1</v></c></row><row><c r="A2"><v>2.02301901E8</v></c><c r="C2" t="inlineStr"><is><t>Asha Mehta</t></is></c></row></sheetData></worksheet>""")
            put("xl/sharedStrings.xml", """<sst xmlns="x"><si><t>Student ID</t></si><si><r><t>Full </t></r><r><t>Name</t></r></si></sst>""")
        }
        val rows = MailText.sheetRows(out.toByteArray())
        assertEquals(listOf(listOf("Student ID", "", "Full Name"), listOf("202301901", "", "Asha Mehta")), rows)
        val r = reader.read("[Acme] Extended OA Shortlist", "PFA the extended shortlist.", day, rows)
        assertEquals(listOf("Online test", true, "Asha Mehta"), r.update.shortlist!!.let { listOf(it.round, it.extended, it.students.single().name) })
    }

    @Test
    fun `an approved update is added once, and a moved event replaces the old one`() {
        val old = acme.copy(schedule = listOf(PlacementEvent("test", "Online test", "2026-12-22")))
        val u = reader.read("[Acme] Results", "1 202301901 Asha Mehta", day).update.copy(events = listOf(PlacementEvent("test", "Online test", "2026-12-24")), movesEvents = true)
        val once = PlacementMailUpdates.apply(listOf(old), u)
        assertEquals(once, PlacementMailUpdates.apply(once, u))
        val c = once.single()
        assertEquals(listOf<Any?>(1, true, null, listOf("2026-12-24")), listOf(c.selectedCount, c.resultDeclared, c.resultNote, c.schedule.map { it.date }))
        val drive = PlacementMailUpdate("nova", "Nova", drive = PlacementDrive(9, "Nova", registrationStart = "2026-12-22T10:00:00+05:30", openForLabels = listOf("B.Tech")))
        assertEquals(listOf("acme-technologies-llp", "nova"), PlacementMailUpdates.apply(listOf(acme), drive).map { it.id })
        assertEquals(1, PlacementMailUpdates.apply(listOf(acme), PlacementMailUpdate("gone", resultOn = "2026-12-22")).size)
    }

    @Test
    fun `no student, address or signature goes to Gemini`() {
        val t = PlacementMailAi.withoutPeople("Test on 24th December\n1 202301901 Asha Mehta\nCall +91 98765 43210 or mail a@b.in\nRegards,\nSome Member")
        assertEquals("Test on 24th December\nCall  or mail ", t)
        assertNull(MailDates.problem("23rd December (Tomorrow)", LocalDate.of(2026, 12, 23), day))
    }
}
