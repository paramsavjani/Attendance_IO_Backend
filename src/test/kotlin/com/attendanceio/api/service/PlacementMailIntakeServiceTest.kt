package com.attendanceio.api.service

import com.attendanceio.api.application.placement.PlacementQueryAppAction
import com.attendanceio.api.application.placement.mail.PlacementMailAi
import com.attendanceio.api.application.placement.mail.PlacementMailUpdates
import com.attendanceio.api.model.college.DMPlacementCompany
import com.attendanceio.api.model.college.PlacementEvent
import com.attendanceio.api.model.college.PlacementSelection
import com.attendanceio.api.model.placement.DMPlacementMail
import com.attendanceio.api.model.placement.PlacementMailRequest
import com.attendanceio.api.repository.placement.PlacementMailRepository
import com.attendanceio.api.repository.student.StudentRepositoryAppAction
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import tools.jackson.databind.json.JsonMapper
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A mail from arrival to the placements list, with the JSON mapper the running app has. */
class PlacementMailIntakeServiceTest {
    private val stored = mutableListOf<DMPlacementMail>()
    private val repo = mock(PlacementMailRepository::class.java).also { r ->
        `when`(r.save(any(DMPlacementMail::class.java))).thenAnswer { i ->
            (i.arguments[0] as DMPlacementMail).also { if (it.id == null) { it.id = stored.size + 1L; stored += it } }
        }
        `when`(r.existsByMessageId(anyString())).thenAnswer { i -> stored.any { it.messageId == i.arguments[0] } }
        `when`(r.findByStatusAndImportedAtIsNullOrderByReceivedAtAsc("APPROVED")).thenAnswer { stored.filter { it.status == "APPROVED" } }
    }
    private val acme = DMPlacementCompany(
        "acme", "2026-27", "Acme", resultDeclared = true, selections = listOf(PlacementSelection(studentId = "202301901", name = "Asha Mehta", kind = "Campus")),
        schedule = listOf(PlacementEvent("test", "Online test", "2026-12-24", time = "9:15 AM"))
    )
    private val fcm = mock(FcmNotificationService::class.java)

    private fun run(auto: Boolean = false, test: (PlacementMailIntakeService, PlacementMailUpdates) -> Unit) {
        ApplicationContextRunner().withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration::class.java)).run { ctx ->
            val json = ctx.getBean(JsonMapper::class.java)
            val placements = mock(PlacementQueryAppAction::class.java).also { `when`(it.all()).thenReturn(listOf(acme)) }
            test(PlacementMailIntakeService(repo, placements, mock(StudentRepositoryAppAction::class.java), mock(PlacementMailAi::class.java), fcm, json, "", auto), PlacementMailUpdates(repo, json))
        }
    }

    private fun mail(id: String, from: String, subject: String, text: String) = PlacementMailRequest(id, from, subject, 1_797_940_000_000, text = text)

    @Test
    fun `a new company is shown only after approval`() = run { intake, updates ->
        val m = mail("m1", "Placement <placement_website@dau.ac.in>", "Registration is open for Nova.tech", "Registration Starts on : 2026-12-22 16:55:00 Registration\nEnds on : 2026-12-23 09:00:00 Offer Type : Internship Category : A Open for\n: BTech Posting\nLocation(s) : Ahmedabad UG Criteria : 7PG Criteria :\nNoneCompany Profile Details: Profile 1 Name: Developer\nDescription: Stipend: 15,000 per month UG Package(LPA): 4 - 5.25 PG Package(LPA): 4 -\n5.25")
        assertEquals("PENDING", intake.take(m))
        assertEquals("KNOWN", intake.take(m))
        val saved = stored.single()
        assertTrue(saved.ready, saved.notes)
        assertEquals(listOf(acme), updates.addTo(listOf(acme)))
        saved.status = "APPROVED"
        val nova = updates.addTo(listOf(acme)).last()
        assertEquals(listOf("Nova.tech", 20_000_001, 4.0), listOf(nova.name, nova.drives.single().eventId, nova.minCtcLpa))
        verifyNoInteractions(fcm)
    }

    @Test
    fun `what the app already shows doesn't wait, a changed time does`() = run { intake, _ ->
        fun test(time: String) = "PFB the schedule of Acme.\nOnline Assessment:\nDate: 24th December, 2026\nTime: $time"
        assertEquals("IGNORED", intake.take(mail("k1", "spc@dau.ac.in", "[Acme] Results", "1 202301901 Asha Mehta")))
        assertEquals("IGNORED", intake.take(mail("k2", "spc@dau.ac.in", "[Acme] Tentative Schedule", test("9:15 AM"))))
        assertEquals("PENDING", intake.take(mail("k3", "spc@dau.ac.in", "[Acme] Tentative Schedule", test("10:30 AM"))))
        assertEquals("PENDING", intake.take(mail("k4", "spc@dau.ac.in", "[Acme] Results", "1 202301902 Ravi Shah")))
        assertEquals("PENDING", intake.take(mail("k5", "spc@dau.ac.in", "[Acme] Results", "PFA the results.")))
    }

    @Test
    fun `with auto-approve on, only what was read without doubt is published`() = run(auto = true) { intake, updates ->
        assertEquals("APPROVED", intake.take(mail("a1", "spc@dau.ac.in", "[Acme] Results", "1 202301902 Ravi Shah")))
        assertEquals(2, updates.addTo(listOf(acme)).single().selections.size)
        assertEquals("PENDING", intake.take(mail("a2", "spc@dau.ac.in", "[Acme] Results", "PFA the results.")))
        val wrongDay = "PFB the schedule of Acme.\nOnline Assessment:\nDate: 24th December, 2026 (Monday)\nTime: 10:30 AM"
        assertEquals("PENDING", intake.take(mail("a3", "spc@dau.ac.in", "[Acme] Tentative Schedule", wrongDay)))
        assertTrue(stored.last().ready)
        assertEquals("PENDING", intake.take(mail("a4", "spc@dau.ac.in", "[Acme Corporation Global] Results", "1 202301903 Neel Trivedi")))
        assertEquals("APPROVED", intake.take(mail("a5", "placement_website@dau.ac.in", "Registration is open for Nova.tech", "Registration Starts on : 2026-12-22 16:55:00 Registration\nEnds on : 2026-12-23 09:00:00 Offer Type : Internship Category : A Open for\n: BTech Posting\nLocation(s) : Ahmedabad UG Criteria : 7PG Criteria :\nNoneCompany Profile Details: Profile 1 Name: Developer\nDescription: Stipend: 15,000 per month UG Package(LPA): None PG Package(LPA): None")))
        assertEquals(20_000_005, updates.addTo(listOf(acme)).last().drives.single().eventId)
    }

    @Test
    fun `only the placement cell's mails are taken`() = run { intake, _ ->
        for (from in listOf("spc@dau.ac.in <x@evil.example>", "x@dau.ac.in", "\"a\" <spc@dau.ac.in.evil.example>"))
            assertEquals("REFUSED", intake.take(mail("m2", from, "[Acme] Results", "1 202301901 Asha Mehta")))
        assertTrue(stored.isEmpty())
    }

    @Test
    fun `an unclear mail waits but can't be approved`() = run { intake, _ ->
        assertEquals("PENDING", intake.take(mail("m3", "spc@dau.ac.in", "Re: Registration is open for Acme", "The updated ctc is 6 LPA.")))
        assertFalse(stored.single().ready)
    }
}
