package com.example.cznchaoscoach.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Loads JSON data (rules, encounters, decks) from filesDir overrides if present,
 * otherwise falling back to bundled default seed files in assets/.
 * Uses defensive org.json parsing for optional fields.
 */
class JsonRepository(private val context: Context) {

    companion object {
        const val FILE_RULES = "rules.json"
        const val FILE_ENCOUNTERS = "encounters.json"
        const val FILE_DECKS = "decks.json"
    }

    private fun overrideFile(name: String): File = File(context.filesDir, name)

    fun readRawJson(fileName: String): String {
        val local = overrideFile(fileName)
        if (local.exists() && local.isFile && local.length() > 0L) {
            return local.readText(Charsets.UTF_8)
        }
        return context.assets.open(fileName).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    fun hasOverride(fileName: String): Boolean {
        val local = overrideFile(fileName)
        return local.exists() && local.isFile && local.length() > 0L
    }

    fun saveOverride(fileName: String, content: String): Result<Unit> {
        return runCatching {
            // Validate JSON parses cleanly according to its expected schema before saving
            when (fileName) {
                FILE_RULES -> parseRules(content)
                FILE_ENCOUNTERS -> parseEncounters(content)
                FILE_DECKS -> parseDecks(content)
                else -> error("Unknown JSON file: $fileName")
            }
            overrideFile(fileName).writeText(content, Charsets.UTF_8)
        }
    }

    fun resetAllOverrides() {
        listOf(FILE_RULES, FILE_ENCOUNTERS, FILE_DECKS).forEach { name ->
            val file = overrideFile(name)
            if (file.exists()) file.delete()
        }
    }

    fun exportTemplateJson(fileName: String): String {
        return context.assets.open(fileName).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    fun loadRules(): SaveRules {
        return runCatching { parseRules(readRawJson(FILE_RULES)) }
            .getOrElse { SaveRules.default() }
    }

    fun loadEncounters(): List<Encounter> {
        return runCatching { parseEncounters(readRawJson(FILE_ENCOUNTERS)) }
            .getOrElse { emptyList() }
    }

    fun loadDecks(): List<DeckNote> {
        return runCatching { parseDecks(readRawJson(FILE_DECKS)) }
            .getOrElse { emptyList() }
    }

    internal fun parseRules(raw: String): SaveRules {
        val obj = JSONObject(raw)
        val version = obj.optString("version", "Season 2 overhaul (2026-02-04)")
        val costsObj = obj.optJSONObject("costs") ?: JSONObject()
        val limitsObj = obj.optJSONObject("limits") ?: JSONObject()

        val ladderArr = costsObj.optJSONArray("duplicationLadder")
        val ladder = if (ladderArr != null && ladderArr.length() > 0) {
            List(ladderArr.length()) { idx -> ladderArr.optInt(idx, 0) }
        } else {
            listOf(0, 0, 40, 40)
        }

        val costs = SaveCosts(
            neutralCard = costsObj.optInt("neutralCard", 20),
            forbiddenCard = costsObj.optInt("forbiddenCard", 20),
            monsterCommon = costsObj.optInt("monsterCommon", 20),
            monsterRare = costsObj.optInt("monsterRare", 50),
            monsterLegendary = costsObj.optInt("monsterLegendary", 80),
            divineEpiphany = costsObj.optInt("divineEpiphany", 20),
            equipmentRefinement = costsObj.optInt("equipmentRefinement", 10),
            startingCardRemoved = costsObj.optInt("startingCardRemoved", 20),
            duplicationLadder = ladder
        )

        val limits = SaveLimits(
            maxRemovals = limitsObj.optInt("maxRemovals", 5).coerceAtLeast(0),
            maxDuplicates = limitsObj.optInt("maxDuplicates", 4).coerceAtLeast(0)
        )

        return SaveRules(version = version, costs = costs, limits = limits)
    }

    internal fun parseEncounters(raw: String): List<Encounter> {
        val arr = JSONArray(raw)
        val list = mutableListOf<Encounter>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id", "enc_$i")
            val title = obj.optString("title", "").trim()
            if (title.isEmpty()) continue
            val region = obj.optString("region", "Unknown")

            val optionsArr = obj.optJSONArray("options") ?: JSONArray()
            val options = mutableListOf<EncounterOption>()
            for (j in 0 until optionsArr.length()) {
                val optObj = optionsArr.optJSONObject(j) ?: continue
                val choice = optObj.optString("choice", "").trim()
                val condition = optObj.optStringOrNull("condition")
                val conditionIconId = optObj.optStringOrNull("conditionIconId")
                val outcome = optObj.optString("outcome", "").trim()
                val tagsArr = optObj.optJSONArray("tags") ?: JSONArray()
                val tags = mutableListOf<String>()
                for (t in 0 until tagsArr.length()) {
                    val tag = tagsArr.optString(t, "").trim()
                    if (tag.isNotEmpty()) tags.add(tag)
                }
                options.add(
                    EncounterOption(
                        choice = choice,
                        condition = condition,
                        conditionIconId = conditionIconId,
                        outcome = outcome,
                        tags = tags
                    )
                )
            }
            list.add(Encounter(id = id, title = title, region = region, options = options))
        }
        return list
    }

    internal fun parseDecks(raw: String): List<DeckNote> {
        val arr = JSONArray(raw)
        val list = mutableListOf<DeckNote>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val combatant = obj.optString("combatant", "").trim()
            if (combatant.isEmpty()) continue
            val iconId = obj.optStringOrNull("iconId")
            val copyPriority = parseNamedItemArray(obj.optJSONArray("copyPriority"))
            val removePriority = parseNamedItemArray(obj.optJSONArray("removePriority"))
            val epiphanyTargets = parseStringArray(obj.optJSONArray("epiphanyTargets"))
            val equipmentTargets = parseNamedItemArray(obj.optJSONArray("equipmentTargets"))
            val notes = obj.optString("notes", "")

            list.add(
                DeckNote(
                    combatant = combatant,
                    iconId = iconId,
                    copyPriority = copyPriority,
                    removePriority = removePriority,
                    epiphanyTargets = epiphanyTargets,
                    equipmentTargets = equipmentTargets,
                    notes = notes
                )
            )
        }
        return list
    }

    private fun parseNamedItemArray(arr: JSONArray?): List<NamedItem> {
        if (arr == null) return emptyList()
        val result = mutableListOf<NamedItem>()
        for (i in 0 until arr.length()) {
            when (val elem = arr.opt(i)) {
                is JSONObject -> {
                    val name = elem.optString("name", "").trim()
                    val iconId = elem.optStringOrNull("iconId")
                    if (name.isNotEmpty()) result.add(NamedItem(name = name, iconId = iconId))
                }
                is String -> {
                    val trimmed = elem.trim()
                    if (trimmed.isNotEmpty()) result.add(NamedItem(name = trimmed, iconId = null))
                }
            }
        }
        return result
    }

    private fun parseStringArray(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val result = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val s = arr.optString(i, "").trim()
            if (s.isNotEmpty()) result.add(s)
        }
        return result
    }

    private fun JSONObject.optStringOrNull(key: String): String? {
        if (!has(key) || isNull(key)) return null
        val v = optString(key, "").trim()
        return if (v.isEmpty() || v.equals("null", ignoreCase = true)) null else v
    }
}
