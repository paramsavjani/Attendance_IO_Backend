package com.attendanceio.api.application.vault

import com.attendanceio.api.config.StorageProperties
import com.attendanceio.api.model.student.DMStudent
import com.attendanceio.api.model.subject.DMSubject
import com.attendanceio.api.model.vault.DMVaultItem
import com.attendanceio.api.model.vault.VaultExam
import com.attendanceio.api.model.vault.VaultItemView
import com.attendanceio.api.model.vault.VaultKind
import com.attendanceio.api.model.vault.VaultStatus
import com.attendanceio.api.model.vault.VaultUploadRequest
import com.attendanceio.api.repository.subject.SubjectRepository
import com.attendanceio.api.repository.vault.VaultItemRepository
import com.attendanceio.api.service.VaultStorageService
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.io.InputStream
import java.time.LocalDate
import java.util.Optional
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VaultAppActionTest {
    private class MemoryStorage : VaultStorageService(StorageProperties()) {
        val files = mutableMapOf<String, ByteArray>()
        override fun save(key: String, content: InputStream, size: Long) { files[key] = content.readAllBytes() }
        override fun delete(key: String) { files.remove(key) }
    }

    private val saved = mutableListOf<DMVaultItem>()
    private var failSave = false
    private val items = mock(VaultItemRepository::class.java) { call ->
        when (call.method.name) {
            "saveAndFlush" -> if (failSave) throw IllegalStateException("db down") else (call.arguments[0] as DMVaultItem).also { it.id = 100L + saved.size; saved += it }
            "countByStudentIdAndCreatedAtAfter" -> saved.size.toLong()
            "existsBySha256AndStatusIn" -> saved.any { it.sha256 == call.arguments[0] && it.status in (call.arguments[1] as Collection<*>) }
            "findByStatus" -> published
            "findByCourseCodeAndStatus" -> published.filter { it.courseCode == call.arguments[0] }
            "findById" -> Optional.ofNullable((published + saved).find { it.id == call.arguments[0] })
            else -> null
        }
    }
    private val subjects = mock(SubjectRepository::class.java)
    private val storage = MemoryStorage()
    private val vault = VaultAppAction(items, subjects, storage)
    private val student = DMStudent().apply { id = 7; sid = "202301001"; name = "A Student" }

    private fun paper(id: Long, code: String, name: String, year: Int?, exam: VaultExam, solved: Boolean = false) = DMVaultItem().apply {
        this.id = id; courseCode = code; courseName = name; this.year = year; this.exam = exam; this.solved = solved; status = VaultStatus.PUBLISHED; reviewToken = "t$id"
    }
    private val published = listOf(
        paper(1, "SC217", "Electromagnetic Theory", 2016, VaultExam.ENDSEM), paper(2, "SC217", "Electromagnetic Theory", 2017, VaultExam.INSEM_2, solved = true),
        paper(3, "SC217", "Electromagnetic Theory", 2017, VaultExam.INSEM_2), paper(4, "SC217", "Electromagnetic Theory", null, VaultExam.INSEM_1),
        paper(5, "SC217", "Electromagnetic Theory", 2017, VaultExam.INSEM_1), paper(6, "SC107", "Calculus", 2021, VaultExam.MIDSEM),
        paper(7, "EL213", "Analog Circuits", 2015, VaultExam.ENDSEM)
    )

    init {
        fun subject(id: Long, code: String, name: String) = DMSubject().apply { this.id = id; this.code = code; this.name = name }
        `when`(subjects.findAll()).thenReturn(listOf(
            subject(1, "SC217-A", "Electromagnetic Theory (Sec A)"), subject(2, "SC107-B", "SC107-B"), subject(3, "IE406", "Machine Learning")))
    }

    private fun pdf(text: String = "x") = "%PDF-1.7 $text".toByteArray().let { b -> VaultFile(b.size.toLong()) { b.inputStream() } }
    private fun request(course: String? = "sc217-b", kind: String? = "PAPER", exam: String? = "ENDSEM", year: Int? = 2026, title: String? = null) =
        VaultUploadRequest(course, kind, exam, year, solved = true, title = title)
    private fun refused(status: Int, req: VaultUploadRequest = request(), file: VaultFile = pdf()) {
        assertEquals(status, assertFailsWith<VaultException> { vault.upload(student, "s@dau.ac.in", req, file) }.status)
        assertTrue(storage.files.isEmpty())
    }

    @Test
    fun `lists courses by how much they have`() {
        val list = vault.list()
        assertEquals(listOf("SC217", "EL213", "SC107"), list.courses.map { it.code })
        assertEquals(5, list.courses.first().papers)
        assertEquals(2017, list.courses.first().latestYear)
        assertEquals(7, list.totalPapers)
    }

    @Test
    fun `a course shows newest year first and undated last`() {
        assertEquals(listOf(5L, 3L, 2L, 1L, 4L), vault.course("SC217-A").items.map { it.id })
        assertEquals("Calculus", vault.course("SC107").name, "a code-only subject name gives way to the papers' name")
        assertEquals("Analog Circuits", vault.course("EL213").name, "an older course still opens")
        assertTrue(vault.course("IE406").items.isEmpty())
        assertEquals(404, assertFailsWith<VaultException> { vault.course("XX999") }.status)
    }

    @Test
    fun `students are never told who sent a file`() {
        assertEquals(setOf("id", "kind", "exam", "year", "solved", "title", "fileSize"), VaultItemView::class.java.declaredFields.map { it.name }.toSet())
    }

    @Test
    fun `an upload waits for a check and only its sender can open it`() {
        val view = vault.upload(student, "s@dau.ac.in", request(), pdf())
        assertEquals(VaultStatus.PENDING, view.status)
        assertEquals("SC217", view.courseCode)
        assertEquals("Electromagnetic Theory", view.courseName)
        assertEquals(1, storage.files.size)
        assertNotNull(vault.readable(view.id, 7))
        assertNull(vault.readable(view.id, 8))
        assertNull(vault.readable(view.id, null))
        assertNotNull(vault.readable(1, 8))
        assertNotNull(vault.reviewable(view.id, saved.single().reviewToken))
        assertNull(vault.reviewable(view.id, ""))
    }

    @Test
    fun `notes need a title, not an exam`() {
        val note = vault.upload(student, "s@dau.ac.in", request(course = "IE406", kind = "note", exam = "ENDSEM", year = null, title = " Unit 1 to 3 "), pdf())
        assertEquals(VaultKind.NOTE, note.kind)
        assertNull(note.exam)
        assertEquals("Unit 1 to 3", note.title)
        assertFalse(saved.single().solved)
    }

    @Test
    fun `bad uploads are refused and leave nothing behind`() {
        refused(400, request(course = "XX999"))
        refused(400, request(course = null))
        refused(400, request(exam = null))
        refused(400, request(year = null))
        refused(400, request(year = LocalDate.now().year + 1))
        refused(400, request(kind = "NOTE", title = ""))
        refused(400, file = "MZ not a pdf".toByteArray().let { b -> VaultFile(b.size.toLong()) { b.inputStream() } })
        refused(413, file = VaultFile(VaultAppAction.MAX_BYTES + 1) { "%PDF-".byteInputStream() })
        failSave = true
        assertFailsWith<IllegalStateException> { vault.upload(student, "s@dau.ac.in", request(), pdf()) }
        assertTrue(storage.files.isEmpty())
    }

    @Test
    fun `the same file is taken once, and there is a daily limit`() {
        vault.upload(student, "s@dau.ac.in", request(), pdf("same"))
        assertEquals(409, assertFailsWith<VaultException> { vault.upload(student, "s@dau.ac.in", request(), pdf("same")) }.status)
        saved.single().status = VaultStatus.REJECTED
        vault.upload(student, "s@dau.ac.in", request(), pdf("same"))
        repeat(VaultAppAction.DAILY_LIMIT - 2) { vault.upload(student, "s@dau.ac.in", request(), pdf("n$it")) }
        assertEquals(429, assertFailsWith<VaultException> { vault.upload(student, "s@dau.ac.in", request(), pdf("one more")) }.status)
    }
}
