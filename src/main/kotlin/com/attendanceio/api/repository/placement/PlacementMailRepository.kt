package com.attendanceio.api.repository.placement

import com.attendanceio.api.model.placement.DMPlacementMail
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

@Repository
interface PlacementMailRepository : JpaRepository<DMPlacementMail, Long> {
    fun existsByMessageId(messageId: String): Boolean

    /** Approved updates the offline build doesn't hold yet, oldest mail first. */
    fun findByStatusAndImportedAtIsNullOrderByReceivedAtAsc(status: String): List<DMPlacementMail>
}
