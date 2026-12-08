package com.tinydictation.core

import java.util.Collections

private const val UNRANKED_FREQUENCY = 99999
private const val DEFAULT_CAPACITY = 65536
private const val MIN_CORRECTION_LENGTH = 2
private const val MIN_SPLIT_LENGTH = 3
private const val LENGTH_SLACK = 2
private const val MAX_SPLIT_SCORE = 50000
private const val MAX_CORRECTION_DISTANCE = 2.0f
private const val ADJACENT_KEY_COST = 0.5f
private const val INSERT_DELETE_COST = 1.0f

private val QWERTY_NEIGHBORS: Map<Char, Set<Char>> = mapOf(
    'q' to setOf('w', 'a'),
    'w' to setOf('q', 'e', 'a', 's'),
    'e' to setOf('w', 'r', 's', 'd'),
    'r' to setOf('e', 't', 'd', 'f'),
    't' to setOf('r', 'y', 'f', 'g'),
    'y' to setOf('t', 'u', 'g', 'h'),
    'u' to setOf('y', 'i', 'h', 'j'),
    'i' to setOf('u', 'o', 'j', 'k'),
    'o' to setOf('i', 'p', 'k', 'l'),
    'p' to setOf('o', 'l'),
    'a' to setOf('q', 'w', 's', 'z'),
    's' to setOf('a', 'w', 'e', 'd', 'z', 'x'),
    'd' to setOf('s', 'e', 'r', 'f', 'x', 'c'),
    'f' to setOf('d', 'r', 't', 'g', 'c', 'v'),
    'g' to setOf('f', 't', 'y', 'h', 'v', 'b'),
    'h' to setOf('g', 'y', 'u', 'j', 'b', 'n'),
    'j' to setOf('h', 'u', 'i', 'k', 'n', 'm'),
    'k' to setOf('j', 'i', 'o', 'l', 'm'),
    'l' to setOf('k', 'o', 'p'),
    'z' to setOf('a', 's', 'x'),
    'x' to setOf('z', 's', 'd', 'c'),
    'c' to setOf('x', 'd', 'f', 'v'),
    'v' to setOf('c', 'f', 'g', 'b'),
    'b' to setOf('v', 'g', 'h', 'n'),
    'n' to setOf('b', 'h', 'j', 'm'),
    'm' to setOf('n', 'j', 'k'),
    'ä' to setOf('a', 's', 'q', 'w'),
    'ö' to setOf('o', 'i', 'p', 'k', 'l'),
    'ü' to setOf('u', 'y', 'i', 'h', 'j'),
    'ß' to setOf('s', 'a', 'd')
)

internal fun areAdjacentKeys(first: Char, second: Char): Boolean {
    val neighbors = QWERTY_NEIGHBORS[first] ?: return false
    return second in neighbors
}

fun weightedLevenshtein(a: String, b: String): Float {
    var previous = FloatArray(b.length + 1) { it.toFloat() }
    var current = FloatArray(b.length + 1)

    for (i in 1..a.length) {
        current[0] = i.toFloat()
        for (j in 1..b.length) {
            val substitution = previous[j - 1] + substitutionCost(a[i - 1], b[j - 1])
            val deletion = previous[j] + INSERT_DELETE_COST
            val insertion = current[j - 1] + INSERT_DELETE_COST
            current[j] = minOf(deletion, insertion, substitution)
        }
        val recycled = previous
        previous = current
        current = recycled
    }

    return previous[b.length]
}

private fun substitutionCost(first: Char, second: Char): Float = when {
    first == second -> 0f
    areAdjacentKeys(first, second) -> ADJACENT_KEY_COST
    else -> INSERT_DELETE_COST
}

