package com.attendanceio.api.service

import com.attendanceio.api.model.timetable.DMStudentTimetable
import com.attendanceio.api.model.timetable.DMWeekDay
import com.attendanceio.api.repository.student.StudentRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import java.time.DayOfWeek
import java.time.LocalDate

class ClassCalculationServiceTest {
    private val service = ClassCalculationService(
        "2026-07-22", "2026-11-20",
        "202601|202603|202604|202605|202606|202631|202632=2026-11-27",
        Mockito.mock(StudentRepository::class.java)
    )
    private val nov20 = LocalDate.parse("2026-11-20")
    private val nov27 = LocalDate.parse("2026-11-27")

    @Test
    fun `senior batches and first-year PG end on 20 Nov, first-year BTech and BS-MS on 27 Nov`() {
        assertEquals(nov20, service.endDateFor("202303046"))
        assertEquals(nov20, service.endDateFor("202401001"))
        assertEquals(nov20, service.endDateFor("202501001"))
        assertEquals(nov20, service.endDateFor("202611001"))
        assertEquals(nov27, service.endDateFor("202601001"))
        assertEquals(nov27, service.endDateFor("202631005"))
        assertEquals(nov20, service.endDateFor(null))
    }

    @Test
    fun `classes are over the day after the last class day`() {
        val mon23 = LocalDate.parse("2026-11-23")
        assertFalse(service.classesOverFor("202303046", nov20))
        assertTrue(service.classesOverFor("202303046", mon23))
        assertFalse(service.classesOverFor("202601001", mon23))
        assertTrue(service.classesOverFor("202601001", LocalDate.parse("2026-11-30")))
    }

    @Test
    fun `a first-year total keeps counting the week after 20 Nov`() {
        val mondays = listOf(DayOfWeek.MONDAY)
        val dec1 = LocalDate.parse("2026-12-01")
        val senior = service.calculateTotalClassesFromDays(mondays, dec1, service.endDateFor("202303046"))
        val firstYear = service.calculateTotalClassesFromDays(mondays, dec1, service.endDateFor("202601001"))
        assertEquals(senior + 1, firstYear) // Monday 23 Nov
    }

    @Test
    fun `no timetable entries count zero classes`() {
        assertEquals(0, service.calculateTotalClasses(emptyList(), nov20))
        assertEquals(0, service.calculateTotalClassesFromDays(emptyList(), nov20))
    }

    @Test
    fun `a day before the configured start date counts nothing`() {
        val monday = listOf(DayOfWeek.MONDAY)
        assertEquals(0, service.calculateTotalClassesFromDays(monday, LocalDate.parse("2026-07-01")))
    }

    @Test
    fun `the count stops at the configured end date`() {
        val monday = listOf(DayOfWeek.MONDAY)
        val upToEnd = service.calculateTotalClassesFromDays(monday, nov20)
        val later = service.calculateTotalClassesFromDays(monday, LocalDate.parse("2027-01-30"))
        assertEquals(upToEnd, later)
    }

    @Test
    fun `cancelled dates are skipped`() {
        val monday = listOf(DayOfWeek.MONDAY)
        val plain = service.calculateTotalClassesFromDays(monday, nov20)
        val cancelled = service.countScheduledClassesExcludingDates(
            timetable(listOf("MONDAY")), nov20, setOf(LocalDate.parse("2026-07-27"))
        )
        assertEquals(plain - 1, cancelled)
    }

    @Test
    fun `a window counts only the dates inside it`() {
        val slots = timetable(listOf("MONDAY"))
        val oct5 = LocalDate.parse("2026-10-05")
        val oct19 = LocalDate.parse("2026-10-19")
        assertEquals(3, service.countScheduledClassesBetween(slots, oct5, oct19))
        assertEquals(2, service.countScheduledClassesBetween(slots, oct5, oct19, setOf(oct5)))
        assertEquals(0, service.countScheduledClassesBetween(slots, oct19.plusDays(1), oct19))
    }

    @Test
    fun `an unknown weekday is ignored instead of breaking the count`() {
        assertEquals(0, service.calculateTotalClasses(timetable(listOf("FUNDAY")), nov20))
        assertEquals(1, service.calculateTotalClasses(timetable(listOf("MONDAY", "FUNDAY")), LocalDate.parse("2026-07-27")))
    }

    @Test
    fun `the longest matching batch prefix wins`() {
        val overlapping = ClassCalculationService(
            "2026-07-22", "2026-11-20",
            "2026=2026-11-27;202601=2026-11-20",
            Mockito.mock(StudentRepository::class.java)
        )
        assertEquals(nov20, overlapping.endDateFor("202601001"))
        assertEquals(nov27, overlapping.endDateFor("202611001"))
    }

    @Test
    fun `a blank configuration counts zero instead of throwing`() {
        val blank = ClassCalculationService("", "", "", Mockito.mock(StudentRepository::class.java))
        val monday = listOf(DayOfWeek.MONDAY)
        assertEquals(0, blank.calculateTotalClassesFromDays(monday, nov20))
        assertEquals(null, blank.getConfiguredStartDate())
        assertEquals(null, blank.getConfiguredEndDate())
    }

    @Test
    fun `an unparseable date disables the start window`() {
        val bad = ClassCalculationService("2026-13-40", "2026-11-20", "", Mockito.mock(StudentRepository::class.java))
        assertEquals(null, bad.getConfiguredStartDate())
        assertEquals(nov20, bad.getConfiguredEndDate())
    }

    private fun timetable(days: List<String>) = days.map { name ->
        DMStudentTimetable().apply { day = DMWeekDay().apply { this.name = name } }
    }
}
