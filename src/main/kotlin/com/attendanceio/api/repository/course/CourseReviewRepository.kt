package com.attendanceio.api.repository.course

import com.attendanceio.api.model.course.DMCourseReview
import com.attendanceio.api.model.course.DMCourseReviewReport
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

@Repository
interface CourseReviewRepository : JpaRepository<DMCourseReview, Long> {
    fun findByCourseCodeOrderByIdDesc(courseCode: String): List<DMCourseReview>
    fun findByStudentIdAndCourseCode(studentId: Long, courseCode: String): DMCourseReview?

    /** Every `subjects` row the student took: from their enrolment, or the institute's own attendance for them. */
    @Query(
        value = """
            SELECT subject_id FROM student_subject WHERE student_id = :studentId
            UNION
            SELECT subject_id FROM institute_attendance WHERE student_id = :studentId
        """,
        nativeQuery = true
    )
    fun findTakenSubjectIds(@Param("studentId") studentId: Long): List<Long>
}

@Repository
interface CourseReviewReportRepository : JpaRepository<DMCourseReviewReport, Long> {
    fun existsByReviewIdAndStudentId(reviewId: Long, studentId: Long): Boolean
    fun countByReviewId(reviewId: Long): Long
    fun findByStudentId(studentId: Long): List<DMCourseReviewReport>
    fun deleteByReviewId(reviewId: Long)
}
