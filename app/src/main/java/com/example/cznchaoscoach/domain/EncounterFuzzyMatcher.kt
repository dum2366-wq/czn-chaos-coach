package com.example.cznchaoscoach.domain

import com.example.cznchaoscoach.data.Encounter
import com.example.cznchaoscoach.data.EncounterMatch
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Offline fuzzy matcher combining normalized token overlap and Levenshtein similarity.
 */
class EncounterFuzzyMatcher {

    /**
     * Normalizes text for matching: lowercase, remove punctuation/OCR symbols, collapse spaces.
     */
    fun normalize(raw: String): String {
        return raw
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    /**
     * Matches an OCR text snippet or manual query against [encounters].
     * Returns up to [maxResults] matches with score >= [minThreshold], sorted descending by score.
     */
    fun match(
        query: String,
        encounters: List<Encounter>,
        maxResults: Int = 3,
        minThreshold: Double = 0.35
    ): List<EncounterMatch> {
        val normQuery = normalize(query)
        if (normQuery.length < 2 || encounters.isEmpty()) return emptyList()

        val queryTokens = tokenize(normQuery)
        val queryLines = query.lines()
            .map { normalize(it) }
            .filter { it.length >= 2 }

        return encounters.mapNotNull { encounter ->
            val score = computeScore(normQuery, queryTokens, queryLines, encounter)
            if (score >= minThreshold) EncounterMatch(encounter, score.coerceIn(0.0, 1.0)) else null
        }
            .sortedByDescending { it.score }
            .take(maxResults)
    }

    private fun computeScore(
        normQuery: String,
        queryTokens: Set<String>,
        queryLines: List<String>,
        encounter: Encounter
    ): Double {
        val normTitle = normalize(encounter.title)
        if (normTitle.isEmpty()) return 0.0

        // Exact title match
        if (normQuery == normTitle) return 1.0

        // Direct substring containment boost (handles full OCR screen text or partial query)
        val titleInQuery = normQuery.contains(normTitle)
        val queryInTitle = normTitle.contains(normQuery)
        val substringBoost = when {
            titleInQuery -> 0.96
            queryInTitle && normQuery.length >= 4 -> 0.72 + (normQuery.length.toDouble() / normTitle.length) * 0.23
            else -> 0.0
        }

        // Token overlap against title
        val titleTokens = tokenize(normTitle)
        val tokenOverlapTitle = tokenOverlapScore(queryTokens, titleTokens)

        // Token overlap against title + option choices (helpful when OCR grabs choices too)
        val corpusText = buildString {
            append(encounter.title)
            for (opt in encounter.options) {
                append(' ')
                append(opt.choice)
            }
        }
        val corpusTokens = tokenize(normalize(corpusText))
        val tokenOverlapCorpus = tokenOverlapScore(queryTokens, corpusTokens)

        // Best Levenshtein similarity across full query and individual OCR lines
        val levFull = levenshteinSimilarity(normQuery, normTitle)
        val levBestLine = queryLines.maxOfOrNull { levenshteinSimilarity(it, normTitle) } ?: 0.0
        val levBestWindow = slidingWindowLevenshtein(queryTokens, normTitle)
        val levTitle = max(levFull, max(levBestLine, levBestWindow))

        // Partial word fuzzy match (for short manual queries matching one word of the title)
        val bestSingleWordScore = if (queryTokens.size <= 2) {
            queryTokens.maxOfOrNull { qTok ->
                titleTokens.maxOfOrNull { tTok ->
                    when {
                        tTok.startsWith(qTok) && qTok.length >= 3 -> 0.85
                        else -> levenshteinSimilarity(qTok, tTok)
                    }
                } ?: 0.0
            } ?: 0.0
        } else {
            0.0
        }

        val combined = 0.50 * levTitle + 0.35 * tokenOverlapTitle + 0.15 * tokenOverlapCorpus
        val finalScore = max(
            substringBoost,
            max(combined, if (queryTokens.size == 1 && bestSingleWordScore >= 0.72) bestSingleWordScore * 0.88 else 0.0)
        )
        return finalScore
    }

    private fun tokenize(normalized: String): Set<String> {
        return normalized.split(" ")
            .filter { it.length >= 2 }
            .toSet()
    }

    private fun tokenOverlapScore(queryTokens: Set<String>, targetTokens: Set<String>): Double {
        if (queryTokens.isEmpty() || targetTokens.isEmpty()) return 0.0
        var matchedWeight = 0.0
        for (target in targetTokens) {
            if (target in queryTokens) {
                matchedWeight += 1.0
            } else {
                // Allow 1-2 char OCR typo on individual token
                val best = queryTokens.maxOfOrNull { levenshteinSimilarity(it, target) } ?: 0.0
                if (best >= 0.75) {
                    matchedWeight += best
                }
            }
        }
        return (matchedWeight / targetTokens.size.toDouble()).coerceIn(0.0, 1.0)
    }

    private fun slidingWindowLevenshtein(queryTokens: Set<String>, normTitle: String): Double {
        if (queryTokens.isEmpty()) return 0.0
        val titleWordCount = normTitle.split(" ").size
        if (queryTokens.size <= titleWordCount) return 0.0

        val qList = queryTokens.toList()
        var best = 0.0
        for (i in 0..(qList.size - titleWordCount)) {
            val window = qList.subList(i, i + titleWordCount).joinToString(" ")
            val sim = levenshteinSimilarity(window, normTitle)
            if (sim > best) best = sim
        }
        return best
    }

    fun levenshteinSimilarity(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val maxLen = max(a.length, b.length)
        val dist = levenshteinDistance(a, b)
        return (1.0 - dist.toDouble() / maxLen.toDouble()).coerceIn(0.0, 1.0)
    }

    fun levenshteinDistance(a: String, b: String): Int {
        val m = a.length
        val n = b.length
        if (m == 0) return n
        if (n == 0) return m

        var prev = IntArray(n + 1) { it }
        var curr = IntArray(n + 1)

        for (i in 1..m) {
            curr[0] = i
            val ca = a[i - 1]
            for (j in 1..n) {
                val cost = if (ca == b[j - 1]) 0 else 1
                curr[j] = min(
                    min(curr[j - 1] + 1, prev[j] + 1),
                    prev[j - 1] + cost
                )
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[n]
    }
}
