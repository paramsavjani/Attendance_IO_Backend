package com.attendanceio.api.model.placement

import com.attendanceio.api.model.college.PlacementDrive
import com.attendanceio.api.model.college.PlacementEvent
import com.attendanceio.api.model.college.PlacementSelection
import com.attendanceio.api.model.college.PlacementShortlist
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.time.Instant

/**
 * A placement-cell mail the Google script sent in, with what was read from it. Nothing reaches students until the
 * admin site moves it to APPROVED. [importedAt] is set once the offline build holds the update too (see
 * college-data/tools/pull_approved_mails.py); from then on it is no longer added on top of the collection.
 */
@Entity
@Table(name = "placement_mail", uniqueConstraints = [UniqueConstraint(name = "uq_placement_mail_message", columnNames = ["message_id"])])
class DMPlacementMail {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null

    /** The Gmail message id in the script's inbox; not the same in another student's inbox. */
    @Column(name = "message_id", nullable = false, length = 64)
    var messageId: String = ""

    @Column(name = "subject", nullable = false, columnDefinition = "text")
    var subject: String = ""

    @Column(name = "received_at", nullable = false)
    var receivedAt: Instant = Instant.now()

    /** The mail's own words (no quoted earlier mail, no links), to compare with what was read. */
    @Column(name = "body", nullable = false, columnDefinition = "text")
    var body: String = ""

    /** PENDING | APPROVED | REJECTED | IGNORED */
    @Column(name = "status", nullable = false, length = 16)
    var status: String = "PENDING"

    /** DRIVE | RESULT | SHORTLIST | SCHEDULE | OTHER */
    @Column(name = "kind", nullable = false, length = 16)
    var kind: String = "OTHER"

    @Column(name = "company_name", columnDefinition = "text")
    var companyName: String? = null

    /** Whether it can be approved: everything needed was read. */
    @Column(name = "ready", nullable = false)
    var ready: Boolean = false

    /** What to check before approving, one per line. */
    @Column(name = "notes", nullable = false, columnDefinition = "text")
    var notes: String = ""

    /** [PlacementMailUpdate] as JSON. */
    @Column(name = "payload", nullable = false, columnDefinition = "text")
    var payload: String = "{}"

    @Column(name = "created_at", nullable = false)
    var createdAt: Instant = Instant.now()

    @Column(name = "decided_at")
    var decidedAt: Instant? = null

    @Column(name = "imported_at")
    var importedAt: Instant? = null
}

/** What one mail changes on one company. */
data class PlacementMailUpdate(
    val companyId: String? = null,
    val companyName: String? = null,
    val drive: PlacementDrive? = null,
    /** Set when the mail is a result; [selections] is empty when no B.Tech student was selected. */
    val resultOn: String? = null,
    val resultNote: String? = null,
    val selections: List<PlacementSelection> = emptyList(),
    val mastersSelections: List<PlacementSelection> = emptyList(),
    val shortlist: PlacementShortlist? = null,
    val events: List<PlacementEvent> = emptyList(),
    /** The mail corrects an earlier schedule: its events replace the ones with the same name. */
    val movesEvents: Boolean = false
)

/** One mail as the Google script sends it. */
data class PlacementMailRequest(
    val messageId: String = "",
    val from: String = "",
    val subject: String = "",
    /** Epoch milliseconds. */
    val receivedAt: Long = 0,
    val html: String? = null,
    val text: String? = null,
    val attachments: List<Attachment> = emptyList()
) {
    /** [data] is base64, and only sent for .xlsx files. */
    data class Attachment(val name: String = "", val data: String? = null)
}
