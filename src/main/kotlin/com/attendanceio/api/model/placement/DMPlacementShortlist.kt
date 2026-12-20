package com.attendanceio.api.model.placement

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.Table
import java.time.LocalDate

/**
 * One student on one company's shortlist for interviews this season, taken from the placement cell's shortlist mails
 * (online-test-only lists are left out). Used only to ask a student to share their own interview experience. The
 * shortlists shown on a company's page come from the placements collection instead. Loaded on the server from the mails, not from the app.
 */
@Entity
@Table(
    name = "placement_shortlist",
    indexes = [Index(name = "idx_placement_shortlist_roll", columnList = "roll_number")]
)
class DMPlacementShortlist {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null

    @Column(name = "roll_number", nullable = false, length = 20)
    var rollNumber: String = ""

    /** The placements collection's company id, e.g. "unifyapps". */
    @Column(name = "company_id", nullable = false, length = 80)
    var companyId: String = ""

    @Column(name = "company_name", nullable = false, length = 120)
    var companyName: String = ""

    @Column(name = "listed_on")
    var listedOn: LocalDate? = null
}