class SpellcheckIndex private constructor(
    private val words: Set<String>,
    private val frequencies: Map<String, Int>,
    private val sortedWords: List<String>,
    private val wordsByFirstCharacter: Map<Char, List<String>>
) {

    val size: Int get() = words.size

    fun isKnownWord(word: String): Boolean = words.contains(word.lowercase())

    fun frequency(word: String): Int = frequencies[word.lowercase()] ?: UNRANKED_FREQUENCY

    fun prefixCompletions(prefix: String, limit: Int): List<String> {
        if (prefix.isEmpty() || limit <= 0) return emptyList()
        val lower = prefix.lowercase()
        val matches = ArrayList<String>()
        var index = lowerBound(lower)
        while (index < sortedWords.size && sortedWords[index].startsWith(lower)) {
            matches.add(sortedWords[index])
            index++
        }
        return matches.sortedWith(completionOrder).take(limit)
    }

    fun spellCorrections(word: String, limit: Int): List<String> {
        val lower = word.lowercase()
        if (lower.length < MIN_CORRECTION_LENGTH || limit <= 0) return emptyList()

        val minimumLength = (lower.length - LENGTH_SLACK).coerceAtLeast(1)
        val maximumLength = lower.length + LENGTH_SLACK
        val firstCharacter = lower[0]
        val buckets = mutableSetOf(firstCharacter)
        QWERTY_NEIGHBORS[firstCharacter]?.let(buckets::addAll)

        val scored = ArrayList<ScoredCandidate>()
        for (bucket in buckets) {
            val candidates = wordsByFirstCharacter[bucket] ?: continue
            for (candidate in candidates) {
                if (candidate.length < minimumLength || candidate.length > maximumLength) continue
                val distance = weightedLevenshtein(lower, candidate)
                if (distance > 0f && distance <= MAX_CORRECTION_DISTANCE) {
                    scored.add(ScoredCandidate(candidate, distance, frequencies[candidate] ?: UNRANKED_FREQUENCY))
                }
            }
        }

        return scored.sortedWith(correctionOrder).take(limit).map { it.word }
    }

    fun tryWordSplit(word: String): String? {
        val lower = word.lowercase()
        if (lower.length < MIN_SPLIT_LENGTH) return null

        var bestSplit: String? = null
        var bestScore = Int.MAX_VALUE
        for (index in 1..lower.length - 2) {
            val left = lower.substring(0, index)
            val right = lower.substring(index)
            if (!isKnownWord(left) || !isKnownWord(right)) continue
            val score = frequency(left) + frequency(right)
            if (score < bestScore) {
                bestScore = score
                bestSplit = "$left $right"
            }
        }

        return bestSplit?.takeIf { bestScore < MAX_SPLIT_SCORE }
    }

    private fun lowerBound(prefix: String): Int {
        var low = 0
        var high = sortedWords.size
        while (low < high) {
            val middle = (low + high) / 2
            if (sortedWords[middle] < prefix) low = middle + 1 else high = middle
        }
        return low
    }

    private val completionOrder: Comparator<String> =
        compareBy<String> { frequencies[it] ?: UNRANKED_FREQUENCY }.thenBy { it }

    private val correctionOrder: Comparator<ScoredCandidate> = compareBy(
        { it.distance },
        { it.frequency },
        { it.word }
    )

    private data class ScoredCandidate(val word: String, val distance: Float, val frequency: Int)

    companion object {
        fun parse(lines: Sequence<String>): SpellcheckIndex {
            val words = LinkedHashSet<String>()
            val frequencies = HashMap<String, Int>(DEFAULT_CAPACITY)
            val buckets = HashMap<Char, MutableList<String>>()

            lines.forEach { rawLine ->
                val line = rawLine.trim()
                if (line.isEmpty()) return@forEach
                val cut = line.indexOfFirst { it.isWhitespace() }
                val word = (if (cut < 0) line else line.substring(0, cut)).lowercase()
                if (word.isEmpty()) return@forEach
                val rank = if (cut < 0) UNRANKED_FREQUENCY else parseRank(line.substring(cut + 1))
                words.add(word)
                frequencies[word] = rank
                buckets.getOrPut(word[0]) { ArrayList() }.add(word)
            }

            return SpellcheckIndex(
                words = words,
                frequencies = frequencies,
                sortedWords = Collections.unmodifiableList(ArrayList(words).apply { sort() }),
                wordsByFirstCharacter = buckets.entries.associate { it.key to it.value.toList() }
            )
        }

        private fun parseRank(text: String): Int = text.trim().toIntOrNull() ?: UNRANKED_FREQUENCY
    }
}
