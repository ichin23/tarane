package org.ytm.app.update

/** A run of text in a line; [bold] marks `**text**` and [code] marks `` `text` ``. */
internal data class NoteRun(val text: String, val bold: Boolean = false, val code: Boolean = false)

/** One block of a release's notes. */
internal sealed interface NoteBlock {
    /** `# Heading`, `## Heading`, `### Heading`, or a line that is all bold: `**Downloads**`. */
    data class Heading(val text: String) : NoteBlock
    /** `- item`, `* item` or `• item`. */
    data class Bullet(val runs: List<NoteRun>) : NoteBlock
    /** `![alt](https://...)` on its own line. */
    data class Image(val alt: String, val url: String) : NoteBlock
    data class Paragraph(val runs: List<NoteRun>) : NoteBlock
}

private val TITLE = Regex("""^#\s+Tarane\b.*""")
private val HEADING = Regex("""^#{1,3}\s+(.+)$""")
private val BULLET = Regex("""^[-*•]\s+""")
private val IMAGE = Regex("""^!\[([^]]*)]\((https://[^)\s]+)\)$""")

/**
 * Reads the notes of a release as the dialog shows them: the small markdown the changelogs are
 * written in, and nothing more. The `# Tarane X.Y.Z` title (the dialog says it already), GitHub's
 * `**Full Changelog**: …` link and `---` rules are left out; anything else unknown is plain text.
 */
internal fun parseNotes(markdown: String): List<NoteBlock> =
    markdown.lineSequence().map { it.trim() }
        .filter { it.isNotEmpty() && it != "---" && !TITLE.matches(it) && !it.startsWith("**Full Changelog**") }
        .map { line ->
            IMAGE.matchEntire(line)?.let { match ->
                return@map NoteBlock.Image(match.groupValues[1], match.groupValues[2])
            }
            HEADING.matchEntire(line)?.let { match ->
                return@map NoteBlock.Heading(plain(match.groupValues[1].trim()))
            }
            when {
                BULLET.containsMatchIn(line) -> NoteBlock.Bullet(runs(line.replaceFirst(BULLET, "")))
                runs(line).let { it.size == 1 && it[0].bold && !it[0].code } -> NoteBlock.Heading(plain(line))
                else -> NoteBlock.Paragraph(runs(line))
            }
        }.toList()

/**
 * Splits a line at `` ` `` (inline code) and `**` (bold) pairs into styled runs.
 * An unclosed marker stays as written.
 */
internal fun runs(line: String): List<NoteRun> {
    val out = mutableListOf<NoteRun>()
    fun append(text: String, bold: Boolean = false, code: Boolean = false) {
        if (text.isEmpty()) return
        val last = out.lastOrNull()
        if (last != null && last.bold == bold && last.code == code) {
            out[out.lastIndex] = NoteRun(last.text + text, bold, code)
        } else {
            out += NoteRun(text, bold, code)
        }
    }
    val codeParts = line.split('`')
    codeParts.forEachIndexed { ci, codePart ->
        val unclosedCode = ci % 2 == 1 && ci == codeParts.lastIndex
        if (ci % 2 == 1 && !unclosedCode) {
            append(codePart, code = true)
        } else {
            val segment = if (unclosedCode) "`$codePart" else codePart
            val boldParts = segment.split("**")
            boldParts.forEachIndexed { bi, part ->
                val unclosedBold = bi % 2 == 1 && bi == boldParts.lastIndex
                val bold = bi % 2 == 1 && !unclosedBold
                append(if (unclosedBold) "**$part" else part, bold = bold)
            }
        }
    }
    return out
}

private fun plain(line: String) = runs(line).joinToString("") { it.text }
