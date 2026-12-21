package com.attendanceio.api.model.placement

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.time.Instant

/** The updates of one company a student had already seen when they last opened it (see PlacementUpdates). */
@Entity
@Table(
    name = "placement_seen",
    uniqueConstraints = [UniqueConstraint(name = "uq_placement_seen_student_company", columnNames = ["student_id", "company_id"])]
)
class DMPlacementSeen {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null

    @Column(name = "student_id", nullable = false)
    var studentId: Long = 0

    /** The placements collection's company id, e.g. "unifyapps". */
    @Column(name = "company_id", nullable = false, length = 80)
    var companyId: String = ""

    /** Update keys, one per line. Replaced on every visit, so it never outgrows the company's current updates. */
    @Column(name = "seen_keys", nullable = false, columnDefinition = "text")
    var seenKeys: String = ""

    @Column(name = "seen_at", nullable = false)
    var seenAt: Instant = Instant.now()
}
