package com.attendanceio.api.application.placement

import com.attendanceio.api.model.student.DMStudent
import com.attendanceio.api.repository.placement.ExperienceSubmissionRepository
import com.attendanceio.api.repository.placement.PlacementShortlistRepository
import org.springframework.stereotype.Component

data class SharePromptCompany(
    val companyId: String,
    val company: String,
    /** SELECTED (an announced offer) or SHORTLISTED (on an interview shortlist). */
    val reason: String,
    /** For SELECTED: PPO | Campus. */
    val kind: String? = null,
    /** The student already sent an experience for this company. */
    val shared: Boolean = false
)

data class SharePrompts(
    val companies: List<SharePromptCompany>,
    /** Companies not shared yet. */
    val remaining: Int
)

/**
 * The companies a student interviewed with this season (their own offers, then the interview shortlists they were
 * on, newest first) and which of them they have already written up. Only ever returned to that student.
 */
@Component
class ExperienceSharePromptAppAction(
    private val placements: PlacementQueryAppAction,
    private val shortlists: PlacementShortlistRepository,
    private val submissions: ExperienceSubmissionRepository
) {
    fun forStudent(student: DMStudent): SharePrompts {
        val roll = student.sid.trim()
        val sent = student.id?.let { id -> submissions.findByStudentIdOrderByCreatedAtDesc(id).map { norm(it.company) } }.orEmpty()
        fun shared(id: String, name: String) = sent.any { s -> s.isNotEmpty() && (matches(s, norm(name)) || matches(s, norm(id))) }

        val out = LinkedHashMap<String, SharePromptCompany>()
        placements.all()
            .flatMap { co -> (co.selections + co.mastersSelections).filter { it.studentId?.trim() == roll }.map { co to it } }
            .sortedByDescending { it.second.announcedOn ?: "" }
            .forEach { (co, s) ->
                out.putIfAbsent(co.id, SharePromptCompany(co.id, co.name, "SELECTED", s.kind, shared(co.id, co.name)))
            }
        shortlists.findByRollNumber(roll)
            .sortedByDescending { it.listedOn }
            .forEach { s ->
                val name = placements.find(s.companyId)?.name ?: s.companyName
                out.putIfAbsent(s.companyId, SharePromptCompany(s.companyId, name, "SHORTLISTED", null, shared(s.companyId, name)))
            }
        val list = out.values.toList()
        return SharePrompts(list, list.count { !it.shared })
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")

    /** "unifyapps" vs "unifyapps" or "carwale" vs "carwalecartradetech": the shorter is a prefix of the longer. */
    private fun matches(a: String, b: String): Boolean {
        if (a.length < 3 || b.length < 3) return a == b
        return a.startsWith(b) || b.startsWith(a)
    }
}
