package com.example.cznchaoscoach

import com.example.cznchaoscoach.data.Encounter
import com.example.cznchaoscoach.data.EncounterOption
import com.example.cznchaoscoach.domain.EncounterFuzzyMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EncounterFuzzyMatcherTest {

    private val matcher = EncounterFuzzyMatcher()

    private val sampleEncounters = listOf(
        Encounter(
            id = "gallery",
            title = "Gallery of Possibilities",
            region = "Sample",
            options = listOf(
                EncounterOption("Ask about the artwork", "Have Equipment #001", "eq_001", "Divine Epiphany", listOf("Divine")),
                EncounterOption("Destroy the canvas", null, null, "Decrease Stress", listOf("Stress"))
            )
        ),
        Encounter(
            id = "altar",
            title = "Whispering Altar",
            region = "Sample",
            options = listOf(
                EncounterOption("Offer a fragment of memory", null, null, "Remove 1 card", listOf("Remove"))
            )
        ),
        Encounter(
            id = "merchant",
            title = "Wandering Clockwork Merchant",
            region = "Sample",
            options = listOf(
                EncounterOption("Inspect rare gears", null, null, "Gain Equipment", listOf("Equipment"))
            )
        )
    )

    @Test
    fun `exact match returns score 100 percent`() {
        val matches = matcher.match("Gallery of Possibilities", sampleEncounters)
        assertTrue(matches.isNotEmpty())
        assertEquals("gallery", matches.first().encounter.id)
        assertEquals(100, matches.first().percent)
    }

    @Test
    fun `matches OCR typo with 1 to 2 wrong letters`() {
        val matches = matcher.match("Galery of Possibiities", sampleEncounters)
        assertTrue(matches.isNotEmpty())
        assertEquals("gallery", matches.first().encounter.id)
        assertTrue(matches.first().percent >= 75)
    }

    @Test
    fun `ignores uppercase and OCR noise symbols`() {
        val matches = matcher.match("!! WHISPERING... ALTAR ###", sampleEncounters)
        assertTrue(matches.isNotEmpty())
        assertEquals("altar", matches.first().encounter.id)
        assertTrue(matches.first().percent >= 90)
    }

    @Test
    fun `matches partial word query`() {
        val matches = matcher.match("Clockwork", sampleEncounters)
        assertTrue(matches.isNotEmpty())
        assertEquals("merchant", matches.first().encounter.id)
    }

    @Test
    fun `returns empty when no match found`() {
        val matches = matcher.match("Completely Unrelated Random Text ZZZ", sampleEncounters)
        assertTrue(matches.isEmpty())
    }
}
