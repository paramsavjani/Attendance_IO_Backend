package com.attendanceio.api.subject

import com.attendanceio.api.application.subject.actions.SubjectAttendanceStatsCalculator
import com.attendanceio.api.model.subject.SubjectStudentEntry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SubjectAttendanceStatsCalculatorTest {

    private fun student(id: String, pct: Double, absent: Int, total: Int = 40) = SubjectStudentEntry(
        studentId = id,
        rollNumber = id,
        studentName = "Student $id",
        totalClasses = total,
        presentClasses = total - absent,
        absentClasses = absent,
        attendancePercentage = pct
    )

    @Test
    fun `no students gives no stats`() {
        assertNull(SubjectAttendanceStatsCalculator.compute(emptyList()))
    }

    @Test
    fun `one student gives zero spread and one histogram entry`() {
        val stats = SubjectAttendanceStatsCalculator.compute(listOf(student("1", 80.0, 8)))!!
        assertEquals(80.0, stats.mean)
        assertEquals(80.0, stats.median)
        assertEquals(0.0, stats.standardDeviation)
        assertEquals(0.0, stats.iqr)
        assertEquals("80-90", stats.modeRange)
        assertEquals(1, stats.histogram.sumOf { it.count })
    }

    @Test
    fun `quartiles and median interpolate between sorted values`() {
        val stats = SubjectAttendanceStatsCalculator.compute(
            listOf(student("1", 100.0, 0), student("2", 50.0, 20), student("3", 75.0, 10), student("4", 60.0, 16))
        )!!
        assertEquals(71.25, stats.mean)
        assertEquals(67.5, stats.median)
        assertEquals(57.5, stats.q1)
        assertEquals(81.25, stats.q3)
        assertEquals(23.75, stats.iqr)
        assertEquals(18.83, stats.standardDeviation)
    }

    @Test
    fun `pass and borderline counts use the 70 and 75 lines`() {
        val stats = SubjectAttendanceStatsCalculator.compute(
            listOf(student("1", 69.9, 12), student("2", 70.0, 12), student("3", 74.9, 10), student("4", 75.0, 10))
        )!!
        assertEquals(1, stats.below70Count)
        assertEquals(2, stats.borderlineCount)
    }

    @Test
    fun `full attendance is counted and lands in the last bucket`() {
        val stats = SubjectAttendanceStatsCalculator.compute(listOf(student("1", 100.0, 0)))!!
        assertEquals(1, stats.fullAttendanceCount)
        assertEquals(1, stats.histogram.last().count)
        assertEquals(0, stats.histogram[8].count)
        assertEquals(1, stats.bands.last().count)
    }

    @Test
    fun `bands cover every student once`() {
        val stats = SubjectAttendanceStatsCalculator.compute(
            listOf(student("1", 10.0, 36), student("2", 55.0, 18), student("3", 95.0, 2))
        )!!
        assertEquals(3, stats.bands.sumOf { it.count })
        assertEquals(1, stats.bands[0].count)
        assertEquals(1, stats.bands[1].count)
        assertEquals(1, stats.bands[5].count)
    }

    @Test
    fun `an outlier is left out of the trimmed mean`() {
        val stats = SubjectAttendanceStatsCalculator.compute(
            listOf(student("1", 10.0, 36), student("2", 80.0, 8), student("3", 82.0, 7),
                student("4", 84.0, 6), student("5", 99.0, 0))
        )!!
        assertEquals(82.0, stats.trimmedMean)
        assertEquals(1, stats.lowOutlierCount)
        assertEquals(1, stats.highOutlierCount)
        assertEquals(74.0, stats.outlierLowerBound)
        assertEquals(90.0, stats.outlierUpperBound)
    }

    @Test
    fun `absence distribution is sorted by absent count`() {
        val stats = SubjectAttendanceStatsCalculator.compute(
            listOf(student("1", 80.0, 8), student("2", 60.0, 16), student("3", 60.0, 16), student("4", 50.0, 20))
        )!!
        assertEquals(listOf(8, 16, 20), stats.absenceDistribution.map { it.absences })
        assertEquals(listOf(1, 2, 1), stats.absenceDistribution.map { it.count })
        assertEquals(15.0, stats.averageAbsences)
        assertEquals(16.0, stats.medianAbsences)
        assertEquals(40, stats.maxClassesConducted)
    }
}
