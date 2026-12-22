package com.attendanceio.api.service

import com.attendanceio.api.application.placement.PlacementQueryAppAction
import com.attendanceio.api.application.placement.mail.MailText
import com.attendanceio.api.application.placement.mail.PlacementMailAi
import com.attendanceio.api.application.placement.mail.PlacementMailReader
import com.attendanceio.api.application.placement.mail.PlacementMailUpdates
import com.attendanceio.api.model.placement.DMPlacementMail
import com.attendanceio.api.model.placement.PlacementMailRequest
import com.attendanceio.api.repository.placement.PlacementMailRepository
import com.attendanceio.api.repository.student.StudentRepositoryAppAction
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.time.ZoneId
import java.util.Base64

/**
 * Takes in one placement-cell mail from the Google script and reads it. With `mail-auto-approve` on, a mail that was
 * read without doubt is approved right away; every other one waits for the admin site or the nightly check, and
 * students see and hear nothing of it until then.
 */
@Service
class PlacementMailIntakeService(
    private val mails: PlacementMailRepository,
    private val placements: PlacementQueryAppAction,
    private val students: StudentRepositoryAppAction,
    private val ai: PlacementMailAi,
    private val fcm: FcmNotificationService,
    private val json: JsonMapper,
    @Value("\${app.placements.mail-reviewer-sid:}") private val reviewerSid: String,
    @Value("\${app.placements.mail-auto-approve:false}") private val autoApprove: Boolean = false
) {
    companion object {
        /** Drives announced by mail get ids from here up, clear of the portal's and the daily check's. */
        const val EVENT_ID_BASE = 20_000_000
        private val SENDERS = setOf("spc@dau.ac.in", "placement_website@dau.ac.in")
        /** Notes that don't put in doubt what was read. Any other note keeps a mail waiting. */
        private val HARMLESS = Regex(
            "Job description files are added by .*|The mail also asks students to fill a Google form\\.|These are interim results; .*|" +
                "The mail doesn't say which round .*|The mail gives no package \\(CTC\\)\\.|The package isn't clear for everyone, .*|" +
                ".* already has \\d+ drive\\(s\\); .*|\\d+ of \\d+ students aren't on the app, .*"
        )
        private val IST = ZoneId.of("Asia/Kolkata")
    }

    private val log = LoggerFactory.getLogger(PlacementMailIntakeService::class.java)

    /** The mail's status, or "REFUSED" when it isn't one from the placement cell. Sending it again changes nothing. */
    fun take(r: PlacementMailRequest): String {
        val sender = Regex("""<([^<>]+)>\s*$""").find(r.from)?.groupValues?.get(1) ?: r.from
        if (sender.trim().lowercase() !in SENDERS || r.messageId.isBlank() || r.messageId.length > 64 || r.receivedAt <= 0) return "REFUSED"
        if (mails.existsByMessageId(r.messageId)) return "KNOWN"

        val received = Instant.ofEpochMilli(r.receivedAt)
        val day = received.atZone(IST).toLocalDate()
        val body = MailText.own(r.html, r.text)
        val rows = mutableListOf<List<String>>()
        val unread = r.attachments.mapNotNull { a ->
            val ok = a.data != null && runCatching { rows += MailText.sheetRows(Base64.getDecoder().decode(a.data)) }.onFailure { log.warn("Can't read a mail's attachment: {}", it.message) }.isSuccess
            a.name.take(120).takeIf { !ok }
        }
        val companies = placements.all()
        val reader = PlacementMailReader(companies) { sids -> students.findBySids(sids).mapNotNull { s -> s.name?.let { s.sid to it } }.toMap() }
        val read = reader.read(r.subject, body, day, rows, unread)
        var update = read.update
        val notes = read.notes.toMutableList()
        var ready = read.ready
        // Only for what the rules couldn't read
        if (!read.ignore && (read.kind == "OTHER" || notes.any { it.startsWith("Couldn't read the date") })) {
            ai.read(r.subject, body, day)?.let { (summary, events) ->
                if (summary.isNotEmpty()) notes.add(0, "Gemini says: $summary")
                val fresh = events.filter { e -> update.events.none { it.stage == e.stage && it.date == e.date } }
                if (fresh.isNotEmpty()) {
                    notes += "Gemini read ${fresh.size} of the dates below; compare them with the mail."
                    update = update.copy(events = update.events + fresh)
                    ready = ready || read.kind == "OTHER" && update.companyId != null
                }
            }
        }
        val shown = (ready || PlacementMailReader.ALL_KNOWN in notes) && PlacementMailUpdates.shown(companies, update)
        if (shown) notes += "All of this is already in the app."
        val mail = DMPlacementMail().apply {
            messageId = r.messageId
            subject = r.subject.take(300)
            receivedAt = received
            this.body = body.take(20_000)
            kind = if (read.kind == "OTHER" && update.events.isNotEmpty()) "SCHEDULE" else read.kind
            companyName = update.companyName
            this.notes = notes.distinct().joinToString("\n")
            // Not approvable until the drive below has its final id
            this.ready = ready && update.drive == null
            status = if (read.ignore || shown) "IGNORED" else "PENDING"
            payload = json.writeValueAsString(update)
        }
        val saved = try {
            mails.save(mail)
        } catch (e: DataIntegrityViolationException) {
            return "KNOWN"
        }
        update.drive?.let {
            saved.payload = json.writeValueAsString(update.copy(drive = it.copy(eventId = EVENT_ID_BASE + saved.id!!.toInt())))
            saved.ready = ready
            mails.save(saved)
        }
        if (autoApprove && saved.status == "PENDING" && saved.ready && notes.all(HARMLESS::matches)) {
            saved.status = "APPROVED"
            saved.decidedAt = Instant.now()
            mails.save(saved)
        }
        log.info("Placement mail {} taken in: {} {} ready={}", saved.id, saved.kind, saved.status, saved.ready)
        if (saved.status == "PENDING") tellReviewer(saved)
        return saved.status
    }

    private fun tellReviewer(m: DMPlacementMail) {
        val token = reviewerSid.takeIf { it.isNotBlank() }?.let(students::findBySid)?.fcmToken?.takeIf { it.isNotBlank() } ?: return
        runCatching { fcm.sendToMany(listOf(token), if (m.ready) "To approve: ${m.companyName ?: m.subject}" else "Needs a look: ${m.companyName ?: m.subject}", "${m.subject}. Open the admin site to decide.") }
            .onFailure { log.warn("Couldn't tell the reviewer about mail {}", m.id, it) }
    }
}
