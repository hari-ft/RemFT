package com.ftapps.remft.domain.notes

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExternalDocumentsTest {
    private fun handle(n: Int) = ExternalDocHandle("content://doc/$n", ExternalDocuments.KIND_ANDROID_URI, "doc$n.md")

    @Test
    fun recentsRoundTripAndCap() {
        var recents = emptyList<ExternalDocHandle>()
        (1..15).forEach { recents = ExternalDocuments.push(recents, handle(it)) }
        assertEquals(12, recents.size)
        assertEquals("content://doc/15", recents.first().token)
        recents = ExternalDocuments.push(recents, handle(10))
        assertEquals("content://doc/10", recents.first().token)
        assertEquals(12, recents.size)
        assertEquals(recents, ExternalDocuments.parseRecents(ExternalDocuments.encodeRecents(recents)))
        assertEquals(11, ExternalDocuments.drop(recents, "content://doc/10").size)
    }

    @Test
    fun malformedRecentsAreSkipped() {
        assertEquals(emptyList<ExternalDocHandle>(), ExternalDocuments.parseRecents("not json"))
        val raw = "[{\"token\":\"a\",\"kind\":\"androidUri\",\"name\":\"A\"},{\"token\":\"\",\"kind\":\"androidUri\",\"name\":\"B\"}," +
            "{\"token\":\"c\",\"kind\":\"other\",\"name\":\"C\"},{\"token\":\"a\",\"kind\":\"androidUri\",\"name\":\"dup\"}]"
        assertEquals(listOf(ExternalDocHandle("a", "androidUri", "A")), ExternalDocuments.parseRecents(raw))
    }

    @Test
    fun decodeKeepsBomAndFlagsNonUtf8() {
        val withBom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "hi".toByteArray()
        val decoded = ExternalDocuments.decode(withBom)
        assertEquals(ExternalDecoded("hi", ExternalEncoding.Utf8Bom), decoded)
        assertArrayEquals(withBom, ExternalDocuments.encode(decoded.text, decoded.encoding))
        assertEquals(ExternalEncoding.NotText, ExternalDocuments.decode(byteArrayOf(0xC3.toByte(), 0x28)).encoding)
        assertEquals(ExternalEncoding.Utf8, ExternalDocuments.decode("é".toByteArray()).encoding)
    }

    private fun edited(raw: String, change: (String) -> String): String {
        val decoded = ExternalDocuments.decode(raw.toByteArray())
        return decoded.endings.restore(change(decoded.text), decoded.text)
    }

    @Test
    fun aFileIsShownWithPlainLineEndingsAndSavedWithItsOwn() {
        assertEquals("a\nb", ExternalDocuments.decode("a\r\nb".toByteArray()).text)
        assertEquals("a\r\nnew\r\nb", edited("a\r\nb") { it.replace("a\n", "a\nnew\n") })
        assertEquals("a\nnew\nb", edited("a\nb") { it.replace("a\n", "a\nnew\n") })
        assertEquals("a\rnew\rb", edited("a\rb") { it.replace("a\n", "a\nnew\n") })
        assertEquals("one line", edited("one line") { it })
    }

    @Test
    fun textPastedWithWindowsLineEndingsFollowsTheFile() {
        assertEquals("a\r\nb\r\nc", edited("a\r\nb") { it + "\r\nc" })
        assertEquals("a\nb\nc", edited("a\nb") { it + "\r\nc" })
    }

    @Test
    fun linesThatWereNotTouchedKeepTheirOwnEndingInAMixedFile() {
        val mixed = "a\r\nb\nc\r\nd\ne\r\n"
        assertEquals(mixed, edited(mixed) { it })
        assertEquals("a\r\nb\nC\r\nnew\r\nd\ne\r\n", edited(mixed) { it.replace("c\n", "C\nnew\n") })
        assertEquals("a\r\nb\nc\r\nd\ne\r\nf", edited(mixed) { it + "f" })
        assertEquals("a\r\n", edited(mixed) { "a\n" })
        assertEquals("", edited(mixed) { "" })
    }

    @Test
    fun aDraftComesBackAsItWasWritten() {
        val draft = ExternalDraft(handle(1), ExternalEncoding.Utf8Bom, "abc123", "a\r\n\"b\"", "a\n\"typed\" 漢😀")
        assertEquals(draft, ExternalDocuments.parseDraft(ExternalDocuments.encodeDraft(draft)))
        assertNull(ExternalDocuments.parseDraft("{\"token\":\"content://doc/1\""))
        assertNull(ExternalDocuments.parseDraft("{}"))
    }

    @Test
    fun sha256IsLowercaseHex() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", ExternalDocuments.sha256("abc".toByteArray()))
    }

    @Test
    fun theStreamedHashMatchesTheByteHashSoASaveCanCheckForChangesWithoutLoadingTheFile() {
        val bytes = ByteArray(100_000) { (it % 253).toByte() }
        assertEquals(ExternalDocuments.sha256(bytes), ExternalDocuments.sha256(bytes.inputStream()))
        assertEquals(ExternalDocuments.sha256(ByteArray(0)), ExternalDocuments.sha256(ByteArray(0).inputStream()))
    }
}
