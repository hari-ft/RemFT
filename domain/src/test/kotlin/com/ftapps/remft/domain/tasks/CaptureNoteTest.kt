package com.ftapps.remft.domain.tasks

import com.ftapps.remft.domain.notes.markdown.MarkdownParsing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CaptureNoteTest {
    private val fileId = "01JF".padEnd(26, 'A')

    private fun item(title: String, isDone: Boolean) = ChecklistItem(title, "T1", title, isDone, 0)

    @Test
    fun aCaptureWithNothingAttachedKeepsItsTextUntouched() {
        assertNull(CaptureNote.markdown(null, emptyList(), emptyList()))
        assertEquals("Plan \n", CaptureNote.markdown("Plan \n", emptyList(), emptyList()))
    }

    @Test
    fun theChecklistAndTheFilesFollowTheText() {
        assertEquals(
            "Plan\n\n- [ ] Seeds\n- [x] Soil\n\n![bed.png](remft://file/$fileId)",
            CaptureNote.markdown(
                "Plan \n",
                listOf(item("Seeds", false), item("Soil", true)),
                listOf(CaptureFile(fileId, "bed.png", "image/png")),
            ),
        )
    }

    @Test
    fun aFileLinkLeadsBackToThatFile() {
        val text = CaptureNote.markdown(null, emptyList(), listOf(CaptureFile(fileId, "scan [1].pdf", "application/pdf")))!!
        assertEquals("[scan (1).pdf](remft://file/$fileId)", text)
        assertEquals(fileId, MarkdownParsing.remftFileId(text.substringAfter("](").removeSuffix(")")))
    }
}
