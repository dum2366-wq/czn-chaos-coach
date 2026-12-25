package com.example.cznchaoscoach.data

data class SaveRules(
    val version: String,
    val costs: SaveCosts,
    val limits: SaveLimits
) {
    companion object {
        fun default(): SaveRules = SaveRules(
            version = "Season 2 overhaul (2026-02-04)",
            costs = SaveCosts(
                neutralCard = 20,
                forbiddenCard = 20,
                monsterCommon = 20,
                monsterRare = 50,
                monsterLegendary = 80,
                divineEpiphany = 20,
                equipmentRefinement = 10,
                startingCardRemoved = 20,
                duplicationLadder = listOf(0, 0, 40, 40)
            ),
            limits = SaveLimits(
                maxRemovals = 5,
                maxDuplicates = 4
            )
        )
    }
}

data class SaveCosts(
    val neutralCard: Int,
    val forbiddenCard: Int,
    val monsterCommon: Int,
    val monsterRare: Int,
    val monsterLegendary: Int,
    val divineEpiphany: Int,
    val equipmentRefinement: Int,
    val startingCardRemoved: Int,
    val duplicationLadder: List<Int>
)

data class SaveLimits(
    val maxRemovals: Int,
    val maxDuplicates: Int
)

data class Encounter(
    val id: String,
    val title: String,
    val region: String,
    val options: List<EncounterOption>
)

data class EncounterOption(
    val choice: String,
    val condition: String?,
    val conditionIconId: String?,
    val outcome: String,
    val tags: List<String>
)

data class EncounterMatch(
    val encounter: Encounter,
    val score: Double // 0.0 .. 1.0
) {
    val percent: Int get() = (score * 100.0).toInt().coerceIn(0, 100)
}

data class NamedItem(
    val name: String,
    val iconId: String? = null
)

data class DeckNote(
    val combatant: String,
    val iconId: String?,
    val copyPriority: List<NamedItem>,
    val removePriority: List<NamedItem>,
    val epiphanyTargets: List<String>,
    val equipmentTargets: List<NamedItem>,
    val notes: String
)

data class CombatantState(
    val slotIndex: Int,
    val name: String,
    val iconId: String? = null,
    val displayedCap: Int = 80,
    val neutralCards: Int = 0,
    val forbiddenCards: Int = 0,
    val monsterCommon: Int = 0,
    val monsterRare: Int = 0,
    val monsterLegendary: Int = 0,
    val divineEpiphanies: Int = 0,
    val refinements: Int = 0,
    val startingCardsRemoved: Int = 0,
    val totalRemovals: Int = 0,
    val duplicateCount: Int = 0
)

data class SaveDataBreakdown(
    val neutralCost: Int,
    val forbiddenCost: Int,
    val monsterCommonCost: Int,
    val monsterRareCost: Int,
    val monsterLegendaryCost: Int,
    val divineEpiphanyCost: Int,
    val refinementCost: Int,
    val removalCost: Int,
    val duplicationCost: Int,
    val totalUsed: Int,
    val displayedCap: Int,
    val isOverCap: Boolean,
    val hasForbiddenOverCapNote: Boolean
)

enum class IconCategory(val folderName: String) {
    COMBATANTS("combatants"),
    EQUIPMENT("equipment"),
    CARDS("cards");

    companion object {
        fun fromFolder(folder: String): IconCategory? {
            val normalized = folder.trim().lowercase()
            return entries.firstOrNull { it.folderName == normalized }
        }
    }
}

enum class IconImportMode {
    REPLACE,
    MERGE
}

data class IconImportSummary(
    val combatantsImported: Int,
    val equipmentImported: Int,
    val cardsImported: Int,
    val skippedCount: Int,
    val abortedReason: String? = null
) {
    val totalImported: Int get() = combatantsImported + equipmentImported + cardsImported
}

data class IconPackStats(
    val combatantsCount: Int,
    val equipmentCount: Int,
    val cardsCount: Int,
    val totalSizeBytes: Long
) {
    val totalCount: Int get() = combatantsCount + equipmentCount + cardsCount
    val totalSizeMb: Double get() = totalSizeBytes.toDouble() / (1024.0 * 1024.0)
}

enum class OcrCropMode(val prefValue: String, val label: String) {
    FULL("full", "Full Screen"),
    CENTER_60("center_60", "Tengah 60%"),
    TOP_45("top_45", "Atas 45%");

    companion object {
        fun fromPref(value: String?): OcrCropMode {
            return entries.firstOrNull { it.prefValue == value } ?: CENTER_60
        }
    }
}
