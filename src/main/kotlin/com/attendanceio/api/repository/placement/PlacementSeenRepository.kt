package com.attendanceio.api.repository.placement

import com.attendanceio.api.model.placement.DMPlacementSeen
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

@Repository
interface PlacementSeenRepository : JpaRepository<DMPlacementSeen, Long> {
    fun findByStudentId(studentId: Long): List<DMPlacementSeen>

    /** One statement, so two visits at the same moment can't collide on the unique key. */
    @Modifying
    @Transactional
    @Query(
        value = """
            INSERT INTO placement_seen (student_id, company_id, seen_keys, seen_at)
            VALUES (:studentId, :companyId, :seenKeys, NOW())
            ON CONFLICT (student_id, company_id) DO UPDATE SET seen_keys = EXCLUDED.seen_keys, seen_at = EXCLUDED.seen_at
        """,
        nativeQuery = true
    )
    fun upsert(@Param("studentId") studentId: Long, @Param("companyId") companyId: String, @Param("seenKeys") seenKeys: String): Int
}
