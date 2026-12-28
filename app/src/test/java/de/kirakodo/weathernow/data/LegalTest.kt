package de.kirakodo.weathernow.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LegalTest {
    private fun text(slug: String) = File("src/main/assets/" + Legal.asset(slug)).readText()

    @Test fun alleTexteSindInDerApp() = Legal.PAGES.forEach { (slug, _) ->
        val blocks = Legal.parse(text(slug))
        assertTrue(slug, blocks.count { it.kind == Legal.Kind.HEADING } >= 4)
        assertFalse(slug, blocks.any { it.text.startsWith("#") || it.text.contains("\n- ") })
    }

    @Test fun datenschutzIstGleichWieImRepo() = assertEquals(File("../docs/DATENSCHUTZ.md").readText(), text("datenschutz"))

    @Test fun linksBleibenInDerApp() = Legal.PAGES.forEach { (slug, _) ->
        Legal.parse(text(slug)).flatMap { Legal.inline(it.text) }.mapNotNull { it.href }.forEach { h ->
            assertTrue(h, h.startsWith("mailto:") || h.removePrefix(Legal.INTERNAL) in Legal.PAGES.map { it.first })
        }
    }

    @Test fun fettUndLinks() = assertEquals(
        listOf(Legal.Part("a "), Legal.Part("b", bold = true), Legal.Part(" "), Legal.Part("c", href = "recht:impressum")),
        Legal.inline("a **b** [c](recht:impressum)"),
    )
}
