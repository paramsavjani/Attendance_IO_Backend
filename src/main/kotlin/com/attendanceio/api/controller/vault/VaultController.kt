package com.attendanceio.api.controller.vault

import com.attendanceio.api.application.placement.PlacementAccess
import com.attendanceio.api.application.vault.VaultAppAction
import com.attendanceio.api.application.vault.VaultException
import com.attendanceio.api.application.vault.VaultFile
import com.attendanceio.api.model.student.DMStudent
import com.attendanceio.api.model.vault.DMVaultItem
import com.attendanceio.api.model.vault.VaultUploadRequest
import com.attendanceio.api.repository.student.StudentRepositoryAppAction
import com.attendanceio.api.service.VaultStorageService
import com.attendanceio.api.util.DemoUserUtil
import org.slf4j.LoggerFactory
import org.springframework.core.io.InputStreamResource
import org.springframework.core.io.Resource
import org.springframework.http.CacheControl
import org.springframework.http.ContentDisposition
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.core.user.OAuth2User
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import java.util.concurrent.TimeUnit

/** Past papers and notes for DAU students: same rule as placements ([PlacementAccess]), so not the demo login. */
@RestController
@RequestMapping("/api/vault")
class VaultController(
    private val vault: VaultAppAction,
    private val storage: VaultStorageService,
    private val studentRepositoryAppAction: StudentRepositoryAppAction
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @GetMapping
    fun list(@AuthenticationPrincipal user: OAuth2User?): ResponseEntity<Any> = asStudent(user) { _, _ -> vault.list() }

    @GetMapping("/courses/{code}")
    fun course(@AuthenticationPrincipal user: OAuth2User?, @PathVariable code: String): ResponseEntity<Any> =
        asStudent(user) { _, _ -> vault.course(code) }

    /** The caller's own uploads, newest first. */
    @GetMapping("/uploads/mine")
    fun mine(@AuthenticationPrincipal user: OAuth2User?): ResponseEntity<Any> = asStudent(user) { student, _ -> vault.uploads(student.id ?: 0) }

    @PostMapping("/uploads", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun upload(
        @AuthenticationPrincipal user: OAuth2User?,
        @RequestParam("file") file: MultipartFile,
        @RequestParam courseCode: String?,
        @RequestParam kind: String?,
        @RequestParam(required = false) exam: String?,
        @RequestParam(required = false) year: Int?,
        @RequestParam(defaultValue = "false") solved: Boolean,
        @RequestParam(required = false) title: String?
    ): ResponseEntity<Any> = asStudent(user) { student, email ->
        if (!storage.enabled) throw VaultException(503, "Uploads aren't available right now.")
        vault.upload(student, email, VaultUploadRequest(courseCode, kind, exam, year, solved, title), VaultFile(file.size) { file.inputStream })
    }

    @GetMapping("/files/{id}")
    fun file(@AuthenticationPrincipal user: OAuth2User?, @PathVariable id: Long): ResponseEntity<out Any> {
        val (student, _) = identify(user) ?: return denied(user)
        return pdf(vault.readable(id, student.id))
    }

    /** For the admin site's server only: it reads the token from the database. No student is ever given one. */
    @GetMapping("/review/{id}")
    fun reviewFile(@PathVariable id: Long, @RequestHeader("X-Review-Token") token: String): ResponseEntity<out Any> = pdf(vault.reviewable(id, token))

    private fun pdf(item: DMVaultItem?): ResponseEntity<Resource> {
        val stored = item?.let { storage.open(it.fileKey) } ?: return ResponseEntity.notFound().build()
        return ResponseEntity.ok()
            .contentType(MediaType.APPLICATION_PDF)
            .contentLength(item.fileSize)
            .cacheControl(CacheControl.maxAge(7, TimeUnit.DAYS).cachePrivate())
            .header("Content-Disposition", ContentDisposition.inline().filename("${item.courseCode}-${item.id}.pdf").build().toString())
            .header("X-Content-Type-Options", "nosniff")
            .body(InputStreamResource(stored))
    }

    private fun identify(user: OAuth2User?): Pair<DMStudent, String>? {
        val email = user?.getAttribute<String>("email") ?: return null
        if (!PlacementAccess.allowed(email, DemoUserUtil.isDemoUser(user))) return null
        return studentRepositoryAppAction.findByEmail(email)?.let { it to email }
    }

    private fun asStudent(user: OAuth2User?, block: (DMStudent, String) -> Any): ResponseEntity<Any> {
        val (student, email) = identify(user) ?: return denied(user)
        return try {
            ResponseEntity.ok(block(student, email))
        } catch (e: VaultException) {
            ResponseEntity.status(e.status).body(mapOf("error" to e.message))
        } catch (e: Exception) {
            log.error("Acad Vault request failed", e)
            ResponseEntity.status(500).body(mapOf("error" to "Something went wrong. Please try again."))
        }
    }

    private fun denied(user: OAuth2User?): ResponseEntity<Any> =
        if (user == null) ResponseEntity.status(401).body(mapOf("error" to "Not authenticated"))
        else ResponseEntity.status(403).body(mapOf("error" to "The Acad Vault is only for DAU students signed in with their @dau.ac.in account."))
}
