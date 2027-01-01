package dev.forge.fitness.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class QuoteKind(val label: String) { SCRIPTURE("Scripture"), CHRISTIAN("Christian figures"), INSPIRATIONAL("Inspirational figures"), SPORTS("Sports figures") }

/** One entry of `assets/forge_quotes.json`. The text and attribution are shown exactly as written there. */
@Serializable
data class Quote(
    val id: String, val quote: String, val attribution: String, val source: String,
    @SerialName("source_url") val sourceUrl: String,
    val category: String, val theme: String,
    /** The older wording behind a modern adaptation. */
    @SerialName("original_quote") val original: String? = null,
) {
    val kind get() = when (category) {
        "old_testament", "new_testament" -> QuoteKind.SCRIPTURE
        "christian_figure" -> QuoteKind.CHRISTIAN
        "sports_figure" -> QuoteKind.SPORTS
        else -> QuoteKind.INSPIRATIONAL
    }
}

object Quotes {
    private val json = Json { ignoreUnknownKeys = true }
    fun parse(text: String): List<Quote> = json.decodeFromString(text)

    /**
     * The next quote to show: the first one never shown, in file order, or else the one shown longest ago.
     * So nothing repeats until every quote has been shown. [shown] is the quote ids from oldest to newest.
     */
    fun next(all: List<Quote>, shown: List<String>): Quote {
        val last = shown.withIndex().associate { (i, id) -> id to i }
        return all.minBy { last[it.id] ?: -1 }
    }
}
