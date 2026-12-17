package com.attendanceio.api.application.course

import com.attendanceio.api.model.course.CourseDetailResponse
import com.attendanceio.api.model.course.CourseListResponse
import com.attendanceio.api.model.course.CourseReviewAccess
import com.attendanceio.api.model.course.CourseReviewRequest
import com.attendanceio.api.model.course.CourseReviewView
import com.attendanceio.api.model.course.CourseSummary
import com.attendanceio.api.model.course.DMCourseReview
import com.attendanceio.api.model.course.DMCourseReviewReport
import com.attendanceio.api.model.student.DMStudent
import com.attendanceio.api.model.subject.DMSubject
import com.attendanceio.api.repository.course.CourseReviewReportRepository
import com.attendanceio.api.repository.course.CourseReviewRepository
import com.attendanceio.api.repository.subject.SubjectRepository
import com.attendanceio.api.service.ClassCalculationService
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDate

class CourseReviewException(val status: Int, message: String) : RuntimeException(message)

/**
 * Anonymous course reviews by students who took the course, for those choosing it next. A null student (the demo
 * login) can only read.
 */
@Component
@Transactional(readOnly = true)
class CourseReviewAppAction(
    private val reviews: CourseReviewRepository,
    private val reports: CourseReviewReportRepository,
    private val subjects: SubjectRepository,
    private val classCalculationService: ClassCalculationService
) {
    private val log = LoggerFactory.getLogger(javaClass)

    companion object {
        const val MAX_NOTES = 2000
        const val REPORTS_TO_HIDE = 3
    }

    fun list(student: DMStudent?): CourseListResponse {
        val taken = takenIds(student)
        val all = reviews.findAll()
        val visible = all.filter { !it.hidden }.groupBy { it.courseCode }
        val mine = all.filter { it.studentId == student?.id }.associateBy { it.courseCode }
        val courses = subjects.findAll().groupBy { CourseCode.of(it.code) }.map { (code, rows) ->
            val ratings = visible[code].orEmpty().map { it.rating }
            CourseSummary(
                code = code,
                name = nameOf(code, rows),
                averageRating = average(ratings),
                reviewCount = ratings.size,
                access = accessTo(student, rows, taken).first,
                myRating = mine[code]?.rating
            )
        }.sortedWith(compareByDescending<CourseSummary> { it.reviewCount }.thenBy { it.name.lowercase() })
        return CourseListResponse(courses, courses.sumOf { it.reviewCount })
    }

    fun detail(student: DMStudent?, courseCode: String): CourseDetailResponse {
        val code = CourseCode.of(courseCode)
        val rows = rowsOf(code)
        val semesters = rows.associate { it.id to semesterLabel(it) }
        val reported = student?.id?.let { id -> reports.findByStudentId(id).map { it.reviewId }.toSet() }.orEmpty()
        val all = reviews.findByCourseCodeOrderByIdDesc(code)
        val visible = all.filter { !it.hidden }
        fun view(r: DMCourseReview) = CourseReviewView(
            id = r.id ?: 0, rating = r.rating, notes = r.notes,
            teaching = r.teaching, grading = r.grading, workload = r.workload, semester = semesters[r.subjectId],
            isMine = student?.id != null && r.studentId == student.id, hidden = r.hidden, reportedByMe = r.id in reported
        )
        return CourseDetailResponse(
            code = code,
            name = nameOf(code, rows),
            averageRating = average(visible.map { it.rating }),
            reviewCount = visible.size,
            distribution = (1..10).map { n -> visible.count { it.rating == n } },
            access = accessTo(student, rows, takenIds(student)).first,
            myReview = all.firstOrNull { student?.id != null && it.studentId == student.id }?.let(::view),
            // Those that say something first: a bare rating is already in the average
            reviews = visible.sortedBy { !it.hasDetails }.map(::view)
        )
    }

    /** Adds the student's review, or replaces the one they wrote before. */
    @Transactional
    fun save(student: DMStudent, courseCode: String, req: CourseReviewRequest): CourseDetailResponse {
        val studentId = student.id ?: throw CourseReviewException(401, "Not authenticated")
        val code = CourseCode.of(courseCode)
        val (access, subject) = accessTo(student, rowsOf(code), takenIds(student))
        when (access) {
            CourseReviewAccess.NOT_TAKEN -> throw CourseReviewException(403, "Only students who took this course can review it.")
            CourseReviewAccess.IN_PROGRESS -> throw CourseReviewException(403, "You can review this course once its classes are over.")
            CourseReviewAccess.OPEN -> Unit
        }
        val rating = req.rating?.takeIf { it in 1..10 } ?: throw CourseReviewException(400, "Pick a rating from 1 to 10.")
        val notes = req.notes?.replace("\r\n", "\n")?.trim()?.takeIf { it.isNotEmpty() }
        if (notes != null && notes.length > MAX_NOTES) throw CourseReviewException(400, "Keep the notes under $MAX_NOTES characters.")
        if (listOfNotNull(req.teaching, req.grading, req.workload).any { it !in 1..3 }) {
            throw CourseReviewException(400, "Pick one of the three answers.")
        }

        val review = reviews.findByStudentIdAndCourseCode(studentId, code) ?: DMCourseReview().apply {
            this.studentId = studentId
            this.courseCode = code
        }
        review.subjectId = subject!!.id!!
        review.rating = rating
        review.notes = notes
        review.teaching = req.teaching
        review.grading = req.grading
        review.workload = req.workload
        reviews.saveAndFlush(review)
        // Says nothing about who: the log must not undo the anonymity
        log.info("course review saved course={}", code)
        return detail(student, code)
    }

    @Transactional
    fun delete(student: DMStudent, courseCode: String): CourseDetailResponse {
        val code = CourseCode.of(courseCode)
        reviews.findByStudentIdAndCourseCode(student.id ?: 0, code)?.let {
            reports.deleteByReviewId(it.id!!)
            reviews.delete(it)
            reviews.flush()
        }
        return detail(student, code)
    }

    /** Reports an offensive or fake review; enough reports hide it until someone checks it. */
    @Transactional
    fun report(student: DMStudent, reviewId: Long): CourseDetailResponse {
        val studentId = student.id ?: throw CourseReviewException(401, "Not authenticated")
        val review = reviews.findById(reviewId).orElse(null)?.takeIf { !it.hidden } ?: throw CourseReviewException(404, "Review not found")
        if (review.studentId == studentId) throw CourseReviewException(400, "This is your own review. You can delete it instead.")
        if (!reports.existsByReviewIdAndStudentId(reviewId, studentId)) {
            reports.saveAndFlush(DMCourseReviewReport().apply {
                this.reviewId = reviewId
                this.studentId = studentId
            })
            if (reports.countByReviewId(reviewId) >= REPORTS_TO_HIDE) {
                review.hidden = true
                reviews.saveAndFlush(review)
                log.warn("course review {} hidden after {} reports", reviewId, REPORTS_TO_HIDE)
            }
        }
        return detail(student, review.courseCode)
    }

    private fun takenIds(student: DMStudent?): Set<Long> = student?.id?.let { reviews.findTakenSubjectIds(it).toSet() }.orEmpty()

    private fun rowsOf(code: String): List<DMSubject> =
        subjects.findAll().filter { CourseCode.of(it.code) == code }.ifEmpty { throw CourseReviewException(404, "Course not found") }

    /** The caller's access and, when open, the latest finished `subjects` row they took it as. */
    private fun accessTo(student: DMStudent?, rows: List<DMSubject>, taken: Set<Long>): Pair<CourseReviewAccess, DMSubject?> {
        val mine = rows.filter { it.id in taken }
        if (student == null || mine.isEmpty()) return CourseReviewAccess.NOT_TAKEN to null
        val finished = mine.filter { it.semester?.isActive != true || classesOver(student) }
        return finished.maxByOrNull { it.id ?: 0 }?.let { CourseReviewAccess.OPEN to it } ?: (CourseReviewAccess.IN_PROGRESS to null)
    }

    private fun classesOver(student: DMStudent): Boolean =
        classCalculationService.endDateFor(student.sid)?.let { LocalDate.now().isAfter(it) } ?: false

    private fun nameOf(code: String, rows: List<DMSubject>): String =
        rows.sortedByDescending { it.id }.firstNotNullOfOrNull { CourseCode.nameOf(it.code, it.name) } ?: code

    private fun semesterLabel(subject: DMSubject): String? =
        subject.semester?.let { "${it.type.name.lowercase().replaceFirstChar(Char::uppercase)} ${it.year}" }

    private fun average(ratings: List<Int>): Double? =
        ratings.takeIf { it.isNotEmpty() }?.let { Math.round(it.average() * 10) / 10.0 }
}
