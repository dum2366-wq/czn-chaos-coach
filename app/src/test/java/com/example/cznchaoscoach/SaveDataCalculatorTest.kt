package com.example.cznchaoscoach

import com.example.cznchaoscoach.data.CombatantState
import com.example.cznchaoscoach.data.SaveRules
import com.example.cznchaoscoach.domain.SaveDataCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SaveDataCalculatorTest {

    private val calculator = SaveDataCalculator(SaveRules.default())

    @Test
    fun `calculates neutral forbidden and monster costs accurately`() {
        val state = CombatantState(
            slotIndex = 0,
            name = "Orlea",
            displayedCap = 200,
            neutralCards = 2,       // 40
            forbiddenCards = 1,     // 20
            monsterCommon = 1,      // 20
            monsterRare = 1,        // 50
            monsterLegendary = 1    // 80
        )

        val b = calculator.calculate(state)
        assertEquals(40, b.neutralCost)
        assertEquals(20, b.forbiddenCost)
        assertEquals(20, b.monsterCommonCost)
        assertEquals(50, b.monsterRareCost)
        assertEquals(80, b.monsterLegendaryCost)
        assertEquals(210, b.totalUsed)
        assertTrue(b.isOverCap)
        assertTrue(b.hasForbiddenOverCapNote)
    }

    @Test
    fun `calculates divine epiphany and refinement costs`() {
        val state = CombatantState(
            slotIndex = 0,
            name = "Test",
            displayedCap = 80,
            divineEpiphanies = 2, // 40 (normal epiphany = 0, not counted)
            refinements = 3       // 30
        )
        val b = calculator.calculate(state)
        assertEquals(40, b.divineEpiphanyCost)
        assertEquals(30, b.refinementCost)
        assertEquals(70, b.totalUsed)
        assertFalse(b.isOverCap)
        assertFalse(b.hasForbiddenOverCapNote)
    }

    @Test
    fun `removal starting vs non-starting and max 5 clamp`() {
        val state = CombatantState(
            slotIndex = 0,
            name = "RemovalTest",
            displayedCap = 80,
            totalRemovals = 9,        // clamped to 5
            startingCardsRemoved = 7  // clamped to totalRemovals (5)
        )
        val normalized = calculator.normalize(state)
        assertEquals(5, normalized.totalRemovals)
        assertEquals(5, normalized.startingCardsRemoved)
        assertEquals(100, calculator.calculate(state).removalCost)

        val mixed = CombatantState(
            slotIndex = 1,
            name = "MixedRemoval",
            displayedCap = 80,
            totalRemovals = 4,
            startingCardsRemoved = 1 // 1 starting = 20, 3 non-starting = 0
        )
        assertEquals(20, calculator.calculate(mixed).removalCost)
    }

    @Test
    fun `duplication ladder 0 0 40 40 and max 4 clamp`() {
        assertEquals(0, calculator.computeDuplicationCost(0))
        assertEquals(0, calculator.computeDuplicationCost(1))
        assertEquals(0, calculator.computeDuplicationCost(2))
        assertEquals(40, calculator.computeDuplicationCost(3))
        assertEquals(80, calculator.computeDuplicationCost(4))
        // Clamped at maxDuplicates = 4
        assertEquals(80, calculator.computeDuplicationCost(7))
    }

    @Test
    fun `three combatants budgets are completely independent`() {
        val c1 = CombatantState(slotIndex = 0, name = "A", displayedCap = 80, neutralCards = 1)
        val c2 = CombatantState(slotIndex = 1, name = "B", displayedCap = 120, monsterRare = 2)
        val c3 = CombatantState(slotIndex = 2, name = "C", displayedCap = 170, duplicateCount = 4, refinements = 2)

        val results = calculator.calculateAll(listOf(c1, c2, c3))
        assertEquals(20, results[0].totalUsed)
        assertFalse(results[0].isOverCap)
        assertEquals(100, results[1].totalUsed)
        assertFalse(results[1].isOverCap)
        assertEquals(100, results[2].totalUsed) // 80 dup + 20 ref
        assertFalse(results[2].isOverCap)
    }
}
