package com.attendanceio.api.controller.subject

import com.attendanceio.api.application.subject.actions.GetBatchAnalysisAppAction
import com.attendanceio.api.application.subject.actions.GetSubjectAnalysisAppAction
import com.attendanceio.api.model.subject.BatchAnalysisResponse
import com.attendanceio.api.model.subject.SubjectAnalysisEntry
import com.attendanceio.api.model.subject.SubjectAnalysisResponse
import com.attendanceio.api.application.placement.PlacementAccess
import com.attendanceio.api.util.DemoUserUtil
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.core.user.OAuth2User
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/subjects/analysis")
class SubjectAnalysisController(
    private val getSubjectAnalysisAppAction: GetSubjectAnalysisAppAction,
    private val getBatchAnalysisAppAction: GetBatchAnalysisAppAction
) {
    @GetMapping
    fun getSubjectAnalysis(
        @RequestParam(required = false) subjectId: Long?
    ): ResponseEntity<SubjectAnalysisResponse> {
        return try {
            val result = getSubjectAnalysisAppAction.execute(subjectId)
            ResponseEntity.ok(result)
        } catch (e: Exception) {
            ResponseEntity.status(500).build()
        }
    }

    @GetMapping("/batches")
    fun getBatchAnalysis(): ResponseEntity<BatchAnalysisResponse> {
        return try {
            ResponseEntity.ok(getBatchAnalysisAppAction.execute())
        } catch (e: Exception) {
            ResponseEntity.status(500).build()
        }
    }

    @GetMapping("/{subjectCode}")
    fun getSubjectAnalysisByCode(
        @AuthenticationPrincipal user: OAuth2User?,
        @PathVariable subjectCode: String
    ): ResponseEntity<SubjectAnalysisEntry> {
        return try {
            val result = getSubjectAnalysisAppAction.executeByCode(subjectCode)
            // Open without signing in, so photos are added only for a signed-in DAU student
            val showPhotos = user != null && PlacementAccess.allowed(user.getAttribute<String>("email"), DemoUserUtil.isDemoUser(user))
            if (result != null) ResponseEntity.ok(if (showPhotos) getSubjectAnalysisAppAction.withPhotos(result) else result)
            else ResponseEntity.notFound().build()
        } catch (e: Exception) {
            ResponseEntity.status(500).build()
        }
    }
}
