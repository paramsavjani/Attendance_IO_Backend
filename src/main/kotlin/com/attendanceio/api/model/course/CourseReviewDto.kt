package com.attendanceio.api.model.course

/** [teaching], [grading] and [workload] are optional answers from 1 to 3; see DMCourseReview for what they mean. */
data class CourseReviewRequest(
    val rating: Int? = null,
    val notes: String? = null,
    val teaching: Int? = null,
    val grading: Int? = null,
    val workload: Int? = null
)

/** Whether the caller may review a course. */
enum class CourseReviewAccess {
    OPEN,
    /** Took it this semester, and its classes aren't over yet. */
    IN_PROGRESS,
    NOT_TAKEN
}

data class CourseSummary(
    val code: String,
    val name: String,
    /** Mean rating out of 10, null without reviews. */
    val averageRating: Double?,
    val reviewCount: Int,
    val access: CourseReviewAccess,
    val myRating: Int?
)

data class CourseListResponse(val courses: List<CourseSummary>, val totalReviews: Int)

/** One review as everyone sees it. Carries nothing about its writer, on purpose. */
data class CourseReviewView(
    val id: Long,
    val rating: Int,
    val notes: String?,
    val teaching: Int?,
    val grading: Int?,
    val workload: Int?,
    val semester: String?,
    val isMine: Boolean,
    val hidden: Boolean,
    val reportedByMe: Boolean
)

data class CourseDetailResponse(
    val code: String,
    val name: String,
    val averageRating: Double?,
    val reviewCount: Int,
    /** Reviews per rating: index 0 is 1/10, index 9 is 10/10. */
    val distribution: List<Int>,
    val access: CourseReviewAccess,
    val myReview: CourseReviewView?,
    val reviews: List<CourseReviewView>
)
