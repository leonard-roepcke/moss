package io.github.leonardroepcke.cards.ui

import io.github.leonardroepcke.cards.core.Part
import io.github.leonardroepcke.cards.core.Prompt
import io.github.leonardroepcke.cards.core.Review
import io.github.leonardroepcke.cards.core.gradedEntry
import io.github.leonardroepcke.cards.core.maxInterval
import io.github.leonardroepcke.cards.core.newEntry
import io.github.leonardroepcke.cards.core.partsOf
import io.github.leonardroepcke.cards.core.promptFor
import io.github.leonardroepcke.cards.data.CardsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap

data class Step(
    val key: String,
    val prompt: Prompt,
    val fresh: Boolean,
    val seen: Review?,
    val lead: List<Part>,
    val question: List<Part>,
    val answer: List<Part>,
    val notes: List<String>,
    val days: List<Int>,
)

class Steps {
    private val ready = ConcurrentHashMap<String, Step>()

    fun at(state: CardsState, key: String): Step? = ready[key] ?: build(state, key)?.also { ready[key] = it }

    suspend fun prepare(state: CardsState, key: String?) {
        if (key != null) withContext(Dispatchers.Default) { at(state, key) }
    }

    fun clear() = ready.clear()

    private fun build(state: CardsState, key: String): Step? {
        val card = state.byKey[key] ?: return null
        val entry = state.entries[key]
        val today = state.today
        val prompt = promptFor(card, entry?.history?.size ?: 0)
        val cap = state.library.config.maxInterval(key, today)
        return Step(
            key = key,
            prompt = prompt,
            fresh = entry == null,
            seen = entry?.reviewOn(today.toString()),
            lead = partsOf(prompt.lead),
            question = partsOf(prompt.question),
            answer = partsOf(prompt.answer),
            notes = entry?.notes.orEmpty().takeLast(3),
            days = (0..2).map { grade ->
                val due = gradedEntry(entry ?: newEntry(today), grade, null, today, cap).due
                ChronoUnit.DAYS.between(today, LocalDate.parse(due)).toInt()
            },
        )
    }
}
