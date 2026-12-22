package com.attendanceio.api.service

import com.attendanceio.api.application.placement.PlacementNotificationText
import com.attendanceio.api.application.placement.PlacementQueryAppAction
import com.attendanceio.api.application.placement.PlacementUpdates
import com.attendanceio.api.model.college.DMPlacementCompany
import com.attendanceio.api.model.college.PlacementDrive
import com.attendanceio.api.model.college.PlacementEvent
import com.attendanceio.api.model.college.PlacementProfile
import com.attendanceio.api.model.college.PlacementSelection
import com.attendanceio.api.model.college.PlacementShortlist
import com.attendanceio.api.model.college.PlacementShortlistStudent
import com.attendanceio.api.model.student.DMStudent
import com.attendanceio.api.repository.placement.PlacementAnnouncedRepository
import com.attendanceio.api.repository.student.StudentRepositoryAppAction
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when`
import java.time.LocalDateTime
import kotlin.test.assertEquals

class PlacementNotificationServiceTest {
    private val now = LocalDateTime.of(2026, 12, 22, 21, 15)
    private fun co(id: String, name: String = id) = DMPlacementCompany(id, "2026-27", name)
    private fun result(id: String, name: String = id) = co(id, name).copy(resultOn = "2026-12-22")
    private fun text(c: DMPlacementCompany) = PlacementNotificationText.forCompany(c, PlacementUpdates.of(c, now.toLocalDate()))

    private class Fixture(vararg companies: DMPlacementCompany, enabled: Boolean = true, noted: Set<String> = setOf("old")) {
        val claimed = noted.toMutableSet()
        val fcm: FcmNotificationService = mock(FcmNotificationService::class.java)
        val service: PlacementNotificationService

        init {
            val placements = mock(PlacementQueryAppAction::class.java)
            `when`(placements.all()).thenReturn(companies.toList())
            val announced = mock(PlacementAnnouncedRepository::class.java) { call ->
                when (call.method.name) {
                    "count" -> claimed.size.toLong()
                    "claim" -> if (claimed.add("${call.arguments[0]}|${call.arguments[1]}")) 1 else 0
                    else -> null
                }
            }
            val students = mock(StudentRepositoryAppAction::class.java)
            fun s(mail: String, token: String?, on: Boolean = true) = DMStudent().apply { email = mail; fcmToken = token; placementNotificationsEnabled = on }
            `when`(students.findAllWithFcmToken()).thenReturn(
                listOf(s("a@dau.ac.in", "A"), s("off@dau.ac.in", "OFF", on = false), s("x@gmail.com", "OUTSIDE"), s("b@dau.ac.in", ""), s("c@dau.ac.in", "A"))
            )
            service = PlacementNotificationService(placements, announced, students, fcm, enabled)
        }
    }

    @Test
    fun `a new result goes once, only to DAU students who keep it on`() {
        val f = Fixture(result("x", "InnovateMR"))
        f.service.announce(now)
        f.service.announce(now)
        verify(f.fcm).sendToMany(
            listOf("A"), "InnovateMR results are out", "No B.Tech student was selected.",
            mapOf("type" to "placement_update", "route" to "/placements/x")
        )
        verifyNoMoreInteractions(f.fcm)
    }

    @Test
    fun `the first run notes what is there and sends nothing`() {
        val f = Fixture(result("x"), noted = emptySet())
        f.service.announce(now)
        f.service.announce(now)
        assertEquals(1, f.claimed.size)
        verifyNoInteractions(f.fcm)
    }

    @Test
    fun `nothing happens while it is switched off`() {
        val f = Fixture(result("x"), enabled = false)
        f.service.announce(now)
        assertEquals(setOf("old"), f.claimed)
        verifyNoInteractions(f.fcm)
    }

    @Test
    fun `news from many companies becomes one notification`() {
        val f = Fixture(*"ABCDE".map { result(it.lowercase(), "$it") }.toTypedArray())
        f.service.announce(now)
        verify(f.fcm).sendToMany(
            listOf("A"), "5 companies have placement updates", "A, B, C and 2 more",
            mapOf("type" to "placement_update", "route" to "/placements")
        )
        verifyNoMoreInteractions(f.fcm)
    }

    @Test
    fun `the message says what is new, most important first`() {
        val students = List(9) { PlacementShortlistStudent("$it", "Name $it") }
        val m = text(
            co("boa", "Bank of America").copy(
                shortlists = listOf(PlacementShortlist("Interview", sharedOn = "2026-12-21", extended = true, students = students)),
                schedule = listOf(PlacementEvent("interview", "Interviews", "2026-12-23", endDate = "2026-12-24", time = "12:00 PM"))
            )
        )!!
        assertEquals("Bank of America shortlist is out", m.title)
        assertEquals("9 more students shortlisted for interview.", m.body)
        assertEquals("1 B.Tech student selected.", text(co("i").copy(selections = listOf(PlacementSelection(kind = "Campus", announcedOn = "2026-12-22"))))!!.body)
    }

    @Test
    fun `new dates alone never notify, and are not sent later either`() {
        val f = Fixture(co("x").copy(schedule = listOf(PlacementEvent("test", "Online test", "2026-12-23"))))
        f.service.announce(now)
        assertEquals(2, f.claimed.size)
        verifyNoInteractions(f.fcm)
    }

    @Test
    fun `a known company opening registration again never notifies`() {
        val old = PlacementDrive(1, "D", registrationStart = "2026-10-01T10:00:00+05:30")
        val again = PlacementDrive(2, "D", registrationStart = "2026-12-21T10:00:00+05:30")
        val f = Fixture(co("x").copy(drives = listOf(again, old)))
        f.service.announce(now)
        assertEquals(2, f.claimed.size)
        verifyNoInteractions(f.fcm)
    }

    @Test
    fun `a new company gives its CTC and stipend, and no deadline`() {
        fun body(vararg profiles: PlacementProfile): String {
            val drive = PlacementDrive(1, "D", registrationStart = "2026-12-21T17:20:00+05:30", registrationEnd = "2026-12-22T09:00:00+05:30", profiles = profiles.toList())
            val m = text(co("d", "CRED").copy(drives = listOf(drive)))!!
            assertEquals("New company: CRED", m.title)
            return m.body
        }
        fun p(low: Double?, high: Double?, stipend: String?) = PlacementProfile(ugCtcMin = low, ugCtcMax = high, stipend = stipend)
        assertEquals("CTC ₹24 LPA · Stipend ₹50,000–1,00,000/month", body(p(24.0, 24.0, "50,000 - 1,00,000 per month")))
        assertEquals("Stipend ₹15,000–30,000/month", body(p(null, null, "₹15,000 to ₹30,000 per month"), p(null, null, "₹15,000 to ₹30,000 per month")))
        assertEquals("CTC ₹5.5–6.5 LPA · Stipend ₹5,000/month", body(p(5.5, 6.5, "5,000 per month (fixed) + 2,000 per month (variable)"), p(6.0, 6.5, "5,000 per month (fixed)")))
        assertEquals("CTC ₹21.36 LPA", body(p(21.36, 21.36, "0")))
        assertEquals("Stipend ₹10-15k/month", body(p(null, null, "10-15k")))
        assertEquals("Stipend ₹1,00,000/month", body(p(null, null, "100000")))
        assertEquals("CTC ₹9 LPA (PG)", body(PlacementProfile(pgCtcMin = 9.0, pgCtcMax = 9.0)))
        assertEquals("Tap to see the roles and who can apply.", body())
    }
}
