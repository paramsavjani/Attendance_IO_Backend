package com.attendanceio.api.application.subject.actions

import com.attendanceio.api.application.subject.adapters.SubjectAdapter
import com.attendanceio.api.model.subject.SubjectLecture
import com.attendanceio.api.model.subject.SubjectResponse
import com.attendanceio.api.repository.schedule.SubjectScheduleRepositoryAppAction
import com.attendanceio.api.repository.semester.SemesterRepositoryAppAction
import com.attendanceio.api.repository.subject.SubjectRepositoryAppAction
import org.springframework.stereotype.Component

@Component
class GetSubjectsForCurrentSemesterAppAction(
    private val semesterRepositoryAppAction: SemesterRepositoryAppAction,
    private val subjectRepositoryAppAction: SubjectRepositoryAppAction,
    private val subjectScheduleRepositoryAppAction: SubjectScheduleRepositoryAppAction,
    private val subjectAdapter: SubjectAdapter
) {
    fun execute(): List<SubjectResponse> {
        val activeSemesters = semesterRepositoryAppAction.findByIsActive(true)
        if (activeSemesters.isEmpty()) return emptyList()
        val semesterId = activeSemesters.first().id ?: return emptyList()
        val subjects = subjectRepositoryAppAction.findBySemesterId(semesterId)
        val lectures = subjectScheduleRepositoryAppAction.findBySubjectIds(subjects.mapNotNull { it.id })
            .groupBy({ it.subject?.id }) { SubjectLecture(it.day?.id?.toInt() ?: 0, it.slot?.startTime?.toString().orEmpty()) }
        return subjects.sortedBy { it.code }.map { subject ->
            subjectAdapter.toResponse(subject)
                .copy(lectures = lectures[subject.id].orEmpty().sortedWith(compareBy({ it.dayId }, { it.start })))
        }
    }
}
