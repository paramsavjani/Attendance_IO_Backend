package com.attendanceio.api.model.subject

data class SubjectResponse(
    val id: String,
    val code: String,
    val name: String,
    val lecturePlace: String? = null,
    val color: String = "#3B82F6",
    /** The weekly lectures, in week order; empty for a course that only has labs or tutorials. */
    val lectures: List<SubjectLecture> = emptyList()
)

/** [dayId] is 1 for Monday; [start] is "09:00". */
data class SubjectLecture(val dayId: Int, val start: String)

