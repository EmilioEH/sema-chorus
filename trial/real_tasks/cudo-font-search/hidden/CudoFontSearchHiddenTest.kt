package com.emilioeh.cudo

import com.emilioeh.cudo.ui.FontEntry
import com.emilioeh.cudo.ui.Fonts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CudoFontSearchHiddenTest {
    private val sample = listOf(
        FontEntry("Azeret Mono", "Mono"),
        FontEntry("Mono Plus", "Mono"),
        FontEntry("JetBrains Mono", "Mono"),
        FontEntry("Roboto", "Sans"),
        FontEntry("Inter", "Sans"),
        FontEntry("Alpha Sans", "Sans"),
    )

    @Test fun searchPutsBuiltInFontsBeforeNonBuiltIn() {
        val out = Fonts.search(sample, "mono", null)
        assertEquals(3, out.size)
        assertTrue("Expected built-in font JetBrains Mono first, got ${out.map { it.name }}", Fonts.isBuiltIn(out[0].name))
        assertTrue(out.drop(1).none { Fonts.isBuiltIn(it.name) })
    }

    @Test fun searchWithCategoryFilterPutsBuiltInFirst() {
        val out = Fonts.search(sample, "a", "Sans")
        assertTrue(out.all { it.category == "Sans" })
        val firstNonBuiltIn = out.indexOfFirst { !Fonts.isBuiltIn(it.name) }
        val lastBuiltIn = out.indexOfLast { Fonts.isBuiltIn(it.name) }
        if (lastBuiltIn >= 0 && firstNonBuiltIn >= 0) {
            assertTrue("Expected built-in Sans fonts before non-built-in, got ${out.map { it.name }}", lastBuiltIn < firstNonBuiltIn)
        }
        // Check with query matching both Inter and another Sans ("e")
        val both = listOf(
            FontEntry("Abel", "Sans"),
            FontEntry("Better Sans", "Sans"),
            FontEntry("Inter", "Sans"),
            FontEntry("Inter Display", "Display"),
        )
        val res = Fonts.search(both, "e", "Sans")
        assertEquals(3, res.size)
        assertTrue(res.all { it.category == "Sans" })
        assertEquals("Inter", res[0].name)
        assertEquals(setOf("Inter", "Better Sans", "Abel"), res.map { it.name }.toSet())
    }

    @Test fun blankQueryKeepsAllFonts() {
        assertEquals(sample.size, Fonts.search(sample, "   ", null).size)
    }

    @Test fun caseInsensitivePartialSearchStillFilters() {
        val out = Fonts.search(sample, "MONO", null)
        assertEquals(3, out.size)
        assertEquals("JetBrains Mono", out[0].name)
        assertTrue(out.all { it.name.contains("mono", ignoreCase = true) })
    }
}
