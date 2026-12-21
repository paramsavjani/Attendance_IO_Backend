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

    private fun seenKeys(rows: List<DMPlacementSeen>): Map<String, Set<String>> =
        rows.associate { it.companyId to it.seenKeys.split('\n').toSet() }

    /** Unread updates by company id, then by the tab they are on; companies and tabs with none are left out. */
    private fun unread(current: Map<String, Set<String>>, rows: List<DMPlacementSeen>): Map<String, Map<String, Int>> {
        val seenKeys = seenKeys(rows)
        return current.mapValues { (id, keys) -> (keys - seenKeys[id].orEmpty()).groupingBy(PlacementUpdates::tabOf).eachCount() }
            .filterValues { it.isNotEmpty() }
    }

    fun unreadByCompany(studentId: Long): Map<String, Map<String, Int>> = unread(currentKeys(), seen.findByStudentId(studentId))

    /** The number for each student's app icon. */
    fun unreadTotals(studentIds: Collection<Long>): Map<Long, Int> {
        val current = currentKeys()
        val rows = seen.findAll().groupBy { it.studentId }
        return studentIds.associateWith { unread(current, rows[it].orEmpty()).values.sumOf { it.values.sum() } }
    }

    fun withUnread(list: PlacementListResponse, studentId: Long): PlacementListResponse {
        val unread = unreadByCompany(studentId)
        return list.copy(
            unreadUpdates = unread.values.sumOf { it.values.sum() },
            companies = list.companies.map { c -> unread[c.id].orEmpty().let { c.copy(unreadUpdates = it.values.sum(), unreadByTab = it) } }
        )
    }

    /** Marks every company's updates as seen. */
    fun markAllSeen(studentId: Long) {
        val current = currentKeys()
        unread(current, seen.findByStudentId(studentId)).keys.forEach { seen.upsert(studentId, it, current.getValue(it).joinToString("\n")) }
    }

    /** Marks one company's updates as seen: those on [tab], or all of them when it is null (apps without tab numbers). */
    fun markSeen(studentId: Long, companyId: String, tab: String?) {
        val keys = currentKeys()[companyId] ?: return
        val before = if (tab == null) emptySet() else seenKeys(seen.findByStudentId(studentId))[companyId].orEmpty()
        val now = keys.filter { tab == null || it in before || PlacementUpdates.tabOf(it) == tab }
        if (now.any { it !in before }) seen.upsert(studentId, companyId, now.joinToString("\n"))
    }
}
