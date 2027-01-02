package com.attendanceio.api.repository.vault

import com.attendanceio.api.model.vault.DMVaultItem
import com.attendanceio.api.model.vault.VaultStatus
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository
import java.time.LocalDateTime

@Repository
interface VaultItemRepository : JpaRepository<DMVaultItem, Long> {
    fun findByStatus(status: VaultStatus): List<DMVaultItem>
    fun findByCourseCodeAndStatus(courseCode: String, status: VaultStatus): List<DMVaultItem>
    fun findByStudentIdOrderByIdDesc(studentId: Long): List<DMVaultItem>
    fun countByStudentIdAndCreatedAtAfter(studentId: Long, after: LocalDateTime): Long
    fun existsBySha256AndStatusIn(sha256: String, statuses: Collection<VaultStatus>): Boolean
}
