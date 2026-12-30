package com.ftapps.remft.domain.notes.editing

import com.ftapps.remft.domain.Fold

enum class MdActionId(val slash: String) {
    Bold("/bold"),
    Italic("/italic"),
    Highlight("/highlight"),
    Strike("/strike"),
    Code("/code"),
    Link("/link"),
    H1("/h1"),
    H2("/h2"),
    H3("/h3"),
    Bullet("/list"),
    Numbered("/numbered"),
    Todo("/todo"),
    Quote("/quote"),
    CodeBlock("/codeblock"),
    Table("/table"),
    Divider("/divider"),
}

object MdActions {
    private val fenceLine = Regex("^\\s{0,3}(```|~~~)\\s*[A-Za-z0-9_+-]*\\s*$")
    private val headingMarker = Regex("^ {0,3}#{1,6}(?:[ \\t]+|$)")

    fun apply(id: MdActionId, text: String, start: Int, end: Int, tableHeader: String = "Heading"): MdEdit {
        val s = start.coerceIn(0, text.length)
        val e = end.coerceIn(s, text.length)
        return when (id) {
            MdActionId.Bold -> wrap(text, s, e, "**", "**")
            MdActionId.Italic -> wrap(text, s, e, "*", "*")
            MdActionId.Highlight -> wrap(text, s, e, "==", "==")
            MdActionId.Strike -> wrap(text, s, e, "~~", "~~")
            MdActionId.Code -> wrap(text, s, e, "`", "`")
            MdActionId.Link -> {
                val inserted = "[${text.substring(s, e)}]()"
                MdEdit(text.replaceRange(s, e, inserted), s + inserted.length - 1)
            }
            MdActionId.H1 -> changeLines(text, s, e) { asHeading(it, "# ") }
            MdActionId.H2 -> changeLines(text, s, e) { asHeading(it, "## ") }
            MdActionId.H3 -> changeLines(text, s, e) { asHeading(it, "### ") }
            MdActionId.Bullet -> changeLines(text, s, e) { line -> asListItem(line, "- ") { !it.ordered && it.checkbox == null } }
            MdActionId.Numbered -> {
                val numbered = changeLines(text, s, e) { line -> asListItem(line, "1. ") { it.ordered } }
                MdEditing.renumberOrderedListAt(numbered.text, numbered.selection)
            }
            MdActionId.Todo -> changeLines(text, s, e) { line -> asListItem(line, "- [ ] ") { it.checkbox != null } }
            MdActionId.Quote -> changeLines(text, s, e) { if (it.startsWith("> ")) it else "> $it" }
            MdActionId.CodeBlock -> fence(text, s, e)
            MdActionId.Table -> insertBlock(text, e, "| $tableHeader | $tableHeader |\n| --- | --- |\n|  |  |\n", afterBlankLine = true)
            MdActionId.Divider -> insertBlock(text, e, "---\n", afterBlankLine = true)
        }
    }

    private fun wrap(text: String, start: Int, end: Int, left: String, right: String): MdEdit {
        val selected = text.substring(start, end)
        val inserted = "$left$selected$right"
        return MdEdit(text.replaceRange(start, end, inserted), if (selected.isEmpty()) start + left.length else start + inserted.length)
    }

    private fun asHeading(line: String, marker: String): String =
        marker + (MdEditing.parseListItem(line)?.content ?: withoutHeading(line))

    private fun asListItem(line: String, marker: String, alreadyFits: (MdListItem) -> Boolean): String {
        val item = MdEditing.parseListItem(line) ?: return marker + withoutHeading(line)
        return if (alreadyFits(item)) line else item.indent + marker + item.content
    }

    private fun withoutHeading(line: String): String = headingMarker.replaceFirst(line, "")

    private fun changeLines(text: String, start: Int, end: Int, change: (String) -> String): MdEdit {
        val lineStart = if (start == 0) 0 else text.lastIndexOf('\n', start - 1) + 1
        val rawEnd = text.indexOf('\n', end)
        val lineEnd = if (rawEnd < 0) text.length else rawEnd
        val updated = text.substring(lineStart, lineEnd).split('\n').joinToString("\n", transform = change)
        return MdEdit(text.replaceRange(lineStart, lineEnd, updated), lineStart + updated.length)
    }

    private fun insertBlock(text: String, end: Int, block: String, afterBlankLine: Boolean = false): MdEdit {
        val rawEnd = text.indexOf('\n', end)
        val lineEnd = if (rawEnd < 0) text.length else rawEnd
        val lineStart = text.substring(0, lineEnd).lastIndexOf('\n') + 1
        val at = if (text.substring(lineStart, lineEnd).isBlank()) lineStart else lineEnd
        val above = text.substring(0, at)
        val gap = when {
            above.isEmpty() -> ""
            afterBlankLine && above.removeSuffix("\n").substringAfterLast('\n').isNotBlank() -> if (above.endsWith("\n")) "\n" else "\n\n"
            above.endsWith("\n") -> ""
            else -> "\n"
        }
        val inserted = gap + block
        return MdEdit(text.replaceRange(at, lineEnd, inserted), at + inserted.length)
    }

    private fun fence(text: String, start: Int, end: Int): MdEdit {
        val selected = text.substring(start, end)
        if (selected.isEmpty()) return insertBlock(text, end, "```\n\n```\n")
        val unwrapped = unfence(selected)
        if (unwrapped != null) return MdEdit(text.replaceRange(start, end, unwrapped), start + unwrapped.length)
        val body = if (selected.endsWith("\n")) selected.dropLast(1) else selected
        val inserted = "```\n$body\n```"
        return MdEdit(text.replaceRange(start, end, inserted), start + inserted.length)
    }

    private fun unfence(selected: String): String? {
        val lines = selected.trimEnd().split('\n')
        if (lines.size < 2) return null
        if (!fenceLine.matches(lines.first()) || !fenceLine.matches(lines.last())) return null
        return lines.subList(1, lines.size - 1).joinToString("\n")
    }

    fun match(query: String, label: (MdActionId) -> String = { "" }): List<MdActionId> {
        val trimmed = query.trim()
        if (trimmed.startsWith("/")) {
            val needle = trimmed.lowercase()
            return MdActionId.entries.filter { it.slash.startsWith(needle) }
        }
        val needle = Fold.searchText(trimmed)
        if (needle.isEmpty()) return MdActionId.entries
        return MdActionId.entries.filter { Fold.searchText(label(it)).contains(needle) || Fold.searchText(it.slash).contains(needle) }
    }

    fun matchSlash(typed: String): List<MdActionId> = if (typed.startsWith("/")) match(typed) else emptyList()

    fun slashTokenAt(text: String, caret: Int): String? {
        if (caret <= 0 || caret > text.length) return null
        val upto = text.substring(0, caret)
        val slash = upto.lastIndexOf('/')
        if (slash < 0) return null
        if (slash > 0 && !upto[slash - 1].isWhitespace()) return null
        val token = upto.substring(slash)
        if (token.any { it.isWhitespace() }) return null
        return token
    }

    fun applySlash(id: MdActionId, text: String, caret: Int, tableHeader: String = "Heading"): MdEdit {
        val token = slashTokenAt(text, caret)
        var current = text
        var at = caret
        if (token != null) {
            current = text.replaceRange(caret - token.length, caret, "")
            at = caret - token.length
        }
        return apply(id, current, at, at, tableHeader)
    }
}
