package io.github.leonardroepcke.cards

import io.github.leonardroepcke.cards.core.Card
import io.github.leonardroepcke.cards.core.Config
import io.github.leonardroepcke.cards.core.Library
import io.github.leonardroepcke.cards.core.ReviewEvent
import io.github.leonardroepcke.cards.core.SubjectPlan
import io.github.leonardroepcke.cards.core.maybeText
import io.github.leonardroepcke.cards.core.merge
import io.github.leonardroepcke.cards.core.number
import io.github.leonardroepcke.cards.core.objects
import io.github.leonardroepcke.cards.core.parseCards
import io.github.leonardroepcke.cards.core.parseConfig
import io.github.leonardroepcke.cards.core.parseProgress
import io.github.leonardroepcke.cards.core.planAll
import io.github.leonardroepcke.cards.core.printProgress
import io.github.leonardroepcke.cards.core.streak
import io.github.leonardroepcke.cards.core.text
import io.github.leonardroepcke.cards.core.texts
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class GoldenTest {
    private val scenarios = Json.parseToJsonElement(javaClass.getResource("/srs-golden.json")!!.readText()).jsonArray.map { it.jsonObject }

    private fun filesIn(row: JsonObject) = row.getValue("files").jsonObject.mapValues { it.value.jsonPrimitive.content }

    private fun configIn(row: JsonObject): Config = parseConfig(row.text("config"))

    private fun expectedPlans(row: JsonObject, name: String): List<List<Any>> = row.objects(name).map { plan ->
        if (plan.getValue("paused").jsonPrimitive.boolean) return@map listOf(plan.text("subject"))
        listOf(plan.text("subject"), plan.texts("due"), plan.number("postponed"), plan.texts("new"), plan.texts("known"))
    }

    private fun printed(plans: List<SubjectPlan>): List<List<Any>> = plans.map { plan ->
        if (plan.paused) return@map listOf(plan.subject)
        listOf(plan.subject, plan.due.map(Card::key), plan.postponed, plan.fresh.map(Card::key), plan.known.map(Card::key))
    }

    @Test
    fun cardsAreReadLikeInPython() = scenarios.forEach { row ->
        val expected = row.objects("cards").map { Card(it.text("key"), it.text("subject"), it.text("title"), it.text("text")) }
        assertEquals(expected, parseCards(filesIn(row)))
    }

    @Test
    fun progressIsWrittenLikeInPython() = scenarios.forEach { row ->
        assertEquals(row.text("progress"), printProgress(parseProgress(row.text("progress"))))
    }

    @Test
    fun plansMatchPython() = scenarios.forEach { row ->
        val today = LocalDate.parse(row.text("today"))
        val cards = parseCards(filesIn(row))
        val entries = parseProgress(row.text("progress")).cards
        assertEquals(expectedPlans(row, "plans"), printed(planAll(cards, entries, configIn(row), today)))
        assertEquals(row.number("streak"), streak(entries, today))
        val later = parseProgress(row.text("after")).cards
        assertEquals(expectedPlans(row, "plansAfter"), printed(planAll(cards, later, configIn(row), today.plusDays(2))))
        assertEquals(row.number("streakAfter"), streak(later, today.plusDays(2)))
    }

    @Test
    fun gradesMatchPython() {
        scenarios.forEach { row ->
            val start = Library(filesIn(row), parseProgress(row.text("progress")), configIn(row))
            val end = row.objects("grades").foldIndexed(start) { i, library, grade ->
                val seen = library.progress.cards[grade.text("key")]?.reviewOn(grade.text("date"))
                val notes = listOfNotNull(grade.maybeText("note"))
                val event = ReviewEvent("$i", grade.text("key"), grade.text("date"), grade.number("grade"), grade.text("task"), notes, seen)
                merge(library, listOf(event)).library
            }
            assertEquals(row.text("after"), printProgress(end.progress))
        }
        assertTrue(scenarios.sumOf { it.objects("grades").size } > 500)
    }
}
