package com.ftapps.remft.data.notes

import java.io.ByteArrayOutputStream

object LongText {
    const val ONE_READ_BYTES = 500_000

    inline fun read(part: (start: Int, size: Int) -> ByteArray?): String {
        val out = ByteArrayOutputStream()
        while (true) {
            val bytes = part(out.size() + 1, ONE_READ_BYTES) ?: break
            out.write(bytes, 0, bytes.size)
            if (bytes.size < ONE_READ_BYTES) break
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }
}
