package com.attendanceio.api.application.placement.mail

import java.io.ByteArrayInputStream
import java.math.BigDecimal
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.NodeList

/** Turns a mail into plain lines (table cells split by " | ") and an attached .xlsx into rows. */
object MailText {
    private val ENTITIES = mapOf("nbsp" to " ", "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "rsquo" to "'", "lsquo" to "'", "ndash" to "-", "mdash" to "-", "#39" to "'")

    /** The mail's own words: without the earlier mails quoted below it, links or empty lines. */
    fun own(html: String?, text: String?): String {
        val raw = html?.takeIf { it.isNotBlank() }?.let(::fromHtml) ?: (text ?: "")
        // The portal's own mails carry a literal "&nbsp;", so once is not enough
        val lines = decode(decode(raw)).replace("\r", "").replace(Regex("""<?https?://\S+>?"""), " ").replace("*", "").lines()
            .map { it.replace(Regex("""[ \t\u00a0\u200b]+"""), " ").trim() }
        val quote = lines.indexOfFirst { it.startsWith(">") || Regex("""^On .{5,120}(wrote:)?$""").matches(it) && it.contains(Regex("""\d{4}.*(<|@|wrote)""")) }
        return (if (quote >= 0) lines.take(quote) else lines).filter { it.isNotEmpty() && it != "|" }.joinToString("\n")
    }

    private fun fromHtml(html: String): String {
        val quoted = Regex("""(?i)<(div|blockquote)[^>]*class="?[^">]*gmail_quote""").find(html)?.range?.first ?: html.length
        val t = html.take(quoted)
            .replace(Regex("""(?is)<(style|script|head)\b.*?</\1>"""), " ")
            .replace(Regex("""[\r\n]+"""), " ")
            .replace(Regex("""(?i)</t[dh]>\s*"""), " | ")
            // Inside a cell a line break would tear the row apart
            .replace(Regex("""(?is)<t[dh]\b[^>]*>.*?\|""")) { it.value.replace(Regex("""(?i)<br\s*/?>|</?(p|div)\b[^>]*>"""), " ") }
            .replace(Regex("""(?i)<br\s*/?>|</(p|div|li|tr|h\d|table|ul|ol)>"""), "\n")
            .replace(Regex("""<[^>]+>"""), "")
        return t
    }

    private fun decode(s: String) = Regex("""&(#?\w+);""").replace(s) { m ->
        val e = m.groupValues[1]
        ENTITIES[e.lowercase()] ?: e.takeIf { it.startsWith("#") }?.drop(1)?.toIntOrNull()?.takeIf(Character::isValidCodePoint)?.let(Character::toString) ?: m.value
    }

    private const val MAX_UNZIPPED = 8L * 1024 * 1024

    /** Every sheet's rows, each a list of cell texts. Throws when the file isn't a readable workbook. */
    fun sheetRows(xlsx: ByteArray): List<List<String>> {
        val parts = HashMap<String, ByteArray>()
        var total = 0L
        ZipInputStream(ByteArrayInputStream(xlsx)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.name != "xl/sharedStrings.xml" && !e.name.matches(Regex("""xl/worksheets/[^/]+\.xml"""))) continue
                val bytes = zip.readNBytes((MAX_UNZIPPED - total + 1).toInt())
                total += bytes.size
                require(total <= MAX_UNZIPPED) { "spreadsheet too large" }
                parts[e.name] = bytes
            }
        }
        val shared = parts["xl/sharedStrings.xml"]?.let { xml(it).elements("si").map { si -> si.elements("t").joinToString("") { t -> t.textContent } } } ?: emptyList()
        val sheets = parts.filterKeys { it.startsWith("xl/worksheets/") }.toSortedMap().values
        require(sheets.isNotEmpty()) { "no sheet found" }
        return sheets.flatMap { sheet ->
            xml(sheet).elements("row").map { row ->
                // Empty cells are left out of the file, so the column comes from the cell's address
                val cells = sortedMapOf<Int, String>()
                for (c in row.elements("c")) {
                    val v = c.elements("v").firstOrNull()?.textContent ?: ""
                    val col = c.getAttribute("r").takeWhile { it.isLetter() }.fold(0) { n, ch -> n * 26 + (ch.uppercaseChar() - 'A' + 1) }
                    cells[if (col in 1..200) col - 1 else cells.size] = when (c.getAttribute("t")) {
                        "s" -> v.toIntOrNull()?.let(shared::getOrNull) ?: ""
                        "inlineStr" -> c.elements("t").joinToString("") { it.textContent }
                        "str" -> v
                        else -> v.toBigDecimalOrNull()?.let(::plain) ?: v
                    }.replace(Regex("""\s+"""), " ").trim()
                }
                if (cells.isEmpty()) emptyList() else (0..cells.lastKey()).map { cells[it] ?: "" }
            }
        }
    }

    /** 2.02301066E8 → 202301066 */
    private fun plain(n: BigDecimal) = n.stripTrailingZeros().toPlainString()

    private fun xml(bytes: ByteArray): Element = DocumentBuilderFactory.newInstance().apply {
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        isExpandEntityReferences = false
    }.newDocumentBuilder().parse(ByteArrayInputStream(bytes)).documentElement

    private fun Element.elements(tag: String): List<Element> {
        val found: NodeList = getElementsByTagName(tag).takeIf { it.length > 0 } ?: getElementsByTagName("x:$tag")
        return (0 until found.length).map { found.item(it) as Element }
    }
}
