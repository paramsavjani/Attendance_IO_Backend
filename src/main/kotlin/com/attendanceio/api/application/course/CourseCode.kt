package com.attendanceio.api.application.course

import com.attendanceio.api.model.subject.DMSubject

/**
 * A course across sections and years. `subjects` has one row per section and semester (IT304-A, IT304-B, again next
 * year); reviews belong to the course, IT304. Only a single-letter section is dropped: combined codes
 * (EL505 - EL403) and programme variants (PC1-ICT) are courses of their own.
 */
object CourseCode {
    private val SECTION = Regex("^([A-Z]{2}\\d{3,4})-[A-Z]$")
    private val SECTION_IN_NAME = Regex("\\s*\\(Sec [A-Z]\\)\\s*$", RegexOption.IGNORE_CASE)

    fun of(subjectCode: String): String {
        val code = subjectCode.uppercase().filterNot { it.isWhitespace() }
        return SECTION.find(code)?.groupValues?.get(1) ?: code
    }

    /** The subject's name without its section, or null when the name is only the code again (the 2025 rows). */
    fun nameOf(subjectCode: String, subjectName: String): String? =
        subjectName.replace(SECTION_IN_NAME, "").trim().takeIf { it.isNotEmpty() && of(it) != of(subjectCode) }

    /** The newest real name among a course's rows, or its code when none has one. */
    fun nameOf(code: String, rows: List<DMSubject>): String =
        rows.sortedByDescending { it.id }.firstNotNullOfOrNull { nameOf(it.code, it.name) } ?: code
}
