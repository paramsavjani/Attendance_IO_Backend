package com.attendanceio.api.model.vault

data class VaultCourseSummary(
    val code: String,
    val name: String,
    val papers: Int,
    val notes: Int,
    /** Newest exam year among its papers. */
    val latestYear: Int?
)

data class VaultListResponse(val courses: List<VaultCourseSummary>, val totalPapers: Int, val totalNotes: Int)

/** One file as students see it: nothing about who sent it. */
data class VaultItemView(
    val id: Long,
    val kind: VaultKind,
    val exam: VaultExam?,
    val year: Int?,
    val solved: Boolean,
    val title: String?,
    val fileSize: Long
)

data class VaultCourseResponse(val code: String, val name: String, val items: List<VaultItemView>)

/** The caller's own upload and where it stands. */
data class VaultUploadView(
    val id: Long,
    val courseCode: String,
    val courseName: String,
    val kind: VaultKind,
    val exam: VaultExam?,
    val year: Int?,
    val title: String?,
    val status: VaultStatus,
    val submittedAt: String?
)

data class VaultUploadRequest(
    val courseCode: String?,
    val kind: String?,
    val exam: String?,
    val year: Int?,
    val solved: Boolean,
    val title: String?
)
