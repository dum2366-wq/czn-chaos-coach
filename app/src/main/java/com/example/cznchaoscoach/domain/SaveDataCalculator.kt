package com.example.cznchaoscoach.domain

import com.example.cznchaoscoach.data.CombatantState
import com.example.cznchaoscoach.data.SaveDataBreakdown
import com.example.cznchaoscoach.data.SaveRules

/**
 * Pure Save Data calculator using dynamic weights & limits from [SaveRules].
 * Independent per Combatant (budget is never shared across the 3 slots).
 */
class SaveDataCalculator(private val rules: SaveRules = SaveRules.default()) {

    /**
     * Normalizes & clamps a [CombatantState] so that:
     * - all counts are non-negative
     * - totalRemovals <= limits.maxRemovals
     * - startingCardsRemoved <= totalRemovals
     * - duplicateCount <= limits.maxDuplicates
     * - displayedCap >= 0
     */
    fun normalize(state: CombatantState): CombatantState {
        val clampedTotalRemovals = state.totalRemovals.coerceIn(0, rules.limits.maxRemovals)
        val clampedStartingRemoved = state.startingCardsRemoved.coerceIn(0, clampedTotalRemovals)
        val clampedDuplicates = state.duplicateCount.coerceIn(0, rules.limits.maxDuplicates)

        return state.copy(
            displayedCap = state.displayedCap.coerceAtLeast(0),
            neutralCards = state.neutralCards.coerceAtLeast(0),
            forbiddenCards = state.forbiddenCards.coerceAtLeast(0),
            monsterCommon = state.monsterCommon.coerceAtLeast(0),
            monsterRare = state.monsterRare.coerceAtLeast(0),
            monsterLegendary = state.monsterLegendary.coerceAtLeast(0),
            divineEpiphanies = state.divineEpiphanies.coerceAtLeast(0),
            refinements = state.refinements.coerceAtLeast(0),
            totalRemovals = clampedTotalRemovals,
            startingCardsRemoved = clampedStartingRemoved,
            duplicateCount = clampedDuplicates
        )
    }

    /**
     * Computes duplication cost using the ladder from [SaveRules.costs.duplicationLadder].
     * For Season 2 default `[0, 0, 40, 40]`:
     * 0 -> 0, 1 -> 0, 2 -> 0, 3 -> 40, 4 -> 80.
     */
    fun computeDuplicationCost(duplicateCount: Int): Int {
        val clamped = duplicateCount.coerceIn(0, rules.limits.maxDuplicates)
        val ladder = rules.costs.duplicationLadder
        var total = 0
        for (i in 0 until clamped) {
            total += ladder.getOrElse(i) { ladder.lastOrNull() ?: 0 }
        }
        return total
    }

    fun calculate(rawState: CombatantState): SaveDataBreakdown {
        val s = normalize(rawState)
        val c = rules.costs

        val neutralCost = s.neutralCards * c.neutralCard
        val forbiddenCost = s.forbiddenCards * c.forbiddenCard
        val monsterCommonCost = s.monsterCommon * c.monsterCommon
        val monsterRareCost = s.monsterRare * c.monsterRare
        val monsterLegendaryCost = s.monsterLegendary * c.monsterLegendary
        val divineEpiphanyCost = s.divineEpiphanies * c.divineEpiphany
        val refinementCost = s.refinements * c.equipmentRefinement
        // Non-starting removals cost 0; only starting cards removed carry cost
        val removalCost = s.startingCardsRemoved * c.startingCardRemoved
        val duplicationCost = computeDuplicationCost(s.duplicateCount)

        val totalUsed = neutralCost +
            forbiddenCost +
            monsterCommonCost +
            monsterRareCost +
            monsterLegendaryCost +
            divineEpiphanyCost +
            refinementCost +
            removalCost +
            duplicationCost

        val isOverCap = totalUsed > s.displayedCap

        return SaveDataBreakdown(
            neutralCost = neutralCost,
            forbiddenCost = forbiddenCost,
            monsterCommonCost = monsterCommonCost,
            monsterRareCost = monsterRareCost,
            monsterLegendaryCost = monsterLegendaryCost,
            divineEpiphanyCost = divineEpiphanyCost,
            refinementCost = refinementCost,
            removalCost = removalCost,
            duplicationCost = duplicationCost,
            totalUsed = totalUsed,
            displayedCap = s.displayedCap,
            isOverCap = isOverCap,
            hasForbiddenOverCapNote = s.forbiddenCards > 0 && isOverCap
        )
    }

    fun calculateAll(states: List<CombatantState>): List<SaveDataBreakdown> {
        return states.map { calculate(it) }
    }
}
