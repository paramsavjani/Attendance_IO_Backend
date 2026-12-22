package com.attendanceio.api.service

import com.attendanceio.api.application.placement.PlacementAccess
import com.attendanceio.api.application.placement.PlacementNotificationText
import com.attendanceio.api.application.placement.PlacementQueryAppAction
import com.attendanceio.api.application.placement.PlacementUpdates
import com.attendanceio.api.repository.placement.PlacementAnnouncedRepository
import com.attendanceio.api.repository.student.StudentRepositoryAppAction
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Notifies DAU students about new companies, shortlists and results (see PlacementUpdates), one message per company,
 * unless they turned placement notifications off in Profile. New dates and reopened registrations only count on the badges. New data is picked up within minutes of an import, between 8 AM and
 * 11 PM; anything imported at night waits for the morning. The first run only notes what is already there, so turning
 * this on never announces old news. Off unless `app.placements.update-push` is on.
 */
@Service
class PlacementNotificationService(
    private val placements: PlacementQueryAppAction,
    private val announced: PlacementAnnouncedRepository,
    private val students: StudentRepositoryAppAction,
    private val fcm: FcmNotificationService,
    @Value("\${app.placements.update-push:false}") private val enabled: Boolean
) {
    companion object {
        /** More companies than this with news at once become a single notification. */
        const val MAX_SEPARATE = 4
    }

    private val log = LoggerFactory.getLogger(PlacementNotificationService::class.java)

    @Scheduled(cron = "0 5/10 8-22 * * ?", zone = "Asia/Kolkata")
    fun announce() = announce(LocalDateTime.now(ZoneId.of("Asia/Kolkata")))

    internal fun announce(now: LocalDateTime) {
        if (!enabled) return
        val firstRun = announced.count() == 0L
        // Claimed before sending: if the server stops halfway, some students miss a message, but nobody gets it twice
        val news = placements.all().mapNotNull { c ->
            val fresh = PlacementUpdates.of(c, now.toLocalDate()).filter { announced.claim(c.id, it.key) == 1 }
            if (fresh.isEmpty()) null else PlacementNotificationText.forCompany(c, fresh)?.let { c.name to it }
        }
        if (firstRun) {
            log.info("Placement notifications are on; {} companies' current updates noted without sending", news.size)
            return
        }
        if (news.isEmpty()) return
        val messages = if (news.size > MAX_SEPARATE) listOf(PlacementNotificationText.forMany(news.map { it.first })) else news.map { it.second }
        val tokens = students.findAllWithFcmToken()
            .filter { it.placementNotificationsEnabled && PlacementAccess.allowed(it.email) }
            .mapNotNull { it.fcmToken?.takeIf(String::isNotBlank) }
            .distinct()
        for (m in messages) {
            val sent = fcm.sendToMany(tokens, m.title, m.body, mapOf("type" to "placement_update", "route" to m.route))
            log.info("Placement notification \"{}\" sent to {}/{} students", m.title, sent, tokens.size)
        }
    }
}
