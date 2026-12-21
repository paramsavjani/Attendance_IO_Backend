package com.attendanceio.api.application.placement

import com.attendanceio.api.model.placement.DMPlacementSeen
import com.attendanceio.api.model.placement.PlacementListResponse
import com.attendanceio.api.repository.placement.PlacementSeenRepository
import org.springframework.stereotype.Component
import java.time.LocalDate
import java.time.ZoneId

/** How many placement updates each student hasn't opened yet, per company, for the badges in the app and on its icon. */
@Component
class PlacementUpdatesAppAction(
    private val placements: PlacementQueryAppAction,
    private val seen: PlacementSeenRepository
) {
    private fun today() = LocalDate.now(ZoneId.of("Asia/Kolkata"))

    private fun currentKeys(): Map<String, Set<String>> =
        today().let { day -> placements.all().associate { it.id to PlacementUpdates.keys(it, day) }.filterValues { it.isNotEmpty() } }

    private fun unread(current: Map<String, Set<String>>, rows: List<DMPlacementSeen>): Map<String, Int> {
        val seenKeys = rows.associate { it.companyId to it.seenKeys.split('\n').toSet() }
        return current.mapValues { (id, keys) -> (keys - seenKeys[id].orEmpty()).size }.filterValues { it > 0 }
    }

    /** Unread updates by company id; companies with none are left out. */
    fun unreadByCompany(studentId: Long): Map<String, Int> = unread(currentKeys(), seen.findByStudentId(studentId))

    /** The number for each student's app icon. */
    fun unreadTotals(studentIds: Collection<Long>): Map<Long, Int> {
        val current = currentKeys()
        val rows = seen.findAll().groupBy { it.studentId }
        return studentIds.associateWith { unread(current, rows[it].orEmpty()).values.sum() }
    }

    fun withUnread(list: PlacementListResponse, studentId: Long): PlacementListResponse {
        val unread = unreadByCompany(studentId)
        return list.copy(unreadUpdates = unread.values.sum(), companies = list.companies.map { it.copy(unreadUpdates = unread[it.id] ?: 0) })
    }

    /** Marks one company's updates as seen, or every company's when [companyId] is null. */
    fun markSeen(studentId: Long, companyId: String?) {
        val current = currentKeys()
        val open = if (companyId == null) unreadByCompany(studentId).keys else setOf(companyId)
        open.forEach { id -> current[id]?.let { seen.upsert(studentId, id, it.joinToString("\n")) } }
    }
}
