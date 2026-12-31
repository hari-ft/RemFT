package com.ftapps.remft.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MinSdkApiTest {
    private val sources: File
        get() = File(System.getProperty("fixtures.dir") ?: error("fixtures.dir not set")).resolveSibling("domain/src/main")

    private val tooNew = mapOf(
        "java.nio.file" to Regex("""\bjava\.nio\.file\b|\bkotlin\.io\.path\b"""),
        "File.toPath" to Regex("""\btoPath\b"""),
        "ZipEntry local time" to Regex("""\b[sg]etTimeLocal\b|\btimeLocal\b"""),
        "named regex group" to Regex("""\(\?<[A-Za-z]|\bgroups\s*(?:\[|\.\s*get\s*\()\s*["]|\.\s*group\s*\(\s*["]"""),
        "URL coder without a call" to Regex("""\bimport\s+java\.net\.URL(?:De|En)coder\.|\bURL(?:De|En)coder\s*::"""),
    )

    private val urlCoderCall = Regex("""\bURL(?:De|En)coder\s*\.\s*(?:de|en)code\s*\(""")

    private fun argumentsFrom(source: String, open: Int): String {
        var depth = 1
        var at = open
        while (at < source.length) {
            if (source[at] == '(') depth += 1
            if (source[at] == ')') depth -= 1
            if (depth == 0) break
            at += 1
        }
        return source.substring(open, at)
    }

    private fun namesUtf8(arguments: String): Boolean =
        arguments.trim().removeSuffix(",").trimEnd().endsWith("\"UTF-8\"")

    private fun violations(source: String): List<String> {
        val named = tooNew.flatMap { (name, pattern) -> pattern.findAll(source).map { it.range.first to name } }
        val charsets = urlCoderCall.findAll(source)
            .filterNot { namesUtf8(argumentsFrom(source, it.range.last + 1)) }
            .map { it.range.first to "URL coder with a Charset" }
        return (named + charsets).sortedBy { it.first }.map { (at, name) ->
            "${source.substring(0, at).count { it == '\n' } + 1} $name"
        }
    }

    @Test
    fun domainUsesOnlyWhatAndroid7Has() {
        val files = sources.walkTopDown().filter { it.extension == "kt" || it.extension == "java" }.toList()
        assertTrue(files.isNotEmpty())
        val found = files.flatMap { file ->
            violations(file.readText()).map { "${file.relativeTo(sources).invariantSeparatorsPath}:$it" }
        }
        assertEquals("missing on Android 7 (API 24)", emptyList<String>(), found)
    }

    @Test
    fun everyTooNewFormIsNoticed() {
        for (line in listOf(
            "URLDecoder.decode(raw.replace(\"+\", \"%2B\"), Charsets.UTF_8)",
            "URLEncoder.encode(raw, StandardCharsets.UTF_8)",
            "import java.net.URLDecoder.decode",
            "raw.map(URLDecoder::decode)",
            "import java.nio.file.Files",
            "import kotlin.io.path.exists",
            "store.move(from.toPath())",
            "entry.setTimeLocal(time)",
            "entry.timeLocal = time",
            "Regex(\"(?<bold>x)\")",
            "match.groups[\"bold\"]",
            "match.groups.get(\"bold\")",
            "matcher.group(\"bold\")",
        )) {
            assertEquals(line, 1, violations("\n$line\n").size)
            assertTrue(line, violations("\n$line\n").single().startsWith("2 "))
        }
    }

    @Test
    fun theOlderFormsAreAllowed() {
        for (line in listOf(
            "URLDecoder.decode(raw.replace(\"+\", \"%2B\"), \"UTF-8\")",
            "URLEncoder.encode(raw, \"UTF-8\")",
            "import java.net.URLDecoder",
            "import java.nio.ByteBuffer",
            "entry.time = millis",
            "Regex(\"(?<=a)b(?<!c)\")",
            "match.groups[1]",
            "matcher.group(1)",
        )) {
            assertEquals(line, emptyList<String>(), violations(line))
        }
    }
}
