package com.attendanceio.api.application.subject

import com.attendanceio.api.application.subject.actions.AcademicCalendar
import com.attendanceio.api.application.subject.actions.GetBatchAnalysisAppAction
import com.attendanceio.api.repository.attendance.InstituteAttendanceRepositoryAppAction
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import kotlin.test.assertEquals

class GetBatchAnalysisAppActionTest {
    private val repository = mock(InstituteAttendanceRepositoryAppAction::class.java)
    private val year = AcademicCalendar.startYear()

    private fun analyse(vararg rows: Pair<String, Double>) = run {
        `when`(repository.getStudentOverallAttendance()).thenReturn(rows.map { arrayOf<Any>(it.first, it.second) })
        GetBatchAnalysisAppAction(repository).execute()
    }

    @Test
    fun `each degree gets its own batches and B Tech stays as older apps expect it`() {
        val result = analyse("${year}01" to 80.0, "${year}05" to 60.0, "${year}31" to 90.0, "${year}32" to 50.0, "${year - 1}12" to 70.0, "${year}11" to 40.0)

        assertEquals(listOf("B.Tech", "BS-MS", "M.Sc", "M.Tech"), result.degrees.map { it.name })
        assertEquals(result.degrees[0].batches, result.batches)
        assertEquals(70.0, result.batches.single().stats.averageAttendance)
        val bsms = result.degrees[1].batches.single()
        assertEquals(listOf("DS & AI", "IT"), bsms.branches.map { it.label })
        assertEquals(70.0, bsms.stats.averageAttendance)
        assertEquals(2, result.degrees[2].batches.single().yearOfStudy)
    }

    @Test
    fun `PhD, extended students and degrees without data are left out`() {
        val result = analyse("${year}01" to 80.0, "${year}21" to 10.0, "${year - 2}12" to 10.0, "${year - 4}01" to 10.0)

        assertEquals(listOf("B.Tech"), result.degrees.map { it.name })
        assertEquals(1, result.batches.single().stats.students)
    }
}
