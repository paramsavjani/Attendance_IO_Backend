package com.attendanceio.api.controller.attendance

import com.attendanceio.api.application.attendance.actions.GetAttendanceProgressAppAction
import com.attendanceio.api.application.attendance.actions.GetLabTutorialAttendanceAppAction
import com.attendanceio.api.application.attendance.actions.GetMyAttendanceAppAction
import com.attendanceio.api.application.attendance.actions.MarkAttendanceAppAction
import com.attendanceio.api.model.attendance.MarkAttendanceRequest
import com.attendanceio.api.model.student.DMStudent
import com.attendanceio.api.repository.attendance.AttendanceRepositoryAppAction
import com.attendanceio.api.repository.student.StudentRepositoryAppAction
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.security.oauth2.core.user.OAuth2User
import kotlin.test.assertEquals

class AttendanceControllerTest {

    private fun controller(
        studentRepo: StudentRepositoryAppAction,
        markAction: MarkAttendanceAppAction
    ) = AttendanceController(
        studentRepositoryAppAction = studentRepo,
        markAttendanceAppAction = markAction,
        attendanceRepositoryAppAction = Mockito.mock(AttendanceRepositoryAppAction::class.java),
        getMyAttendanceAppAction = Mockito.mock(GetMyAttendanceAppAction::class.java),
        getLabTutorialAttendanceAppAction = Mockito.mock(GetLabTutorialAttendanceAppAction::class.java),
        getAttendanceProgressAppAction = Mockito.mock(GetAttendanceProgressAppAction::class.java)
    )

    private fun mockStudentRepo(email: String = "student@example.com"): StudentRepositoryAppAction {
        val repo = Mockito.mock(StudentRepositoryAppAction::class.java)
        val student = DMStudent().apply {
            id = 1L
            this.email = email
        }
        Mockito.`when`(repo.findByEmail(email)).thenReturn(student)
        return repo
    }

    private fun mockOAuthUser(email: String = "student@example.com"): OAuth2User {
        val user = Mockito.mock(OAuth2User::class.java)
        Mockito.`when`(user.getAttribute<String>("email")).thenReturn(email)
        return user
    }

    @Test
    fun `markAttendance returns 400 with error message on IllegalArgumentException`() {
        val studentRepo = mockStudentRepo()
        val markAction = Mockito.mock(MarkAttendanceAppAction::class.java)
        val user = mockOAuthUser()
        val request = MarkAttendanceRequest(subjectId = "CS101", lectureDate = "2099-01-01", status = "present")
        val student = studentRepo.findByEmail("student@example.com")!!
        val expectedMessage = "You can't mark present for a class that hasn't happened yet"

        Mockito.`when`(markAction.execute(student, request))
            .thenThrow(IllegalArgumentException(expectedMessage))

        val response = controller(studentRepo, markAction).markAttendance(user, request)

        assertEquals(400, response.statusCode.value())
        assertEquals(mapOf("error" to expectedMessage), response.body)
    }

    @Test
    fun `markAttendance returns 400 with fallback error message when IllegalArgumentException has no message`() {
        val studentRepo = mockStudentRepo()
        val markAction = Mockito.mock(MarkAttendanceAppAction::class.java)
        val user = mockOAuthUser()
        val request = MarkAttendanceRequest(subjectId = "CS101", lectureDate = "2026-01-01", status = "invalid")
        val student = studentRepo.findByEmail("student@example.com")!!

        Mockito.`when`(markAction.execute(student, request))
            .thenThrow(IllegalArgumentException())

        val response = controller(studentRepo, markAction).markAttendance(user, request)

        assertEquals(400, response.statusCode.value())
        assertEquals(mapOf("error" to "Invalid attendance request"), response.body)
    }
}
