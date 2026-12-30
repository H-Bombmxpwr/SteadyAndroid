package com.hunter.steady.domain

/** Port of Shared/WorkoutText.swift: what a workout's own words say about how long it is. */
object WorkoutText {
    /** Minutes of each in one round, and all the rounds together when the text says. */
    data class RunWalk(val run: Double, val walk: Double, val total: Double?) { val runShare get() = run / (run + walk) }

    /** The length in minutes, from its steps or a stated total. Null when the words don't settle it: half a set of steps is no answer. */
    fun minutes(text: String): Int? = (steps(text) ?: runWalk(text)?.total ?: statedTotal(text))?.roundToIntSwift()?.takeIf { it in 5..24 * 60 }

    // A number with a unit: "3 min", "90s", "1m30", "1:30", "2h". Not "400mtr" or "5 miles".
    private const val TIME = "(?:\\d{1,2}:\\d{2}|\\d+[mh]\\d{1,2}(?:s|m)?(?![\\da-z])|\\d+(?:\\.\\d+)?\\s*(?:hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s|['’\"”])(?![a-z])(?:\\s*\\d{1,2}\\s*(?:minutes?|mins?|m|seconds?|secs?|s|[\"”])(?![a-z]))?)"

    private val clock = Regex("\\s*(\\d{1,2}):(\\d{2})\\s*")
    private val parts = Regex("(\\d+(?:\\.\\d+)?)\\s*([a-z'’\"”]*)")

    /** Minutes in one such token. */
    fun duration(token: String): Double? {
        val t = token.lowercase()
        clock.matchEntire(t)?.let { return it.groupValues[1].toDouble() + it.groupValues[2].toDouble() / 60 }
        var total = 0.0; var last: Char? = null
        for (m in parts.findAll(t)) {
            val value = m.groupValues[1].toDoubleOrNull() ?: return null
            val unit = m.groupValues[2].firstOrNull()
            total += when (unit) {
                'h' -> value * 60
                'm', '\'', '’' -> value
                's', '"', '”' -> value / 60
                // "1m30": the next unit down.
                null -> when (last) { 'h' -> value; 'm' -> value / 60; else -> return null }
                else -> return null
            }
            last = unit
        }
        return total.takeIf { it > 0 }
    }

    private val cache = java.util.concurrent.ConcurrentHashMap<String, Regex>()
    private fun first(pattern: String, text: String): List<String>? =
        cache.getOrPut(pattern) { Regex(pattern, RegexOption.IGNORE_CASE) }.find(text)?.groupValues

    /**
     * Steps written the way Intervals.icu and most coaches write them: a line each, starting with a dash, under "6x" when
     * they repeat. Null when one of them has no time on it.
     */
    private fun steps(text: String): Double? {
        var total = 0.0; var repeats = 1.0; var counted = 0
        for (line in text.split("\n").map { it.trim() }) {
            if (line.firstOrNull()?.let { it in "-•*–" } != true) {
                // A heading, or a gap, ends the set before it.
                repeats = (first("(?:^|\\s)(\\d{1,2})\\s*x\\s*:?\\s*$", line) ?: first("^(\\d{1,2})\\s*x(?![a-z\\d])", line))?.get(1)?.toDoubleOrNull() ?: 1.0
                continue
            }
            val step = line.drop(1).trim()
            // "3x10 squats" isn't a time, and "100m" is a distance.
            if (first("\\d\\s*x\\s*\\d", step) != null) return null
            val found = first(TIME, step)?.get(0) ?: return null
            val minutes = duration(found) ?: return null
            if (minutes >= 100 && first("^\\d{3,}m$", found.trim()) != null) return null
            total += minutes * repeats; counted += 1
        }
        return total.takeIf { counted > 0 }
    }

    private fun statedTotal(text: String): Double? =
        (first("\\b(?:for|total(?:\\s+of|\\s+time)?\\s*:?)\\s+($TIME)", text) ?: first("($TIME)\\s+(?:in\\s+)?total\\b", text))?.let { duration(it[1]) }

    /** "3 min run / 1.5 min walk for 30 min", "Run 3:00, walk 1:30 x 7". */
    fun runWalk(text: String): RunWalk? {
        // Asked for every session on screen, and almost none of them are.
        if (!text.contains("walk", ignoreCase = true)) return null
        val word = first("\\b(?:run|jog|walk)", text) ?: return null
        val filler = "\\s*(?:of\\s+|x\\s+)?(?:easy\\s+|brisk\\s+|slow\\s+|fast\\s+)?"
        fun timed(names: String, numberFirst: Boolean): Double? =
            (if (numberFirst) first("($TIME)$filler(?:$names)", text) else first("(?:$names)\\w*\\s*(?:for\\s+)?:?\\s*($TIME)", text))?.let { duration(it[1]) }
        val firstNumber = text.indexOfFirst { it.isDigit() }.let { if (it < 0) text.length else it }
        val numberFirst = firstNumber < text.indexOf(word[0], ignoreCase = true)
        for (way in listOf(numberFirst, !numberFirst)) {
            val run = timed("run|jog", way) ?: continue
            val walk = timed("walk", way) ?: continue
            if (run <= 0 || walk <= 0 || run > 60 || walk > 60) continue
            val rounds = (first("(?:x|×)\\s*(\\d{1,2})\\b(?!\\s*(?:min|m\\b|:))", text) ?: first("\\b(\\d{1,2})\\s*(?:x|×|times|rounds|sets)(?![a-z])", text))
                ?.get(1)?.toDoubleOrNull()
            // "Walk for 90 s" is a step. A total holds at least a round.
            val stated = statedTotal(text)?.takeIf { it > run + walk }
            return RunWalk(run, walk, stated ?: rounds?.let { it * (run + walk) })
        }
        return null
    }
}
