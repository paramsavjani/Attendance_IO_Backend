package com.attendanceio.api.repository.placement

import com.attendanceio.api.model.placement.DMPlacementAnnounced
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

@Repository
interface PlacementAnnouncedRepository : JpaRepository<DMPlacementAnnounced, Long> {
    /** 1 when this update is new, 0 when it was announced before. */
    @Modifying
    @Transactional
    @Query(
        value = """
            INSERT INTO placement_announced (company_id, update_key, announced_at) VALUES (:companyId, :key, NOW())
            ON CONFLICT (company_id, update_key) DO NOTHING
        """,
        nativeQuery = true
    )
    fun claim(@Param("companyId") companyId: String, @Param("key") key: String): Int
}
