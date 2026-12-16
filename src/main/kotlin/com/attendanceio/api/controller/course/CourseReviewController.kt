package com.attendanceio.api.controller.course

import com.attendanceio.api.application.course.CourseReviewAppAction
import com.attendanceio.api.application.course.CourseReviewException
import com.attendanceio.api.model.course.CourseReviewRequest
import com.attendanceio.api.model.student.DMStudent
import com.attendanceio.api.repository.student.StudentRepositoryAppAction
import com.attendanceio.api.util.DemoUserUtil
import org.slf4j.LoggerFactory
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.core.user.OAuth2User
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** Anonymous course reviews. Anyone signed in can read them; only students who took the course can write. */
@RestController
@RequestMapping("/api/courses")
class CourseReviewController(
    private val courseReviews: CourseReviewAppAction,
    private val studentRepositoryAppAction: StudentRepositoryAppAction
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @GetMapping
    fun list(@AuthenticationPrincipal user: OAuth2User?): ResponseEntity<Any> = respond(user, write = false) { courseReviews.list(it) }

    @GetMapping("/{code}")
    fun detail(@AuthenticationPrincipal user: OAuth2User?, @PathVariable code: String): ResponseEntity<Any> =
        respond(user, write = false) { courseReviews.detail(it, code) }

    @PutMapping("/{code}/review")
    fun save(@AuthenticationPrincipal user: OAuth2User?, @PathVariable code: String, @RequestBody req: CourseReviewRequest): ResponseEntity<Any> =
        respond(user, write = true) { courseReviews.save(it!!, code, req) }

    @DeleteMapping("/{code}/review")
    fun delete(@AuthenticationPrincipal user: OAuth2User?, @PathVariable code: String): ResponseEntity<Any> =
        respond(user, write = true) { courseReviews.delete(it!!, code) }

    @PostMapping("/reviews/{reviewId}/report")
    fun report(@AuthenticationPrincipal user: OAuth2User?, @PathVariable reviewId: Long): ResponseEntity<Any> =
        respond(user, write = true) { courseReviews.report(it!!, reviewId) }

    /** Runs [block] as the signed-in student (null for the demo login, which can only read). */
    private fun respond(user: OAuth2User?, write: Boolean, block: (DMStudent?) -> Any): ResponseEntity<Any> {
        if (user == null) return unauthorized()
        val isDemo = DemoUserUtil.isDemoUser(user)
        if (isDemo && write) return ResponseEntity.status(403).body(DemoUserUtil.getDemoErrorResponse())
        val student = if (isDemo) null else user.getAttribute<String>("email")?.let { studentRepositoryAppAction.findByEmail(it) } ?: return unauthorized()
        return try {
            ResponseEntity.ok(block(student))
        } catch (e: CourseReviewException) {
            ResponseEntity.status(e.status).body(mapOf("error" to e.message))
        } catch (e: Exception) {
            log.error("Course review request failed", e)
            ResponseEntity.status(500).body(mapOf("error" to "Something went wrong. Please try again."))
        }
    }

    private fun unauthorized(): ResponseEntity<Any> = ResponseEntity.status(401).body(mapOf("error" to "Not authenticated"))
}
