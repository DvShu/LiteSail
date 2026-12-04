package com.joel.litesail.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchAddressEditorTest {
    @Test
    fun replacesProtocolAndKeepsTheCursorRelativeToTheHost() {
        val input = "  HTTP://example.org"
        val afterHostStart = SearchAddressEditor.replaceProtocol(input, input.indexOf('.'), "https://")
        assertEquals("https://example.org", apply(input, afterHostStart))
        assertEquals("https://example".length, afterHostStart.cursor)

        val insideProtocol = SearchAddressEditor.replaceProtocol(input, 3, "https://")
        assertEquals("https://".length, insideProtocol.cursor)

        val withoutSelection = SearchAddressEditor.replaceProtocol("example.org", -1, "https://")
        assertEquals("https://example.org".length, withoutSelection.cursor)
    }

    @Test
    fun addsWwwAtTheHostAndKeepsExistingPrefixes() {
        val input = "https://example.org"
        val edit = requireNotNull(SearchAddressEditor.addWwwPrefix(input, 0, "www."))
        assertEquals("https://www.example.org", apply(input, edit))
        assertEquals("https://www.".length, edit.cursor)
        assertNull(SearchAddressEditor.addWwwPrefix("https://WWW.example.org", 17, "www."))
    }

    @Test
    fun replacesReversedSelectionsAndAppendsWhenThereIsNoSelection() {
        val input = "example.cn/path"
        val edit = SearchAddressEditor.replaceSelection(input, 10, 7, ".com")
        assertEquals("example.com/path", apply(input, edit))
        assertEquals("example.com".length, edit.cursor)

        val noSelection = SearchAddressEditor.replaceSelection("example", -1, -1, ".cn")
        assertEquals("example.cn", apply("example", noSelection))
        assertEquals("example.cn".length, noSelection.cursor)
    }

    private fun apply(input: String, edit: SearchAddressEditor.Edit): String =
        input.replaceRange(edit.start, edit.end, edit.replacement)
}
