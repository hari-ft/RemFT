package com.ftapps.remft.domain.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteTextTest {
    @Test
    fun plainTextStripsMarkdownSyntax() {
        val markdown = "# Plan\n\n- [ ] buy **milk**\n1. call [shop](https://example.com)\n> quoted ==mark==\n\n```\ncode here\n```\n![pic](remft://file/x)"
        assertEquals("Plan buy milk call shop quoted mark", NoteText.plainTextFromMarkdown(markdown))
    }

    @Test
    fun tableDividerRowsLeaveNoDashesInThePreview() {
        val markdown = "| Item | Qty |\n| --- | :---: |\n| Tent | 1 |\n\nA | B\n---|---\nC | D"
        assertEquals("Item Qty Tent 1 A B C D", NoteText.plainTextFromMarkdown(markdown))
    }

    @Test
    fun aDashInATableCellIsKept() {
        assertEquals("Item Qty - Tent 1", NoteText.plainTextFromMarkdown("| Item | Qty |\n|---|---|\n| - | |\n| Tent | 1 |"))
    }

    @Test
    fun plainTextOfNothingIsEmpty() {
        assertEquals("", NoteText.plainTextFromMarkdown(null))
        assertEquals("", NoteText.plainTextFromMarkdown(""))
    }

    @Test
    fun plainTextIsCapped() {
        assertEquals(NoteText.MAX_PLAIN_TEXT, NoteText.plainTextFromMarkdown("a".repeat(70_000)).length)
    }

    @Test
    fun frontMatterIsDropped() {
        assertEquals("Body", NoteText.plainTextFromMarkdown("---\ntitle: x\n---\nBody"))
    }

    @Test
    fun snippetIsCut() {
        assertEquals(160, NoteText.snippet("b".repeat(300)).length)
    }

    @Test
    fun emptyTitleSavesAsUntitled() {
        assertEquals("Untitled", NoteText.savedTitle("   ", "Untitled"))
        assertEquals("Trip", NoteText.savedTitle("  Trip ", "Untitled"))
    }

    @Test
    fun leadingH1BecomesTheTitle() {
        val split = NoteText.splitMarkdownTitle("\n# Hiking plan\n\nroute one\n", "file")
        assertEquals("Hiking plan", split.title)
        assertEquals("route one\n", split.body)
        val none = NoteText.splitMarkdownTitle("## Sub\ntext", "file")
        assertEquals("file", none.title)
        assertEquals("## Sub\ntext", none.body)
    }

    @Test
    fun anImportWithWindowsLineEndingsAndNoTitleIsStoredWithPlainOnes() {
        assertEquals(TitledMarkdown("file", "one\ntwo\n"), NoteText.splitMarkdownTitle("one\r\ntwo\r\n", "file"))
    }

    @Test
    fun theSizeLimitCountsBytesNotCharacters() {
        assertEquals(1 + 2 + 3 + 4, NoteText.utf8Bytes("aé漢😀"))
        assertEquals("aé漢😀".toByteArray().size, NoteText.utf8Bytes("aé漢😀"))
        val latin = "a".repeat(NoteText.MARKDOWN_MAX_BYTES)
        assertTrue(NoteText.fits("t", latin))
        assertFalse(NoteText.fits("t", latin + "a"))
        val wide = "漢".repeat(NoteText.MARKDOWN_MAX_BYTES / 3)
        assertTrue(NoteText.fits("t", wide))
        assertFalse(NoteText.fits("t", wide + "漢"))
        assertFalse(NoteText.fits("a".repeat(NoteText.TITLE_MAX_BYTES + 1), "x"))
    }

    @Test
    fun aNoteThatIsAlreadyTooBigMayBeKeptOrCutButNotGrow() {
        val stored = "a".repeat(NoteText.MARKDOWN_MAX_BYTES + 100)
        assertTrue(NoteText.fits("t", stored, "t", stored))
        assertTrue(NoteText.fits("t", stored.dropLast(1), "t", stored))
        assertFalse(NoteText.fits("t", stored + "a", "t", stored))
    }

    @Test
    fun countsWordsAndCharacters() {
        assertEquals(TextCounts(0, 3), NoteText.countText("   "))
        assertEquals(TextCounts(3, 15), NoteText.countText("one two\n three "))
    }

    @Test
    fun fileStemDropsExtension() {
        assertEquals("notes.v2", NoteText.fileStem("notes.v2.md"))
        assertEquals(".md", NoteText.fileStem(".md"))
    }
}
