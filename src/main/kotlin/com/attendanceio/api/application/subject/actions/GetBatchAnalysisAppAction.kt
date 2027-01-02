package com.attendanceio.api.application.subject.actions

import com.attendanceio.api.model.subject.BatchAnalysisEntry
import com.attendanceio.api.model.subject.BatchAnalysisResponse
import com.attendanceio.api.model.subject.BatchGroupStats
import com.attendanceio.api.model.subject.BranchAnalysisEntry
import com.attendanceio.api.model.subject.DegreeAnalysisEntry
import com.attendanceio.api.repository.attendance.InstituteAttendanceRepositoryAppAction
import org.springframework.cache.annotation.Cacheable
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * Official attendance of each degree's students grouped by admission batch (sid digits 1-4)
 * and branch (sid digits 5-6). A student's attendance is their overall official
 * percentage across all their subjects; group averages are averages over students.
 */
@Component
@Transactional(readOnly = true)
class GetBatchAnalysisAppAction(
    private val instituteAttendanceRepositoryAppAction: InstituteAttendanceRepositoryAppAction
) {
    @Cacheable(value = ["subjectAnalysis"], key = "'batches'")
    fun execute(): BatchAnalysisResponse {
        val rows = instituteAttendanceRepositoryAppAction.getStudentOverallAttendance()
            .map { row -> (row[0] as String) to (row[1] as Number).toDouble() }
        val academicStartYear = AcademicCalendar.startYear()

        val degrees = DEGREES.map { degree ->
            val students = rows.filter { (prefix, _) -> degree.owns(prefix.drop(4)) }
            DegreeAnalysisEntry(degree.name, batchesOf(degree, students, academicStartYear))
        }
        return BatchAnalysisResponse(
            academicYear = AcademicCalendar.label(academicStartYear),
            batches = degrees.first().batches,
            degrees = degrees.filter { it.batches.isNotEmpty() }
        )
    }

    private fun batchesOf(degree: Degree, rows: List<Pair<String, Double>>, academicStartYear: Int): List<BatchAnalysisEntry> =
        rows.groupBy { (prefix, _) -> prefix.take(4) }
            .mapNotNull { (batch, students) ->
                val batchYear = batch.toIntOrNull() ?: return@mapNotNull null
                val branches = students.groupBy { (prefix, _) -> prefix }
                    .map { (prefix, branchStudents) ->
                        val code = prefix.drop(4)
                        BranchAnalysisEntry(
                            code = code,
                            sidPrefix = prefix,
                            label = degree.labels[code],
                            stats = statsOf(branchStudents.map { it.second })
                        )
                    }
                    .sortedBy { it.code }
                BatchAnalysisEntry(
                    batch = batch,
                    yearOfStudy = AcademicCalendar.yearOfStudy(batchYear, academicStartYear),
                    stats = statsOf(students.map { it.second }),
                    branches = branches
                )
            }
            // Batches past the degree's length are a handful of extended students.
            .filter { it.yearOfStudy in 1..degree.years }
            .sortedBy { it.yearOfStudy }

    /** [labels] names the programme codes (sid digits 5-6) of a degree that takes [years] years. */
    private class Degree(val name: String, val years: Int, val labels: Map<String, String>, val anyCode: Regex? = null) {
        fun owns(code: String) = code in labels || anyCode?.matches(code) == true
    }

    private fun statsOf(percentages: List<Double>): BatchGroupStats {
        val sorted = percentages.sorted()
        val n = sorted.size
        val median = if (n % 2 == 1) sorted[n / 2] else (sorted[n / 2 - 1] + sorted[n / 2]) / 2
        return BatchGroupStats(
            students = n,
            averageAttendance = round2(sorted.average()),
            medianAttendance = round2(median),
            below70Count = sorted.count { it < 70.0 }
        )
    }

    private fun round2(v: Double): Double = Math.round(v * 100.0) / 100.0

    companion object {
        /**
         * B.Tech branch codes (sid digits 5-6); unknown codes are shown by number.
         * Matched against first-semester PC1-<programme> enrolments of the 2026 batch.
         */
        val BRANCH_LABELS = mapOf(
            "01" to "ICT / ICT-CS",
            "03" to "MnC",
            "04" to "EVD",
            "05" to "CS-AI",
            "06" to "ECE-AI"
        )

        /**
         * B.Tech first. Codes matched to the official curricula by the first-semester courses each one takes. Ph.D.
         * (21) is left out: it has so few students that an average would give away individuals.
         */
        private val DEGREES = listOf(
            Degree("B.Tech", 4, BRANCH_LABELS, anyCode = Regex("0[0-9]")),
            Degree("BS-MS", 5, mapOf("31" to "DS & AI", "32" to "IT")),
            Degree("M.Sc", 2, mapOf("12" to "IT", "18" to "Data Science", "19" to "Agriculture Analytics")),
            Degree("M.Tech", 2, mapOf("11" to "ICT"))
        )
    }
}
