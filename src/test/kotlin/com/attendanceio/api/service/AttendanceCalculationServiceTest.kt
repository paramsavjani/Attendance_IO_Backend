package com.attendanceio.api.service

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class AttendanceCalculationServiceTest {

    private val service = AttendanceCalculationService()

    @Test
    fun `can bunk all remaining classes when already safe`() {
        // 80 out of 100 is still above 75, so all 20 left can be skipped
        assertEquals(20, service.calculateBunkableClasses(80, 80, 100, 75))
    }

    @Test
    fun `bunkable count when just above the line`() {
        // need 75 total, have 60, so 15 of the last 30 must be attended
        assertEquals(15, service.calculateBunkableClasses(60, 70, 100, 75))
    }

    @Test
    fun `no bunks when 75 is out of reach`() {
        assertEquals(0, service.calculateBunkableClasses(20, 60, 100, 75))
    }

    @Test
    fun `classes needed to get back to 75`() {
        assertEquals(6, service.calculateClassesNeeded(6, 10, 75))
    }

    @Test
    fun `percentage is zero when no classes held`() {
        assertEquals(0.0, service.calculatePercentage(0, 0))
    }
}