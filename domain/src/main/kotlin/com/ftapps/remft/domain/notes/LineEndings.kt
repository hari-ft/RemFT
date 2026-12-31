package com.ftapps.remft.domain.notes

import com.ftapps.remft.domain.notes.markdown.MarkdownParsing

data class LineEndings(val usual: String = "\n", val each: List<String> = emptyList()) {
    fun restore(text: String, before: String): String {
        val clean = normalised(text)
        if (each.isEmpty()) return if (usual == "\n") clean else clean.replace("\n", usual)
        val head = clean.commonPrefixWith(before)
        val left = minOf(clean.length, before.length) - head.length
        val tail = clean.takeLast(left).commonSuffixWith(before.takeLast(left))
        val untouchedAbove = head.count { it == '\n' }
        val untouchedBelow = tail.count { it == '\n' }
        val breaks = clean.count { it == '\n' }
        var index = 0
        return buildString(clean.length + breaks) {
            for (char in clean) {
                if (char != '\n') {
                    append(char)
                    continue
                }
                val ending = when {
                    index < untouchedAbove -> each.getOrNull(index)
                    index >= breaks - untouchedBelow -> each.getOrNull(each.size - (breaks - index))
                    else -> null
                }
                append(ending ?: usual)
                index++
            }
        }
    }

    companion object {
        private val lineBreak = Regex("\r\n|\r|\n")

        fun normalised(raw: String): String = MarkdownParsing.normalizeNewlines(raw)

        fun of(raw: String): LineEndings {
            if ('\r' !in raw) return LineEndings()
            val found = lineBreak.findAll(raw).map { it.value }.toList()
            val usual = found.groupingBy { it }.eachCount().maxBy { it.value }.key
            return LineEndings(usual, if (found.all { it == usual }) emptyList() else found)
        }
    }
}
