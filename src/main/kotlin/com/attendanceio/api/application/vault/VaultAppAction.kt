package com.attendanceio.api.application.vault

import com.attendanceio.api.application.course.CourseCode
import com.attendanceio.api.model.student.DMStudent
import com.attendanceio.api.model.vault.DMVaultItem
import com.attendanceio.api.model.vault.VaultCourseResponse
import com.attendanceio.api.model.vault.VaultCourseSummary
import com.attendanceio.api.model.vault.VaultExam
import com.attendanceio.api.model.vault.VaultItemView
import com.attendanceio.api.model.vault.VaultKind
import com.attendanceio.api.model.vault.VaultListResponse
import com.attendanceio.api.model.vault.VaultStatus
import com.attendanceio.api.model.vault.VaultUploadRequest
import com.attendanceio.api.model.vault.VaultUploadView
import com.attendanceio.api.repository.subject.SubjectRepository
import com.attendanceio.api.repository.vault.VaultItemRepository
import com.attendanceio.api.service.VaultStorageService
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.io.InputStream
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.HexFormat
import java.util.UUID

class VaultException(val status: Int, message: String) : RuntimeException(message)

/** An uploaded file that can be read more than once: for its type, its hash, and to store it. */
class VaultFile(val size: Long, val open: () -> InputStream)

