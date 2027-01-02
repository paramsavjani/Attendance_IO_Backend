package com.attendanceio.api.application.timetable

import com.attendanceio.api.application.timetable.actions.SyncLabsWithSubjectsAppAction
import com.attendanceio.api.model.schedule.DMLabSchedule
import com.attendanceio.api.model.schedule.DMTutorialSchedule
import com.attendanceio.api.model.semester.DMSemester
import com.attendanceio.api.model.student.DMStudent
import com.attendanceio.api.model.subject.DMSubject
import com.attendanceio.api.model.timetable.DMStudentLabTimetable
import com.attendanceio.api.model.timetable.DMStudentTutorialTimetable
import com.attendanceio.api.repository.schedule.LabScheduleRepository
import com.attendanceio.api.repository.schedule.TutorialScheduleRepository
import com.attendanceio.api.repository.timetable.StudentLabTimetableRepository
import com.attendanceio.api.repository.timetable.StudentTutorialTimetableRepository
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import kotlin.test.assertEquals

class SyncLabsWithSubjectsAppActionTest {
    private val savedLabs = mutableListOf<DMStudentLabTimetable>()
    private val savedTutorials = mutableListOf<DMStudentTutorialTimetable>()
    private val labSchedules = mock(LabScheduleRepository::class.java)
    private val tutorialSchedules = mock(TutorialScheduleRepository::class.java)
    private val labs = mock(StudentLabTimetableRepository::class.java) { call ->
        if (call.method.name == "saveAll") (call.arguments[0] as Iterable<*>).toList().also { rows -> rows.forEach { savedLabs += it as DMStudentLabTimetable } } else null
    }
    private val tutorials = mock(StudentTutorialTimetableRepository::class.java) { call ->
        if (call.method.name == "saveAll") (call.arguments[0] as Iterable<*>).toList().also { rows -> rows.forEach { savedTutorials += it as DMStudentTutorialTimetable } } else null
    }
    private val action = SyncLabsWithSubjectsAppAction(labSchedules, tutorialSchedules, labs, tutorials)
    private val student = DMStudent().apply { id = 7 }

    private fun lab(subjectId: Long, room: String) =
        DMLabSchedule().apply { subject = DMSubject().apply { id = subjectId }; location = room }

    @Test
    fun `adds the only weekly lab and leaves grouped labs to the student`() {
        `when`(labSchedules.findBySubjectIdIn(listOf(1L, 2L))).thenReturn(listOf(lab(1, "LAB013"), lab(2, "LAB101"), lab(2, "LAB102")))
        `when`(tutorialSchedules.findBySubjectIdIn(listOf(1L, 2L)))
            .thenReturn(listOf(DMTutorialSchedule().apply { subject = DMSubject().apply { id = 2 }; location = "CEP-204" }))

        action.execute(student, DMSemester(), added = setOf(1, 2), removed = emptySet())

        assertEquals(listOf("LAB013"), savedLabs.map { it.location })
        assertEquals(listOf("CEP-204"), savedTutorials.map { it.location })
    }

    @Test
    fun `dropping a subject drops its labs and tutorials`() {
        action.execute(student, DMSemester(), added = emptySet(), removed = setOf(3))

        verify(labs).deleteByStudentIdAndSubjectIdIn(7, setOf(3))
        verify(tutorials).deleteByStudentIdAndSubjectIdIn(7, setOf(3))
    }
}
