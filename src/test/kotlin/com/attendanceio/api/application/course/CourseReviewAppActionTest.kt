package com.attendanceio.api.application.course

import com.attendanceio.api.model.course.CourseReviewAccess
import com.attendanceio.api.model.course.CourseReviewRequest
import com.attendanceio.api.model.course.CourseReviewView
import com.attendanceio.api.model.course.DMCourseReview
import com.attendanceio.api.model.semester.DMSemester
import com.attendanceio.api.model.semester.SemesterType
import com.attendanceio.api.model.student.DMStudent
import com.attendanceio.api.model.subject.DMSubject
import com.attendanceio.api.repository.course.CourseReviewReportRepository
import com.attendanceio.api.repository.course.CourseReviewRepository
import com.attendanceio.api.repository.subject.SubjectRepository
import com.attendanceio.api.service.ClassCalculationService
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.time.LocalDate
import java.util.Optional
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CourseReviewAppActionTest {
    private val past = DMSemester().apply { id = 1; year = 2025; type = SemesterType.SUMMER }
    private val current = DMSemester().apply { id = 2; year = 2026; type = SemesterType.SUMMER; isActive = true }
    private fun subject(id: Long, code: String, name: String, sem: DMSemester) =
        DMSubject().apply { this.id = id; this.code = code; this.name = name; semester = sem }
    private fun review(id: Long, student: Long, code: String, rating: Int, notes: String? = null, hidden: Boolean = false) =
        DMCourseReview().apply { this.id = id; studentId = student; courseCode = code; subjectId = 1; this.rating = rating; this.notes = notes; this.hidden = hidden }

    private val reviews = mock(CourseReviewRepository::class.java)
    private val reports = mock(CourseReviewReportRepository::class.java)
    private val subjects = mock(SubjectRepository::class.java)
    private val classes = mock(ClassCalculationService::class.java)
    private val action = CourseReviewAppAction(reviews, reports, subjects, classes)
    private val student = DMStudent().apply { id = 7; sid = "202301001" }

    init {
        `when`(subjects.findAll()).thenReturn(listOf(
            subject(1, "IT304-A", "IT304-A", past), subject(2, "IT304-B", "Computer Networks (Sec B)", current),
            subject(3, "IE406", "Machine Learning", current)
        ))
        val it304 = listOf(review(11, 7, "IT304", 9), review(10, 8, "IT304", 6, "Tough grading"), review(9, 9, "IT304", 1, "abuse", hidden = true))
        `when`(reviews.findAll()).thenReturn(it304)
        `when`(reviews.findByCourseCodeOrderByIdDesc("IT304")).thenReturn(it304)
        `when`(reviews.findTakenSubjectIds(7)).thenReturn(listOf(1L, 3L))
    }

    @Test
    fun `codes drop only the section`() {
        assertEquals("IT304", CourseCode.of("IT304-B"))
        assertEquals("IC101", CourseCode.of("ic101-d"))
        assertEquals("HM489", CourseCode.of("HM 489"))
        assertEquals("EL505-EL403", CourseCode.of("EL505 - EL403"))
        assertEquals("PC1-ICT", CourseCode.of("PC1-ICT"))
        assertEquals("IC-106", CourseCode.of("IC-106"))
        assertNull(CourseCode.nameOf("IT304-A", "IT304-A"))
    }

    @Test
    fun `sections share one course, and hidden reviews don't count`() {
        `when`(classes.endDateFor("202301001")).thenReturn(LocalDate.now().plusDays(5))
        val list = action.list(student)
        assertEquals(listOf("IT304", "IE406"), list.courses.map { it.code })
        val networks = list.courses.first()
        assertEquals("Computer Networks", networks.name)
        assertEquals(7.5, networks.averageRating)
        assertEquals(2, networks.reviewCount)
        assertEquals(9, networks.myRating)
        assertEquals(CourseReviewAccess.OPEN, networks.access)
        assertEquals(CourseReviewAccess.IN_PROGRESS, list.courses.last().access)
        assertTrue(action.list(null).courses.all { it.access == CourseReviewAccess.NOT_TAKEN && it.myRating == null })
    }

    @Test
    fun `detail puts written reviews first and names nobody`() {
        val d = action.detail(student, "IT304-A")
        assertEquals(listOf(10L, 11L), d.reviews.map { it.id })
        assertEquals(11L, d.myReview?.id)
        assertEquals("Summer 2025", d.reviews.first().semester)
        assertEquals(listOf(0, 0, 0, 0, 0, 1, 0, 0, 1, 0), d.distribution)
        assertEquals(
            setOf("id", "rating", "notes", "teaching", "grading", "workload", "semester", "isMine", "hidden", "reportedByMe"),
            CourseReviewView::class.java.declaredFields.map { it.name }.toSet()
        )
    }

    @Test
    fun `only someone who finished the course can review it, from 1 to 10`() {
        `when`(classes.endDateFor("202301001")).thenReturn(LocalDate.now().plusDays(5))
        fun status(who: DMStudent, code: String, rating: Int?, notes: String? = null) =
            assertFailsWith<CourseReviewException> { action.save(who, code, CourseReviewRequest(rating, notes)) }.status
        assertEquals(403, status(student, "IE406", 8))
        assertEquals(403, status(DMStudent().apply { id = 99; sid = "202601001" }, "IT304", 8))
        assertEquals(400, status(student, "IT304", 11))
        assertEquals(400, status(student, "IT304", 0))
        assertEquals(400, status(student, "IT304", null))
        assertEquals(400, status(student, "IT304", 5, "x".repeat(2001)))
        assertEquals(404, status(student, "ZZ999", 5))
        listOf(CourseReviewRequest(5, teaching = 0), CourseReviewRequest(5, grading = 4), CourseReviewRequest(5, workload = -1)).forEach {
            assertEquals(400, assertFailsWith<CourseReviewException> { action.save(student, "IT304", it) }.status)
        }
    }

    @Test
    fun `quick answers are saved, and can be left out or taken back`() {
        val mine = review(11, 7, "IT304", 9)
        `when`(reviews.findByStudentIdAndCourseCode(7, "IT304")).thenReturn(mine)
        `when`(reviews.findByCourseCodeOrderByIdDesc("IT304")).thenReturn(listOf(review(12, 8, "IT304", 6), mine))
        val saved = action.save(student, "IT304", CourseReviewRequest(8, teaching = 3, workload = 1))
        assertEquals(listOf(3, null, 1), saved.myReview!!.let { listOf(it.teaching, it.grading, it.workload) })
        assertEquals(listOf(11L, 12L), saved.reviews.map { it.id })
        assertNull(action.save(student, "IT304", CourseReviewRequest(8)).myReview!!.teaching)
    }

    @Test
    fun `the third report hides a review, and nobody reports their own`() {
        val target = review(10, 8, "IT304", 6, "Tough grading")
        `when`(reviews.findById(10L)).thenReturn(Optional.of(target))
        `when`(reports.countByReviewId(10)).thenReturn(2)
        action.report(student, 10)
        assertEquals(false, target.hidden)
        `when`(reports.countByReviewId(10)).thenReturn(3)
        action.report(student, 10)
        assertEquals(true, target.hidden)
        `when`(reviews.findById(11L)).thenReturn(Optional.of(review(11, 7, "IT304", 9)))
        assertEquals(400, assertFailsWith<CourseReviewException> { action.report(student, 11) }.status)
    }
}
