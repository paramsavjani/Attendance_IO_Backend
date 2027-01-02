package com.attendanceio.api.application.student.actions

import com.attendanceio.api.application.timetable.actions.SyncLabsWithSubjectsAppAction
import com.attendanceio.api.application.timetable.actions.SyncTimetableWithSubjectsAppAction
import com.attendanceio.api.model.student.DMStudent
import com.attendanceio.api.model.student.DMStudentSubject
import com.attendanceio.api.model.student.SaveEnrolledSubjectsRequest
import com.attendanceio.api.model.student.SaveEnrolledSubjectsResult
import com.attendanceio.api.repository.attendance.AttendanceRepositoryAppAction
import com.attendanceio.api.repository.semester.SemesterRepositoryAppAction
import com.attendanceio.api.repository.student.StudentRepositoryAppAction
import com.attendanceio.api.repository.student.StudentSubjectRepositoryAppAction
import com.attendanceio.api.repository.subject.SubjectRepositoryAppAction
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

@Component
class SaveEnrolledSubjectsAppAction(
    private val studentRepositoryAppAction: StudentRepositoryAppAction,
    private val subjectRepositoryAppAction: SubjectRepositoryAppAction,
    private val studentSubjectRepositoryAppAction: StudentSubjectRepositoryAppAction,
    private val semesterRepositoryAppAction: SemesterRepositoryAppAction,
    private val syncTimetableWithSubjectsAppAction: SyncTimetableWithSubjectsAppAction,
    private val syncLabsWithSubjectsAppAction: SyncLabsWithSubjectsAppAction,
    private val attendanceRepositoryAppAction: AttendanceRepositoryAppAction
) {
    private val MAX_SUBJECTS = 7

    @Transactional
    fun execute(student: DMStudent, request: SaveEnrolledSubjectsRequest): SaveEnrolledSubjectsResult {
        if (request.subjectIds.size > MAX_SUBJECTS) {
            throw IllegalArgumentException("Maximum $MAX_SUBJECTS subjects allowed. You selected ${request.subjectIds.size} subjects.")
        }

        val studentId = student.id ?: throw IllegalArgumentException("Student ID is null")

        val newSubjectIds = request.subjectIds.mapNotNull { subjectIdStr ->
            subjectIdStr.toLongOrNull() ?: throw IllegalArgumentException("Invalid subject ID: $subjectIdStr")
        }.toSet()

        val activeSemesters = semesterRepositoryAppAction.findByIsActive(true)
        if (activeSemesters.isEmpty()) throw IllegalArgumentException("No active semester found")
        val currentSemester = activeSemesters.first()
        val currentSemesterId = currentSemester.id ?: throw IllegalArgumentException("Current semester ID is null")

        val previousEnrollments = studentSubjectRepositoryAppAction.findByStudentId(studentId)
            .filter { it.subject?.semester?.id == currentSemesterId }
        val previousSubjectIds = previousEnrollments.mapNotNull { it.subject?.id }.toSet()

        val allSubjectIds = (previousSubjectIds + newSubjectIds).toList()
        val allSubjects = if (allSubjectIds.isNotEmpty()) {
            subjectRepositoryAppAction.findAllById(allSubjectIds).associateBy { it.id!! }
        } else emptyMap()

        val missingSubjectIds = newSubjectIds.filter { it !in allSubjects.keys }
        if (missingSubjectIds.isNotEmpty()) {
            throw IllegalArgumentException("Subject(s) not found: ${missingSubjectIds.joinToString(", ")}")
        }

        val removedSubjectIds = previousSubjectIds - newSubjectIds
        if (removedSubjectIds.isNotEmpty()) {
            attendanceRepositoryAppAction.deleteAllByStudentIdAndSubjectIds(studentId, removedSubjectIds.toList())
        }

        val syncResult = syncTimetableWithSubjectsAppAction.execute(
            student = student,
            semester = currentSemester,
            previousSubjectIds = previousSubjectIds,
            newSubjectIds = newSubjectIds,
            allSubjects = allSubjects,
            conflictResolutions = request.conflictResolutions ?: emptyMap()
        )
        syncLabsWithSubjectsAppAction.execute(student, currentSemester, newSubjectIds - previousSubjectIds, removedSubjectIds)

        studentSubjectRepositoryAppAction.deleteAllByStudentIdAndSemesterId(studentId, currentSemesterId)

        val newEnrollments = newSubjectIds.mapNotNull { subjectId ->
            val subject = allSubjects[subjectId] ?: return@mapNotNull null
            DMStudentSubject().apply {
                this.student = student
                this.subject = subject
                this.minimumCriteria = 70
                this.classroomLocation = subject.lecturePlace
            }
        }
        if (newEnrollments.isNotEmpty()) {
            studentSubjectRepositoryAppAction.saveAll(newEnrollments)
        }

        val noSubjectsSemesterId = if (newSubjectIds.isEmpty()) currentSemesterId else null
        if (student.noSubjectsSemesterId != noSubjectsSemesterId) {
            student.noSubjectsSemesterId = noSubjectsSemesterId
            studentRepositoryAppAction.update(student)
        }

        return SaveEnrolledSubjectsResult(subjectIds = request.subjectIds, syncResult = syncResult)
    }
}