/** The Acad Vault: past papers and notes per course. Any DAU student can read and send files; one shows once it is checked. */
@Component
class VaultAppAction(
    private val items: VaultItemRepository,
    private val subjects: SubjectRepository,
    private val storage: VaultStorageService
) {
    private val log = LoggerFactory.getLogger(javaClass)

    companion object {
        const val MAX_BYTES = 20L * 1024 * 1024
        const val DAILY_LIMIT = 15
        const val MAX_TITLE = 120
        const val FIRST_YEAR = 2001
        private val PDF_MAGIC = "%PDF-".toByteArray()
        private val EXAM_ORDER = compareBy<DMVaultItem>({ it.exam?.ordinal ?: Int.MAX_VALUE }, { it.solved }, { it.title ?: "" }, { it.id })
    }

    /** Courses that have something, the most papers first. */
    fun list(): VaultListResponse {
        val published = items.findByStatus(VaultStatus.PUBLISHED)
        val courses = published.groupBy { it.courseCode }.map { (code, files) ->
            val papers = files.filter { it.kind == VaultKind.PAPER }
            VaultCourseSummary(code, files.maxBy { it.id ?: 0 }.courseName, papers.size, files.size - papers.size, papers.mapNotNull { it.year }.maxOrNull())
        }.sortedWith(compareByDescending<VaultCourseSummary> { it.papers + it.notes }.thenBy { it.name.lowercase() })
        return VaultListResponse(courses, courses.sumOf { it.papers }, courses.sumOf { it.notes })
    }

    /** One course's files: newest year first, undated last, in exam order within a year. Empty for a course with none yet. */
    fun course(courseCode: String): VaultCourseResponse {
        val code = CourseCode.of(courseCode)
        val files = items.findByCourseCodeAndStatus(code, VaultStatus.PUBLISHED)
        val name = nameOf(code) ?: throw VaultException(404, "Course not found")
        return VaultCourseResponse(code, name, files.sortedWith(compareByDescending<DMVaultItem> { it.year ?: 0 }.then(EXAM_ORDER)).map { it.toView() })
    }

    /** A file the student may open: any published one, or their own upload. */
    fun readable(id: Long, studentId: Long?): DMVaultItem? =
        items.findById(id).orElse(null)?.takeIf { it.status == VaultStatus.PUBLISHED || (studentId != null && it.studentId == studentId) }

    /** A file for the admin site, which knows its token from the database. */
    fun reviewable(id: Long, token: String): DMVaultItem? =
        items.findById(id).orElse(null)?.takeIf { MessageDigest.isEqual(it.reviewToken.toByteArray(), token.toByteArray()) }

    fun uploads(studentId: Long): List<VaultUploadView> = items.findByStudentIdOrderByIdDesc(studentId).map { it.toUploadView() }

    /** Stores an upload for review. Problems come back as a [VaultException] whose message the app shows as is. */
    fun upload(student: DMStudent, email: String, req: VaultUploadRequest, file: VaultFile): VaultUploadView {
        val studentId = student.id ?: bad("Student not found")
        val code = req.courseCode?.let { CourseCode.of(it) }.orEmpty()
        val name = nameOf(code) ?: bad("Pick the course from the list.")
        val kind = VaultKind.entries.find { it.name == req.kind?.trim()?.uppercase() } ?: bad("Pick exam paper or notes.")
        val exam = if (kind == VaultKind.PAPER) VaultExam.entries.find { it.name == req.exam?.trim()?.uppercase() } ?: bad("Pick which exam it was.") else null
        if (kind == VaultKind.PAPER && req.year == null) bad("Pick the year of the exam.")
        if (req.year != null && req.year !in FIRST_YEAR..LocalDate.now().year) bad("Check the year.")
        val title = req.title?.trim()?.takeIf { it.isNotEmpty() }
        if (kind == VaultKind.NOTE && (title?.length ?: 0) < 3) bad("Say what the notes cover.")
        if (title != null && title.length > MAX_TITLE) bad("Keep the title under $MAX_TITLE characters.")

        if (file.size > MAX_BYTES) throw VaultException(413, "The file is too big. Keep it under ${MAX_BYTES / (1024 * 1024)} MB.")
        if (!file.open().use { it.readNBytes(PDF_MAGIC.size) }.contentEquals(PDF_MAGIC)) bad("That file isn't a PDF.")
        val hash = sha256(file)
        if (items.existsBySha256AndStatusIn(hash, listOf(VaultStatus.PUBLISHED, VaultStatus.PENDING))) {
            throw VaultException(409, "This file is already in the vault or waiting for a check.")
        }
        if (items.countByStudentIdAndCreatedAtAfter(studentId, LocalDateTime.now().minusDays(1)) >= DAILY_LIMIT) {
            throw VaultException(429, "You've sent $DAILY_LIMIT today. Try again tomorrow.")
        }

        val key = "${UUID.randomUUID()}.pdf"
        file.open().use { storage.save(key, it, file.size) }
        val saved = try {
            items.saveAndFlush(DMVaultItem().apply {
                courseCode = code
                courseName = name.take(120)
                this.kind = kind
                this.exam = exam
                year = req.year
                solved = kind == VaultKind.PAPER && req.solved
                this.title = title
                fileKey = key
                fileSize = file.size
                sha256 = hash
                reviewToken = UUID.randomUUID().toString()
                this.studentId = studentId
                rollNumber = student.sid
                studentName = student.name
                userEmail = email
            })
        } catch (e: Exception) {
            runCatching { storage.delete(key) } // no row points at it
            throw e
        }
        log.info("vault upload saved id={} course={} kind={} bytes={}", saved.id, code, kind, file.size)
        return saved.toUploadView()
    }

    /** The name students know the course by: today's, or for an older course the one its papers carry. */
    private fun nameOf(code: String): String? {
        if (code.isEmpty()) return null
        val rows = subjects.findAll().filter { CourseCode.of(it.code) == code }
        val current = if (rows.isEmpty()) null else CourseCode.nameOf(code, rows)
        // Some rows are named only by their code (SC107-B)
        if (current != null && current != code) return current
        return items.findByCourseCodeAndStatus(code, VaultStatus.PUBLISHED).maxByOrNull { it.id ?: 0 }?.courseName ?: current
    }

    private fun sha256(file: VaultFile): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.open().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return HexFormat.of().formatHex(digest.digest())
    }

    private fun bad(message: String): Nothing = throw VaultException(400, message)

    private fun DMVaultItem.toView() = VaultItemView(id ?: 0, kind, exam, year, solved, title, fileSize)

    private fun DMVaultItem.toUploadView() =
        VaultUploadView(id ?: 0, courseCode, courseName, kind, exam, year, title, status, createdAt?.toString())
}
