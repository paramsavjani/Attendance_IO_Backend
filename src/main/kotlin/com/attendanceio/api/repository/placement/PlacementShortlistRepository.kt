package com.attendanceio.api.repository.placement

import com.attendanceio.api.model.placement.DMPlacementShortlist
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

@Repository
interface PlacementShortlistRepository : JpaRepository<DMPlacementShortlist, Long> {
    fun findByRollNumber(rollNumber: String): List<DMPlacementShortlist>
}
