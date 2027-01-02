package com.attendanceio.api.model.vault

import com.attendanceio.api.model.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Index
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint

enum class VaultKind { PAPER, NOTE }

enum class VaultExam { INSEM_1, INSEM_2, MIDSEM, ENDSEM, QUIZ, OTHER }

/** PENDING until someone checks it on the admin site; only PUBLISHED items are shown to other students. */
enum class VaultStatus { PENDING, PUBLISHED, REJECTED }

/**
 * One file in the Acad Vault: a past exam paper or a set of notes for a course, always a PDF. The uploader is kept so
 * an upload can be checked, and is never sent to other students. Papers from the old AcadVault have no uploader.
 */
@Entity
@Table(
    name = "vault_item",
    indexes = [
        Index(name = "idx_vault_item_course", columnList = "course_code"),
        Index(name = "idx_vault_item_status", columnList = "status"),
        Index(name = "idx_vault_item_student", columnList = "student_id")
    ],
    uniqueConstraints = [UniqueConstraint(name = "uk_vault_item_file", columnNames = ["file_key"])]
)
class DMVaultItem : BaseEntity() {
    /** As in [com.attendanceio.api.application.course.CourseCode]: without the section. May be a course no longer offered. */
    @Column(name = "course_code", nullable = false, length = 20)
    var courseCode: String = ""

    @Column(name = "course_name", nullable = false, length = 120)
    var courseName: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, columnDefinition = "varchar(10) not null")
    var kind: VaultKind = VaultKind.PAPER

    /** Set for papers only. */
    @Enumerated(EnumType.STRING)
    @Column(name = "exam", columnDefinition = "varchar(10)")
    var exam: VaultExam? = null

    /** The calendar year of the exam; null when the paper doesn't say. */
    @Column(name = "exam_year")
    var year: Int? = null

    /** The file has the answers too. */
    @Column(name = "solved", nullable = false)
    var solved: Boolean = false

    /** What the notes cover, or what sets a paper apart ("Set A"). */
    @Column(name = "title", length = 120)
    var title: String? = null

    /** Object name in storage: `<uuid>.pdf`. */
    @Column(name = "file_key", nullable = false, length = 60)
    var fileKey: String = ""

    @Column(name = "file_size", nullable = false)
    var fileSize: Long = 0

    /** Spots the same file sent twice. */
    @Column(name = "sha256", nullable = false, length = 64)
    var sha256: String = ""

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, columnDefinition = "varchar(10) not null")
    var status: VaultStatus = VaultStatus.PENDING

    /** The admin site opens the file with this, so it can show one that isn't published yet. */
    @Column(name = "review_token", nullable = false, length = 36)
    var reviewToken: String = ""

    @Column(name = "student_id")
    var studentId: Long? = null

    @Column(name = "roll_number", length = 20)
    var rollNumber: String? = null

    @Column(name = "student_name", length = 255)
    var studentName: String? = null

    @Column(name = "user_email", length = 255)
    var userEmail: String? = null
}
