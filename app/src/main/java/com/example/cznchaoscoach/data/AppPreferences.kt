package com.example.cznchaoscoach.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lightweight SharedPreferences storage for settings and the 3 independent Combatant states.
 */
class AppPreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var showIconsInOverlay: Boolean
        get() = prefs.getBoolean(KEY_SHOW_ICONS, true)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_ICONS, value).apply()

    var ocrCropMode: OcrCropMode
        get() = OcrCropMode.fromPref(prefs.getString(KEY_OCR_CROP_MODE, OcrCropMode.CENTER_60.prefValue))
        set(value) = prefs.edit().putString(KEY_OCR_CROP_MODE, value.prefValue).apply()

    fun loadCombatants(): List<CombatantState> {
        val raw = prefs.getString(KEY_COMBATANTS, null)
        if (raw.isNullOrBlank()) return defaultCombatants()
        return runCatching {
            val arr = JSONArray(raw)
            val result = mutableListOf<CombatantState>()
            for (i in 0 until 3) {
                val obj = arr.optJSONObject(i)
                if (obj != null) {
                    result.add(
                        CombatantState(
                            slotIndex = i,
                            name = obj.optString("name", defaultName(i)),
                            iconId = obj.optString("iconId", "").takeIf { it.isNotBlank() },
                            displayedCap = obj.optInt("displayedCap", 80).coerceAtLeast(0),
                            neutralCards = obj.optInt("neutralCards", 0).coerceAtLeast(0),
                            forbiddenCards = obj.optInt("forbiddenCards", 0).coerceAtLeast(0),
                            monsterCommon = obj.optInt("monsterCommon", 0).coerceAtLeast(0),
                            monsterRare = obj.optInt("monsterRare", 0).coerceAtLeast(0),
                            monsterLegendary = obj.optInt("monsterLegendary", 0).coerceAtLeast(0),
                            divineEpiphanies = obj.optInt("divineEpiphanies", 0).coerceAtLeast(0),
                            refinements = obj.optInt("refinements", 0).coerceAtLeast(0),
                            startingCardsRemoved = obj.optInt("startingCardsRemoved", 0).coerceAtLeast(0),
                            totalRemovals = obj.optInt("totalRemovals", 0).coerceAtLeast(0),
                            duplicateCount = obj.optInt("duplicateCount", 0).coerceAtLeast(0)
                        )
                    )
                } else {
                    result.add(defaultCombatant(i))
                }
            }
            result
        }.getOrElse { defaultCombatants() }
    }

    fun saveCombatants(combatants: List<CombatantState>) {
        val arr = JSONArray()
        combatants.take(3).forEachIndexed { idx, c ->
            val obj = JSONObject().apply {
                put("slotIndex", idx)
                put("name", c.name)
                put("iconId", c.iconId ?: "")
                put("displayedCap", c.displayedCap)
                put("neutralCards", c.neutralCards)
                put("forbiddenCards", c.forbiddenCards)
                put("monsterCommon", c.monsterCommon)
                put("monsterRare", c.monsterRare)
                put("monsterLegendary", c.monsterLegendary)
                put("divineEpiphanies", c.divineEpiphanies)
                put("refinements", c.refinements)
                put("startingCardsRemoved", c.startingCardsRemoved)
                put("totalRemovals", c.totalRemovals)
                put("duplicateCount", c.duplicateCount)
            }
            arr.put(obj)
        }
        prefs.edit().putString(KEY_COMBATANTS, arr.toString()).apply()
    }

    fun defaultCombatant(slotIndex: Int): CombatantState = CombatantState(
        slotIndex = slotIndex,
        name = defaultName(slotIndex),
        iconId = if (slotIndex == 0) "orlea" else null,
        displayedCap = 80
    )

    private fun defaultCombatants(): List<CombatantState> = List(3) { defaultCombatant(it) }

    private fun defaultName(slotIndex: Int): String = when (slotIndex) {
        0 -> "Orlea"
        1 -> "Combatant 2"
        else -> "Combatant 3"
    }

    companion object {
        private const val PREFS_NAME = "czn_chaos_coach_prefs"
        private const val KEY_SHOW_ICONS = "show_icons_in_overlay"
        private const val KEY_OCR_CROP_MODE = "ocr_crop_mode"
        private const val KEY_COMBATANTS = "combatants_state_json"
    }
}
