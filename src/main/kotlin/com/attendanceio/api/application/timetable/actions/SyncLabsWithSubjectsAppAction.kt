package com.attendanceio.api.application.timetable.actions

import com.attendanceio.api.model.semester.DMSemester
import com.attendanceio.api.model.student.DMStudent
import com.attendanceio.api.model.timetable.DMStudentLabTimetable
import com.attendanceio.api.model.timetable.DMStudentTutorialTimetable
import com.attendanceio.api.repository.schedule.LabScheduleRepository
import com.attendanceio.api.repository.schedule.TutorialScheduleRepository
import com.attendanceio.api.repository.timetable.StudentLabTimetableRepository
import com.attendanceio.api.repository.timetable.StudentTutorialTimetableRepository
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * Keeps a student's labs and tutorials in step with the subjects they pick. A lab held once a week is the same for
 * everyone, so it is added for them. One held several times a week is split into groups, and only the student knows
 * theirs: those are left for them to add.
 */
@Component
class SyncLabsWithSubjectsAppAction(
    private val labSchedules: LabScheduleRepository,
    private val tutorialSchedules: TutorialScheduleRepository,
    private val studentLabs: StudentLabTimetableRepository,
    private val studentTutorials: StudentTutorialTimetableRepository
) {
    @Transactional
    fun execute(student: DMStudent, semester: DMSemester, added: Set<Long>, removed: Set<Long>) {
        if (removed.isNotEmpty()) {
            val studentId = student.id ?: return
            studentLabs.deleteByStudentIdAndSubjectIdIn(studentId, removed)
            studentTutorials.deleteByStudentIdAndSubjectIdIn(studentId, removed)
        }
        if (added.isEmpty()) return

        studentLabs.saveAll(labSchedules.findBySubjectIdIn(added.toList()).onlyOneAWeek { it.subject?.id }.map {
            DMStudentLabTimetable().apply {
                this.student = student; this.semester = semester
                subject = it.subject; day = it.day; slot = it.slot; location = it.location
            }
        })
        studentTutorials.saveAll(tutorialSchedules.findBySubjectIdIn(added.toList()).onlyOneAWeek { it.subject?.id }.map {
            DMStudentTutorialTimetable().apply {
                this.student = student; this.semester = semester
                subject = it.subject; day = it.day; slot = it.slot; location = it.location
            }
        })
    }

    private fun <T> List<T>.onlyOneAWeek(subjectId: (T) -> Long?): List<T> =
        groupBy(subjectId).values.mapNotNull { it.singleOrNull() }
}
