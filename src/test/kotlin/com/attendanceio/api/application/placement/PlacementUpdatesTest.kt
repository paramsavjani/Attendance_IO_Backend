package com.attendanceio.api.application.placement

import com.attendanceio.api.model.college.DMPlacementCompany
import com.attendanceio.api.model.college.PlacementDrive
import com.attendanceio.api.model.college.PlacementEvent
import com.attendanceio.api.model.college.PlacementSelection
import com.attendanceio.api.model.college.PlacementShortlist
import com.attendanceio.api.model.placement.DMPlacementSeen
import com.attendanceio.api.repository.placement.PlacementSeenRepository
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when`
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class PlacementUpdatesTest {
    private val today = LocalDate.of(2026, 12, 21)
    private fun co(id: String = "x") = DMPlacementCompany(id, "2026-27", id)

    @Test
    fun `the last seven days of drives, shortlists and results count, older ones don't`() {
        val c = co().copy(
            drives = listOf(PlacementDrive(1, "A", registrationStart = "2026-12-15T10:00:00+05:30"), PlacementDrive(2, "B", registrationStart = "2026-12-14T10:00:00+05:30")),
            shortlists = listOf(PlacementShortlist("Interview", sharedOn = "2026-12-20"), PlacementShortlist("Online test", sharedOn = "2026-12-01")),
            selections = listOf(PlacementSelection(kind = "Campus", announcedOn = "2026-12-18"), PlacementSelection(kind = "Campus", announcedOn = "2026-12-18"), PlacementSelection(kind = "PPO", announcedOn = "2026-08-01"))
        )
        assertEquals(setOf("drive:1", "shortlist:2026-12-20:Interview::false:false:0", "result:2026-12-18:2"), PlacementUpdates.keys(c, today))
    }

    @Test
    fun `a result with nobody selected counts once`() {
        assertEquals(setOf("result:2026-12-20:0"), PlacementUpdates.keys(co().copy(resultOn = "2026-12-20"), today))
    }

    @Test
    fun `events count until they are over and again when they move`() {
        val test = PlacementEvent("test", "Online test", "2026-12-22", time = "9:15 AM")
        val over = PlacementEvent("talk", "Talk", "2026-12-20")
        val running = PlacementEvent("interview", "Interviews", "2026-12-20", endDate = "2026-12-21")
        val keys = PlacementUpdates.keys(co().copy(schedule = listOf(test, over, running)), today)
        assertEquals(2, keys.size)
        assertNotEquals(keys, PlacementUpdates.keys(co().copy(schedule = listOf(test.copy(date = "2026-12-23"), over, running)), today))
    }

    @Test
    fun `each tab clears by itself, and mark all clears the unread companies`() {
        val now = LocalDate.now(ZoneId.of("Asia/Kolkata")).toString()
        val a = co("a").copy(resultOn = now, drives = listOf(PlacementDrive(1, "A", registrationStart = now)))
        val b = co("b").copy(resultOn = now)
        val placements = mock(PlacementQueryAppAction::class.java).also { `when`(it.all()).thenReturn(listOf(a, b, co("quiet"))) }
        val repo = mock(PlacementSeenRepository::class.java)
        val action = PlacementUpdatesAppAction(placements, repo)
        assertEquals(mapOf("a" to mapOf("roles" to 1, "selected" to 1), "b" to mapOf("selected" to 1)), action.unreadByCompany(7))

        action.markSeen(7, "a", "timeline") // nothing new there
        action.markSeen(7, "a", "selected")
        verify(repo, never()).upsert(7, "a", "")
        verify(repo).upsert(7, "a", "result:$now:0")
        val half = DMPlacementSeen().apply { studentId = 7; companyId = "a"; seenKeys = "result:$now:0" }
        `when`(repo.findByStudentId(7)).thenReturn(listOf(half))
        assertEquals(mapOf("roles" to 1), action.unreadByCompany(7)["a"])
        action.markSeen(7, "a", "roles")
        verify(repo).upsert(7, "a", "drive:1\nresult:$now:0")
        action.markSeen(8, "a", null) // an app without tab numbers
        verify(repo).upsert(8, "a", "drive:1\nresult:$now:0")
        val row = DMPlacementSeen().apply { studentId = 7; companyId = "a"; seenKeys = "drive:1\nresult:$now:0" }
        `when`(repo.findByStudentId(7)).thenReturn(listOf(row))
        `when`(repo.findAll()).thenReturn(listOf(row))
        assertEquals(mapOf("b" to mapOf("selected" to 1)), action.unreadByCompany(7))
        assertEquals(mapOf(7L to 1, 8L to 3), action.unreadTotals(listOf(7, 8)))

        org.mockito.Mockito.clearInvocations(repo)
        action.markAllSeen(7)
        verify(repo).findByStudentId(7)
        verify(repo).upsert(7, "b", "result:$now:0")
        verifyNoMoreInteractions(repo)
    }
}
