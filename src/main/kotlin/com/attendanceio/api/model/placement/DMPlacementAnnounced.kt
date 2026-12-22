package com.attendanceio.api.model.placement

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.time.Instant

/** A placement update students were already notified about, so a restart or a re-import never sends it twice. */
@Entity
@Table(
    name = "placement_announced",
    uniqueConstraints = [UniqueConstraint(name = "uq_placement_announced_company_key", columnNames = ["company_id", "update_key"])]
)
class DMPlacementAnnounced {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null

    @Column(name = "company_id", nullable = false, length = 80)
    var companyId: String = ""

    /** See PlacementUpdate.key. */
    @Column(name = "update_key", nullable = false, columnDefinition = "text")
    var updateKey: String = ""

    @Column(name = "announced_at", nullable = false)
    var announcedAt: Instant = Instant.now()
}
