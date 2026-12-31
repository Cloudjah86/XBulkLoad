package io.github.cloudjah86.xbulkload.domain

object HandleNormalizer {
    private val VALID = Regex("^[A-Za-z0-9_]{1,15}$")
    private val URL_PATTERN = Regex(
        "^(?:https?://)?(?:www\\.|mobile\\.)?(?:x|twitter)\\.com/([^/?#]+).*$",
        RegexOption.IGNORE_CASE
    )

    fun normalize(raw: String): String? {
        var value = raw.trim()
        if (value.isEmpty()) return null
        value = value.removePrefix("@").trim()
        URL_PATTERN.matchEntire(value)?.let { value = it.groupValues[1] }
        value = value.removePrefix("@").trimEnd('/')
        if (!VALID.matches(value)) return null
        return value.lowercase()
    }

    fun parseInput(input: String): Pair<List<String>, List<String>> {
        val valid = mutableListOf<String>()
        val invalid = mutableListOf<String>()
        input.split(Regex("[\\s,;]+")).filter { it.isNotBlank() }.forEach { token ->
            val normalized = normalize(token)
            if (normalized == null) {
                invalid += token
            } else if (normalized !in valid) {
                valid += normalized
            }
        }
        return valid to invalid
    }
}

data class PageEvaluation(
    val stopIncremental: Boolean,
    val hasNewForRun: Boolean
)

class IncrementalStopTracker(
    private val fullRescan: Boolean,
    knownTweetIds: Set<String>
) {
    private val knownBefore: Set<String> = knownTweetIds.toSet()
    private val seenThisRun = mutableSetOf<String>()

    fun onPage(tweetIds: Set<String>): PageEvaluation {
        val hasNewForRun = tweetIds.any { it !in seenThisRun }
        val stopIncremental =
            !fullRescan &&
                tweetIds.isNotEmpty() &&
                knownBefore.isNotEmpty() &&
                tweetIds.all { it in knownBefore }
        seenThisRun += tweetIds
        return PageEvaluation(stopIncremental = stopIncremental, hasNewForRun = hasNewForRun)
    }
}

object MediaNaming {
    fun fileName(tweetId: String, index: Int, extension: String): String =
        "${tweetId}_${index}.${extension.lowercase()}"
}
