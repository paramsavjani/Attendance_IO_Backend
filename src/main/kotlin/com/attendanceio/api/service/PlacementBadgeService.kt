package com.attendanceio.api.service

import com.attendanceio.api.application.placement.PlacementAccess
import com.attendanceio.api.application.placement.PlacementUpdatesAppAction
import com.attendanceio.api.repository.student.StudentRepositoryAppAction
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service

/**
 * Keeps the number on the app icon right while the app is closed: once an hour, every student whose unread placement
 * updates changed gets a silent message with the new number (the app's BadgeMessagingService applies it). Nothing is
 * shown as a notification. Off unless `app.placements.icon-badge-push` is on.
 */
@Service
class PlacementBadgeService(
    private val updates: PlacementUpdatesAppAction,
    private val students: StudentRepositoryAppAction,
    private val fcm: FcmNotificationService,
    @Value("\${app.placements.icon-badge-push:false}") private val enabled: Boolean
) {
    private val log = LoggerFactory.getLogger(PlacementBadgeService::class.java)

    /** The number last sent to each student. Lost on a restart, which only means one repeat of the same number. */
    private val lastSent = HashMap<Long, Int>()

    @Scheduled(cron = "0 20 * * * ?", zone = "Asia/Kolkata")
    fun refresh() {
        if (!enabled) return
        val targets = students.findAllWithFcmToken().filter { it.id != null && !it.fcmToken.isNullOrBlank() && PlacementAccess.allowed(it.email) }
        val totals = updates.unreadTotals(targets.map { it.id!! })
        var sent = 0
        for (s in targets) {
            val n = totals[s.id] ?: 0
            if (lastSent[s.id!!] == n) continue
            if (fcm.sendSilent(s.fcmToken!!, mapOf("type" to "icon_badge", "badge" to n.toString()))) {
                lastSent[s.id!!] = n
                sent++
            }
        }
        if (sent > 0) log.info("Icon badge refreshed for {} of {} students", sent, targets.size)
    }
}
