package com.attendanceio.api.application.placement.mail

import com.attendanceio.api.application.placement.PlacementProgrammes
import com.attendanceio.api.model.college.DMPlacementCompany
import com.attendanceio.api.model.college.PlacementDrive
import com.attendanceio.api.model.college.PlacementEvent
import com.attendanceio.api.model.college.PlacementProfile
import com.attendanceio.api.model.college.PlacementSelection
import com.attendanceio.api.model.college.PlacementShortlist
import com.attendanceio.api.model.college.PlacementShortlistStudent
import com.attendanceio.api.model.placement.PlacementMailUpdate
import java.time.LocalDate

/**
 * Reads a placement-cell mail with plain rules, the same ones as college-data/PLACEMENTS_DAILY.md. It never guesses:
 * anything missing or odd becomes a note for the person approving it, and a mail it can't use is not [Read.ready].
 */
class PlacementMailReader(
    private val companies: List<DMPlacementCompany>,
    /** Registered names by roll number, to catch a roll printed next to the wrong name. */
    private val namesOf: (Collection<String>) -> Map<String, String>
) {
    data class Read(val kind: String, val update: PlacementMailUpdate, val ready: Boolean, val notes: List<String>, val ignore: Boolean = false)

    /** One student on a list. */
    private data class Row(val roll: String, val name: String, val role: String?)

    /** [rows] are the attached sheets' rows; [unread] the attachments that couldn't be read. */
    fun read(subject: String, body: String, received: LocalDate, rows: List<List<String>> = emptyList(), unread: List<String> = emptyList()): Read {
        val s = subject.trim()
        val reply = s.startsWith("Re:", ignoreCase = true)
        val open = Regex("""(?i)^Registration is open for (.+)$""").find(s)
        if (open != null) return drive(open.groupValues[1].trim(), body, unread)

        val named = Regex("""\[(.+?)]""").find(s)?.groupValues?.get(1)?.trim() ?: Regex("""(?i)Registration is open for (.+)$""").find(s)?.groupValues?.get(1)?.trim()
        val topic = s.substringAfter(']')
        if (named == null || named.equals("Placements", true) || Regex("""(?i)\bSI\b|summer intern""").containsMatchIn(s)) return ignored(named)

        val notes = mutableListOf<String>()
        val company = companies.firstOrNull { c -> sameCompany(named, c) } ?: alike(named)?.also { notes += "The mail says \"$named\"; taken as ${it.name}." }
        if (company == null) notes += "\"$named\" is not in the placement list, so this can't be added yet."
        val base = PlacementMailUpdate(companyId = company?.id, companyName = company?.name ?: named)

        if (Regex("""(?i)\bresults?\b|\bPPO\b|pre.?placement offer""").containsMatchIn(topic)) return result(base, company, topic, body, received, rows, unread, notes)

        val events = schedule(topic, body, received, notes)
        val people = students(rows, body)
        val isList = Regex("""(?i)short\s?list|wait\s?list""").containsMatchIn(topic) || Regex("""(?i)\bPF[AB]\b.{0,40}(short\s?list|wait\s?list)""").containsMatchIn(body)
        if (!isList && events.isEmpty()) {
            // A seating plan or a reply: nothing the app shows
            return Read("OTHER", base, false, notes + "Nothing the app can show was found in this mail. Read it, and update by hand if it matters.")
        }
        var list: PlacementShortlist? = null
        if (isList) {
            val btech = btech(people)
            val masters = masters(people)
            val others = people.size - btech.size
            checkNames(btech, masters, notes)
            if (people.isEmpty()) notes += if (unread.isEmpty()) "It says shortlist, but no roll numbers were found." else "Couldn't read the attached list: ${unread.joinToString()}."
            else if (btech.isEmpty() && masters.isEmpty()) notes += NOT_THIS_SEASON
            else list = PlacementShortlist(
                round = roundOf(topic, body, events), sharedOn = received.toString(),
                extended = Regex("""(?i)\b(extended|additional)\b""").containsMatchIn(topic + " " + intro(body)),
                waitlist = Regex("""(?i)wait\s?list""").containsMatchIn(topic + " " + intro(body)), others = others,
                students = btech.map { PlacementShortlistStudent(it.roll, it.name, it.role) },
                masters = masters.map { PlacementShortlistStudent(it.roll, it.name, it.role) }
            )
            if (list != null && list.round == "Next round") notes += "The mail doesn't say which round the shortlist is for."
        }
        // A reply that adds names has its own interviews; it doesn't move the first group's
        val moves = reply && !isList || Regex("""(?i)\b(updated|revised|rescheduled|changed)\b""").containsMatchIn(intro(body))
        val ready = company != null && (list != null || events.isNotEmpty()) && !(isList && people.isEmpty())
        return Read(if (list != null || isList) "SHORTLIST" else "SCHEDULE", base.copy(shortlist = list, events = events, movesEvents = moves), ready, notes)
    }

    /** The one company whose name contains the mail's, or the other way round ("GoCommotion", "Unify"). */
    private fun alike(named: String): DMPlacementCompany? {
        val k = key(named).takeIf { it.length >= 5 } ?: return null
        return companies.filter { c -> key(c.name).let { it.length >= 5 && (it in k || k in it) } }.singleOrNull()
    }

    private fun ignored(named: String?) = Read("OTHER", PlacementMailUpdate(companyName = named), false, emptyList(), ignore = true)

    private fun result(
        base: PlacementMailUpdate, company: DMPlacementCompany?, topic: String, body: String, received: LocalDate,
        sheet: List<List<String>>, unread: List<String>, notes: MutableList<String>
    ): Read {
        val people = students(sheet, body)
        val btech = btech(people)
        val masters = masters(people)
        val none = Regex("""(?i)\bno\s?(one|body| student| candidate)s?\b.{0,40}\bselected|no further selection""").containsMatchIn(body)
        checkNames(btech, masters, notes)
        if (Regex("""(?i)interim""").containsMatchIn(topic)) notes += "These are interim results; more names may follow."
        if (people.isEmpty() && !none) {
            notes += if (unread.isEmpty()) "It says results, but no roll numbers were found." else "Couldn't read the attached list: ${unread.joinToString()}."
            return Read("RESULT", base, false, notes)
        }
        if (people.isNotEmpty() && btech.isEmpty() && masters.isEmpty()) return Read("RESULT", base, false, notes + NOT_THIS_SEASON)
        val ppo = Regex("""(?i)\bPPO\b|pre.?placement offer""").containsMatchIn("$topic ${intro(body)}")
        val profiles = company?.drives.orEmpty().flatMap { it.profiles }
        val have = (company?.selections.orEmpty() + company?.mastersSelections.orEmpty()).mapNotNull { it.studentId }.toSet()
        val offer = company?.drives?.maxByOrNull { it.registrationStart ?: "" }?.offerType
        fun selected(rows: List<Row>, pg: Boolean) = rows.filter { it.roll !in have }.map { r ->
            // The package and stipend only when they can't be another role's
            val mine = profiles.filter { p -> r.role != null && p.name != null && key(p.name) == key(r.role) }.ifEmpty { profiles }
            val ctc = mine.map { if (pg) it.pgPackage else it.ugPackage }.distinct().singleOrNull()
            PlacementSelection(
                studentId = r.roll, name = r.name, kind = if (ppo) "PPO" else "Campus", role = r.role ?: profiles.mapNotNull { it.name }.distinct().singleOrNull(),
                ctc = ctc, ctcLpa = mine.map { if (pg) it.pgCtcMin else it.ugCtcMin }.distinct().singleOrNull(), stipend = mine.map { it.stipend }.distinct().singleOrNull(),
                offerType = if (ppo) "PPO" else offer, announcedOn = received.toString(), programme = if (pg) PlacementProgrammes.mastersWithBatch(r.roll) else "B.Tech (2023 batch)",
                notes = "From the placement cell's result mail"
            )
        }
        val selections = selected(btech, pg = false)
        val mastersSelections = selected(masters, pg = true)
        val fresh = selections + mastersSelections
        if (people.isNotEmpty() && fresh.isEmpty()) notes += ALL_KNOWN
        if (fresh.any { it.ctc == null }) notes += "The package isn't clear for everyone, so it is left empty."
        val note = when {
            btech.isNotEmpty() -> null
            none -> "The placement cell announced that no one was selected."
            else -> "Result announced; only master's students were selected, no B.Tech student."
        }
        val ready = company != null && (fresh.isNotEmpty() || people.isEmpty())
        return Read("RESULT", base.copy(resultOn = received.toString(), resultNote = note, selections = selections, mastersSelections = mastersSelections), ready, notes)
    }

    private fun drive(title: String, body: String, unread: List<String>): Read {
        val flat = body.replace(Regex("""\?(?=\d)"""), "₹")
        val one = flat.replace(Regex("""\s+"""), " ")
        fun field(label: String, until: String) = Regex("""(?i)$label\s*:\s*(.*?)\s*(?=$until|$)""").find(one)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() && !it.equals("None", true) }
        val notes = mutableListOf<String>()
        val openFor = field("Open for", "Posting Location|UG Criteria")?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        val company = companies.firstOrNull { sameCompany(title, it) }
        val name = company?.name ?: displayName(title)
        val base = PlacementMailUpdate(companyId = company?.id ?: slug(name), companyName = name)

        val start = field("Registration Starts on", "Registration Ends")?.let(::stamp)
        val end = field("Registration Ends on", "Offer Type")?.let(::stamp)
        val profiles = flat.split(Regex("""(?i)Profile \d+\s*(?=\n?\s*Name\s*:)""")).drop(1).map(::profile)
        if (start == null) notes += "The registration start wasn't found."
        if (openFor.isEmpty()) notes += "Who can apply wasn't found."
        if (profiles.isEmpty()) notes += "No roles were found."
        if (profiles.isNotEmpty() && profiles.all { it.ugPackage == null && it.pgPackage == null }) notes += "The mail gives no package (CTC)."
        if (profiles.any { Regex("""(?i)CTC|LPA|gross|base pay""").containsMatchIn(it.description ?: "") }) notes += "The description also talks about pay; check the package is right."
        if (Regex("""(?i)google form""").containsMatchIn(one)) notes += "The mail also asks students to fill a Google form."
        if (unread.isNotEmpty()) notes += "Job description files are added by the nightly check: ${unread.joinToString()}."
        if (company != null) notes += "$name already has ${company.drives.size} drive(s); this adds another, without a notification."
        val duplicate = company?.drives?.any { it.registrationStart != null && it.registrationStart == start } == true
        if (duplicate) notes += "This drive is already in the app."
        val drive = PlacementDrive(
            eventId = 0, title = title, offerType = field("Offer Type", "Category"), location = field("""Posting Location\(s\)""", "UG Criteria|PG Criteria|Company Profile"),
            category = field("Category", "Open for"), ugCpi = field("UG Criteria", "UG Criteria|PG Criteria|Company Profile")?.toDoubleOrNull()?.takeIf { it > 0 },
            pgCpi = field("PG Criteria", "Company Profile")?.toDoubleOrNull()?.takeIf { it > 0 }, openFor = openFor, openForLabels = openFor.map { PROGRAMMES[it] ?: it },
            driveDate = Regex("""is scheduled on (\d{4}-\d\d-\d\d \d\d:\d\d:\d\d)""").find(one)?.groupValues?.get(1)?.let(::stamp),
            registrationStart = start, registrationEnd = end, profiles = profiles
        )
        return Read("DRIVE", base.copy(drive = drive), start != null && openFor.isNotEmpty() && profiles.isNotEmpty() && !duplicate, notes, ignore = duplicate)
    }

    private fun profile(chunk: String): PlacementProfile {
        val text = chunk.split(Regex("""(?i)The job description files are attached|Note\s*:\s*All the students""")).first()
        val name = Regex("""(?is)Name\s*:\s*(.*?)\s*Description\s*:""").find(text)?.groupValues?.get(1)?.replace(Regex("""\s+"""), " ")?.trim()
        val desc = Regex("""(?is)Description\s*:\s*(.*?)\s*(?=UG\s+Package\(LPA\)|PG\s+Package\(LPA\)|$)""").find(text)?.groupValues?.get(1)?.trim().orEmpty()
        fun pack(which: String) = Regex("""(?i)$which\s+Package\(LPA\)\s*:\s*(\d+(?:\.\d+)?(?:\s*-\s*\d+(?:\.\d+)?)?)""").find(text)?.groupValues?.get(1)?.replace(Regex("""\s*-\s*"""), " - ")
        val ug = pack("UG"); val pg = pack("PG")
        fun nums(p: String?) = p?.split(" - ")?.mapNotNull { it.toDoubleOrNull()?.takeIf { n -> n > 0 } }?.takeIf { it.isNotEmpty() }
        // The amount alone: the text after it often runs on without a space or line break
        val stipend = Regex("""(?i)Stipend\s*:\s*(₹?\s*\d[\d,.]*\s*k?(?:\s*(?:-|–|to)\s*₹?\s*\d[\d,.]*\s*k?)?(?:\s*(?:/|per)\s*month)?)""").find(desc)
        return PlacementProfile(
            name = name?.ifEmpty { null }, ugPackage = ug?.takeIf { nums(it) != null }, pgPackage = pg?.takeIf { nums(it) != null },
            ugCtcMin = nums(ug)?.min(), ugCtcMax = nums(ug)?.max(), pgCtcMin = nums(pg)?.min(), pgCtcMax = nums(pg)?.max(),
            stipend = stipend?.groupValues?.get(1)?.replace(Regex("""\s+"""), " ")?.trim(' ', ',', '.'),
            description = (if (stipend == null) desc else desc.removeRange(stipend.range)).trim().ifEmpty { null }
        )
    }

    /** "Heading:" followed by Date / Time / Venue lines. Only what the mail states; "will be shared later" is nothing. */
    private fun schedule(topic: String, body: String, received: LocalDate, notes: MutableList<String>): List<PlacementEvent> {
        val lines = body.lines()
        val out = mutableListOf<PlacementEvent>()
        for ((i, line) in lines.withIndex()) {
            val said = Regex("""(?i)^Dates?\s*:\s*(.+)$""").find(line)?.groupValues?.get(1) ?: continue
            val before = lines.take(i).lastOrNull { !Regex("""(?i)^(date|time|venue|mode)s?\b""").containsMatchIn(it) } ?: ""
            val after = lines.drop(i + 1).takeWhile { Regex("""(?i)^(time|venue|mode|platform|reporting time)\b""").containsMatchIn(it) }
            val dates = MailDates.find(said, received)
            if (dates.isEmpty()) {
                if (!LATER.containsMatchIn(said)) notes += "Couldn't read the date \"$said\"."
                continue
            }
            MailDates.problem(said, dates.first(), received)?.let { notes += it }
            fun value(label: String) = after.firstNotNullOfOrNull { Regex("""(?i)^$label\s*:\s*(.+)$""").find(it)?.groupValues?.get(1) }?.trim(' ', '.')?.takeIf { it.isNotEmpty() && !LATER.containsMatchIn(it) }
            val heading = before.trim(' ', ':', '-').let { if (it.length > 60 || it.contains(". ")) "" else it }
            // A generic heading says nothing; the subject may ("OA Shortlist and Schedule")
            val named = heading.takeUnless { Regex("""(?i)^(updated |revised )?(tentative )?schedule""").containsMatchIn(it) } ?: ""
            val (stage, label) = stageOf(named).let { found -> if (found.first != "process") found else stageOf(topic).takeIf { named.isEmpty() && it.first != "process" } ?: found }
            if (stage == "process" && named.isEmpty()) notes += "The mail doesn't name the event on ${dates.first()}."
            out += PlacementEvent(
                stage = stage, label = label, date = dates.first().toString(), endDate = dates.last().takeIf { it > dates.first() }?.toString(),
                time = value("(?:reporting )?time")?.let(MailDates::time), venue = value("venue")?.replace(Regex("""\s*\(PFA.*"""), "")?.takeIf { it.length <= 80 }
            )
        }
        return out.distinctBy { Triple(it.stage, it.label, it.date) }
    }

    private fun roundOf(topic: String, body: String, events: List<PlacementEvent>): String {
        val text = "$topic\n${intro(body)}"
        val said = when {
            Regex("""(?i)\bOA\b|online (test|asses)""").containsMatchIn(text) -> "Online test"
            Regex("""(?i)interview""").containsMatchIn(text) -> "Interview"
            else -> null
        }
        val next = events.firstOrNull { it.stage != "talk" }
        return said ?: when (next?.stage) {
            "interview" -> "Interview"
            null, "process" -> "Next round"
            else -> next.label
        }
    }

    private fun intro(body: String) = body.lines().take(4).filterNot { ROLL.containsMatchIn(it) }.joinToString(" ")

    /** Every roll number with its name, from the attached sheets, else from the mail itself. */
    private fun students(sheet: List<List<String>>, body: String): List<Row> =
        rows(sheet).ifEmpty { rows(body.lines().map { it.split("|").map(String::trim) }) }.distinctBy { it.roll }

    private fun rows(table: List<List<String>>): List<Row> {
        var nameCol = -1
        var roleCol = -1
        val out = mutableListOf<Row>()
        for (cells in table) {
            val at = cells.indexOfFirst { ROLL.containsMatchIn(it) }
            if (at < 0) {
                if (cells.size > 1 && cells.any { Regex("""(?i)student id|roll|enrol?lment|^id$""").containsMatchIn(it) }) {
                    nameCol = cells.indexOfFirst { Regex("""(?i)name""").containsMatchIn(it) && !Regex("""(?i)company|profile""").containsMatchIn(it) }
                    roleCol = cells.indexOfFirst { Regex("""(?i)^(profile|role|position|job profile|job role)\b""").containsMatchIn(it) }
                }
                continue
            }
            if (cells.size > 1) {
                val roll = ROLL.find(cells[at])!!.value
                val name = cells.getOrNull(nameCol)?.takeIf { nameCol != at } ?: cells.getOrNull(at + 1) ?: ""
                out += Row(roll, tidyName(name), cells.getOrNull(roleCol)?.trim(' ', '.')?.takeIf { it.isNotEmpty() })
            } else {
                // No table: "1 202301253 Dhyey Raval", or several run together
                val found = ROLL.findAll(cells[at]).toList()
                found.forEachIndexed { i, m ->
                    val tail = cells[at].substring(m.range.last + 1, found.getOrNull(i + 1)?.range?.first ?: cells[at].length)
                    out += Row(m.value, tidyName(tail.trimEnd { it.isDigit() || it == ' ' }), null)
                }
            }
        }
        return out
    }

    private fun btech(people: List<Row>) = people.filter { PlacementProgrammes.isBtech(it.roll) }

    private fun masters(people: List<Row>) = people.filter { PlacementProgrammes.isMasters(it.roll) }

    private fun checkNames(btech: List<Row>, masters: List<Row>, notes: MutableList<String>) {
        val people = btech + masters
        val known = namesOf(people.map { it.roll })
        for (p in people) {
            val registered = known[p.roll] ?: continue
            if (words(p.name).none { a -> words(registered).any { b -> a == b || a.length >= 4 && b.startsWith(a) || b.length >= 4 && a.startsWith(b) } })
                notes += "Check ${p.roll}: the mail says \"${p.name}\", the app has \"$registered\"."
        }
        if (people.any { it.name.isBlank() }) notes += "A name is missing next to a roll number."
        val unknown = btech.count { it.roll !in known }
        if (unknown > 0) notes += "$unknown of ${btech.size} students aren't on the app, so their names couldn't be checked."
    }

    companion object {
        const val ALL_KNOWN = "Everyone on this list is already in the app."
        private const val NOT_THIS_SEASON = "Nobody on this list is a final-year B.Tech or master's student, so it isn't added."
        /** Nine digits starting with an admission year; a serial number may be stuck in front of it. */
        private val ROLL = Regex("""20[12]\d{6}(?!\d)""")
        private val LATER = Regex("""(?i)shared later|to be (shared|decided|announced)|will be|TB[AD]|convenient""")
        private val PROGRAMMES = mapOf("BTech" to "B.Tech", "BTechMnC" to "B.Tech MnC", "MTech" to "M.Tech", "MTechEC" to "M.Tech EC", "MscIT" to "M.Sc IT", "MscDS" to "M.Sc DS", "MscAA" to "M.Sc AA", "MDes" to "M.Des")

        private fun words(s: String) = s.lowercase().split(Regex("[^a-z]+")).filter { it.length >= 3 }

        private fun tidyName(s: String): String {
            val t = s.replace(Regex("""\s+"""), " ").trim(' ', '.', '-', ',')
            return if (t.any { it.isLetter() } && t == t.uppercase()) t.lowercase().split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercase) } else t
        }

        /** Comparable company name; the same rule as key() in college-data/tools/build_placements.py. */
        fun key(name: String): String = name.lowercase().replace(Regex("""\(.*?\)"""), " ")
            .replace(Regex("""\b(pvt|private|ltd|limited|llp|inc|technologies|technology|tech|solutions|services|consulting|analytics|software|labs?)\b\.?"""), " ")
            .replace(Regex("[^a-z0-9]+"), "")

        fun slug(s: String): String = s.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

        private fun displayName(title: String) = title.trim().replace(Regex("""\((I|II|III)\)$"""), "").trim().trimEnd('.', ' ')

        private fun sameCompany(name: String, c: DMPlacementCompany): Boolean {
            val k = key(name).ifEmpty { return slug(name) == c.id }
            return (listOf(c.name) + c.aliases + c.drives.map { it.title }).any { key(it) == k }
        }

        private fun stamp(s: String): String? = Regex("""(\d{4}-(\d\d)-\d\d) (\d\d:\d\d:\d\d)""").find(s)?.takeIf { it.groupValues[2] != "00" }?.let { "${it.groupValues[1]}T${it.groupValues[3]}+05:30" }

        private fun stageOf(heading: String): Pair<String, String> {
            fun has(p: String) = Regex("(?i)$p").containsMatchIn(heading)
            return when {
                has("telephonic") -> "interview" to "Telephonic interviews"
                has("interview") -> "interview" to "Interviews"
                has("pre.?placement talk|\\bPPT\\b|\\btalk\\b") -> "talk" to "Pre-placement talk"
                has("aptitude") -> "test" to "Aptitude test"
                has("written|pen and paper|pen & paper") -> "test" to "Written test"
                has("online (test|asses)|\\bOA ?\\d?\\b") -> "test" to "Online test" + (Regex("""(?i)(?:test|asses\w*|OA) ?-?(\d)\b""").find(heading)?.let { " " + it.groupValues[1] } ?: "")
                has("group discussion|\\bGD\\b") -> "gd" to "Group discussion"
                has("case study|hackathon") -> "case" to heading
                has("test|asses|exam") -> "test" to heading.replaceFirstChar(Char::uppercase)
                heading.isEmpty() -> "process" to "Company process"
                else -> "process" to heading.replaceFirstChar(Char::uppercase)
            }
        }
    }
}
