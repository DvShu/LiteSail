package com.joel.litesail.search

internal object SearchAddressEditor {
    private val httpPrefix = Regex("^\\s*https?://", RegexOption.IGNORE_CASE)

    data class Edit(val start: Int, val end: Int, val replacement: String, val cursor: Int)

    fun replaceProtocol(input: CharSequence, selectionEnd: Int, protocol: String): Edit {
        val hostStart = hostStart(input)
        val cursor = selectionEnd.takeIf { it >= 0 } ?: input.length
        val newLength = input.length - hostStart + protocol.length
        val newCursor = (cursor - hostStart + protocol.length).coerceIn(protocol.length, newLength)
        return Edit(0, hostStart, protocol, newCursor)
    }

    fun addWwwPrefix(input: CharSequence, selectionEnd: Int, prefix: String): Edit? {
        val hostStart = hostStart(input)
        if (input.startsWith(prefix, hostStart, ignoreCase = true)) return null
        val cursor = selectionEnd.takeIf { it >= 0 } ?: input.length
        return Edit(hostStart, hostStart, prefix, maxOf(cursor, hostStart) + prefix.length)
    }

    fun replaceSelection(input: CharSequence, selectionStart: Int, selectionEnd: Int, value: String): Edit {
        val anchor = selectionStart.takeIf { it >= 0 } ?: input.length
        val cursor = selectionEnd.takeIf { it >= 0 } ?: anchor
        val start = minOf(anchor, cursor)
        return Edit(start, maxOf(anchor, cursor), value, start + value.length)
    }

    private fun hostStart(input: CharSequence): Int =
        httpPrefix.find(input)?.value?.length
            ?: input.indexOfFirst { !it.isWhitespace() }.takeIf { it >= 0 }
            ?: input.length
}
