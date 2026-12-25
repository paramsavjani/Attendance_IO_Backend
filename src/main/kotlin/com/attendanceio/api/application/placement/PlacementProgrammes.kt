package com.attendanceio.api.application.placement

import com.attendanceio.api.model.college.DMPlacementCompany
import com.attendanceio.api.model.college.PlacementDrive

/**
 * Which programme a roll number of this season's final-year students belongs to: digits 1-4 are the admission year,
 * 5-6 the programme. B.Tech is four years and master's two, so the season places B.Tech 2023 and master's 2025.
 */
object PlacementProgrammes {
    private const val MASTERS_BATCH = "2025"
    private val BTECH = Regex("""2023(01|03|04|05|06)\d{3}""")
    private val MASTERS = Regex("""${MASTERS_BATCH}1\d{4}""")

    /** Programme codes the placement cell uses; another master's code is shown as "Master's", never guessed. */
    private val MASTERS_CODES = mapOf("11" to "M.Tech", "12" to "M.Sc IT", "18" to "M.Sc DS")

    fun isBtech(roll: String): Boolean = BTECH.matches(roll.trim())

    fun isMasters(roll: String): Boolean = MASTERS.matches(roll.trim())

    /** "M.Tech", "M.Sc IT", "M.Sc DS" or "Master's". */
    fun mastersLabel(roll: String?): String = MASTERS_CODES[roll?.trim()?.drop(4)?.take(2)] ?: "Master's"

    /** "M.Tech (2025 batch)", as stored on a selection. */
    fun mastersWithBatch(roll: String): String = "${mastersLabel(roll)} ($MASTERS_BATCH batch)"

    fun openForBtech(d: PlacementDrive): Boolean = d.openFor.isEmpty() || d.openFor.any { it.startsWith("BTech") }

    /** Every drive was for master's students and no B.Tech student was selected: not part of the B.Tech numbers. */
    fun mastersOnly(c: DMPlacementCompany): Boolean =
        c.selections.isEmpty() && c.drives.isNotEmpty() && c.drives.none(::openForBtech)
}
