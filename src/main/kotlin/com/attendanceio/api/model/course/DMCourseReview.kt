package com.attendanceio.api.model.course

import com.attendanceio.api.model.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Index
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint

/**
 * A student's review of a course they took: a 1-10 rating and optional notes. One per student and course.
 * [studentId] is kept only so the writer can edit or delete it and so nobody reviews twice. It must never be
 * sent to the app: reviews are shown anonymously.
 */
@Entity
@Table(
    name = "course_review",
    uniqueConstraints = [UniqueConstraint(name = "uk_course_review_student_course", columnNames = ["student_id", "course_code"])],
    indexes = [Index(name = "idx_course_review_course", columnList = "course_code")]
)
class DMCourseReview : BaseEntity() {
    @Column(name = "student_id", nullable = false)
    var studentId: Long = 0

    /** The course without its section, so IT304-A and IT304-B of every year share their reviews (see CourseCode). */
    @Column(name = "course_code", nullable = false, length = 20)
    var courseCode: String = ""

    /** The `subjects` row the student took, which says in which semester. */
    @Column(name = "subject_id", nullable = false)
    var subjectId: Long = 0

    @Column(name = "rating", nullable = false)
    var rating: Int = 0

    @Column(name = "notes", columnDefinition = "text")
    var notes: String? = null

    /** Hidden from everyone but its writer, after enough reports. */
    @Column(name = "hidden", nullable = false, columnDefinition = "boolean not null default false")
    var hidden: Boolean = false
}

@Entity
@Table(
    name = "course_review_report",
    uniqueConstraints = [UniqueConstraint(name = "uk_course_review_report_review_student", columnNames = ["review_id", "student_id"])]
)
class DMCourseReviewReport : BaseEntity() {
    @Column(name = "review_id", nullable = false)
    var reviewId: Long = 0

    @Column(name = "student_id", nullable = false)
    var studentId: Long = 0
}
