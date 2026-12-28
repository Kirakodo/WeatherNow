package de.kirakodo.weathernow.data

/**
 * Rechtstexte in assets/recht/<slug>.md. Kann: ## Überschrift, - Liste, **fett**, [Text](Adresse), Leerzeile = Absatz.
 * [Text](recht:impressum) öffnet einen anderen Rechtstext in der App. datenschutz.md = docs/DATENSCHUTZ.md (Link für Google Play).
 */
object Legal {
    const val INTERNAL = "recht:"
    val PAGES = listOf("datenschutz" to "Datenschutz", "impressum" to "Impressum", "nutzungsbedingungen" to "Nutzungsbedingungen")

    enum class Kind { HEADING, ITEM, TEXT }
    data class Block(val kind: Kind, val text: String)
    data class Part(val text: String, val bold: Boolean = false, val href: String? = null)

    fun title(slug: String): String = PAGES.firstOrNull { it.first == slug }?.second ?: PAGES[0].second
    fun asset(slug: String): String = "recht/" + (PAGES.firstOrNull { it.first == slug } ?: PAGES[0]).first + ".md"

    /** Die Hauptüberschrift (# …) fehlt hier, sie steht schon oben auf der Seite. */
    fun parse(md: String): List<Block> = md.replace("\r", "").split(Regex("\n{2,}")).flatMap { block ->
        val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
        when {
            lines.isEmpty() || lines[0].startsWith("# ") -> emptyList()
            lines[0].startsWith("## ") -> listOf(Block(Kind.HEADING, lines[0].removePrefix("## ")))
            lines.all { it.startsWith("- ") } -> lines.map { Block(Kind.ITEM, it.removePrefix("- ")) }
            else -> listOf(Block(Kind.TEXT, lines.joinToString("\n")))
        }
    }

    private val INLINE = Regex("\\*\\*(.+?)\\*\\*|\\[([^\\]]+)]\\(([^)]+)\\)")

    fun inline(text: String): List<Part> = buildList {
        var last = 0
        for (m in INLINE.findAll(text)) {
            if (m.range.first > last) add(Part(text.substring(last, m.range.first)))
            if (m.groupValues[1].isNotEmpty()) add(Part(m.groupValues[1], bold = true)) else add(Part(m.groupValues[2], href = m.groupValues[3]))
            last = m.range.last + 1
        }
        if (last < text.length) add(Part(text.substring(last)))
    }
}
