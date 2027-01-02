@file:Suppress("StringShouldBeRawString")

package io.github.leonardroepcke.cards

import io.github.leonardroepcke.cards.core.AddEvent
import io.github.leonardroepcke.cards.core.Card
import io.github.leonardroepcke.cards.core.Config
import io.github.leonardroepcke.cards.core.Draft
import io.github.leonardroepcke.cards.core.Entry
import io.github.leonardroepcke.cards.core.Held
import io.github.leonardroepcke.cards.core.Part
import io.github.leonardroepcke.cards.core.Review
import io.github.leonardroepcke.cards.core.ReviewEvent
import io.github.leonardroepcke.cards.core.Run
import io.github.leonardroepcke.cards.core.Similar
import io.github.leonardroepcke.cards.core.Span
import io.github.leonardroepcke.cards.core.Stage
import io.github.leonardroepcke.cards.core.draftFrom
import io.github.leonardroepcke.cards.core.freeId
import io.github.leonardroepcke.cards.core.gradedEntry
import io.github.leonardroepcke.cards.core.insertCard
import io.github.leonardroepcke.cards.core.newEntry
import io.github.leonardroepcke.cards.core.nextReminder
import io.github.leonardroepcke.cards.core.parseBlocks
import io.github.leonardroepcke.cards.core.parseConfig
import io.github.leonardroepcke.cards.core.partsOf
import io.github.leonardroepcke.cards.core.planDay
import io.github.leonardroepcke.cards.core.promptFor
import io.github.leonardroepcke.cards.core.repositoryName
import io.github.leonardroepcke.cards.core.slug
import io.github.leonardroepcke.cards.core.spansOf
import io.github.leonardroepcke.cards.core.splitSkills
import io.github.leonardroepcke.cards.core.statsOf
import io.github.leonardroepcke.cards.core.writeCard
import io.github.leonardroepcke.cards.data.Work
import io.github.leonardroepcke.cards.data.parseCopy
import io.github.leonardroepcke.cards.data.parseWork
import io.github.leonardroepcke.cards.data.printCopy
import io.github.leonardroepcke.cards.data.printWork
import io.github.leonardroepcke.cards.sync.Attempt
import io.github.leonardroepcke.cards.sync.Blob
import io.github.leonardroepcke.cards.sync.RemoteCopy
import io.github.leonardroepcke.cards.sync.blobSha
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

class CardsTest {
    private val today = LocalDate.of(2027, 3, 1)
    private val cards = (1..12).map { Card("tea/c$it", "tea", "Card $it", "### Card $it\n`id: c$it`\nbody") }
    private val config = parseConfig("""{"subjects": {"tea": {"new_per_day": 2, "max_reviews": 3}}}""")

    private fun due(days: Long) = Entry(1, today.plusDays(days).toString(), "2027-01-01")

    private fun definition(title: String, extra: String = "") =
        Card("sea/x", "sea", title, "### $title\n`id: x` · Quelle: Notizen\n" +
            "**Definition:** Ein Meeresufer ist die Grenze zwischen Land und Wasser.$extra")

    @Test
    fun finishingTodaysReviewsNeverUnlocksMoreReviews() {
        val before = cards.take(8).associate { it.key to due(0) }
        val day = planDay(cards, before, config, today, Held())
        assertEquals(3 to 5, day.reviews to day.postponed)
        val after = before + day.cards.take(3).associate { it.key to gradedEntry(before.getValue(it.key), 2, "", today) }
        assertEquals(0, planDay(cards, after, config, today, day.held).reviews)
    }

    @Test
    fun newCardsUnlockedByOverdueReviewsAreOnlyOffered() {
        val before = mapOf("tea/c1" to due(-2))
        val morning = planDay(cards, before, config, today, Held())
        assertEquals(1 to 0, morning.reviews to morning.fresh)
        val after = mapOf("tea/c1" to gradedEntry(before.getValue("tea/c1"), 2, "", today))
        val evening = planDay(cards, after, config, today, morning.held)
        assertEquals(emptyList<Card>() to 2, evening.cards to evening.offered.size)
        assertEquals(2, planDay(cards, after, config, today.plusDays(1), evening.held).fresh)
    }

    @Test
    fun statsLeavePausedSubjectsOutOfTheWeek() {
        val entries = mapOf("tea/c1" to due(1), "tea/c2" to due(1))
        assertEquals(listOf(2, 0), statsOf(cards, entries, config, today).week.take(2))
        val paused = parseConfig("""{"subjects": {"tea": {"paused": true}}}""")
        assertEquals(0, statsOf(cards, entries, paused, today).week.sum())
    }

    @Test
    fun anEmptyFocusIsNoFocus() {
        assertEquals(Config(), parseConfig("""{"focus": {}}"""))
        assertEquals(Config(), parseConfig("""{"focus": null}"""))
    }

    @Test
    fun aDefinitionIsIntroducedThenAskedInBothDirections() {
        val card = definition("Meeresufer (sea shore)", "\n**Beispiel:** Strand\n**Verwandt:** Küste")
        val first = promptFor(card, 0)
        assertTrue(first.introduce)
        assertEquals("Meeresufer (sea shore)", first.question)
        val second = promptFor(card, 1)
        assertEquals("Ein ___ ist die Grenze zwischen Land und Wasser.", second.question)
        assertFalse(second.introduce)
        assertEquals("Nenne ein Beispiel.", promptFor(card, 2).lead)
        assertEquals("Küste", second.links)
        assertFalse("Verwandt" in second.answer)
    }

    @Test
    fun aChatCardAsksItsOwnQuestionWithoutTheKeyIdea() {
        val card = Card("chat/x", "chat", "Tides", "### Tides\n`id: x`\n**Key idea:** The moon pulls.\n**Ask:** Why are there tides?")
        val prompt = promptFor(card, 0)
        assertEquals(listOf("Tides", "Why are there tides?", "**Key idea:** The moon pulls."), listOf(prompt.lead, prompt.question, prompt.answer))
        assertFalse(prompt.introduce)
    }

    @Test
    fun commandCardsRotateTheirSubSkills() {
        val skills = "`-a, -b` both, reading (left, right), `x|y`"
        assertEquals(listOf("`-a, -b` both", "reading (left, right)", "`x|y`"), splitSkills(skills))
        val card = Card("sh/x", "sh", "brew", "### brew\n`id: x`\n**Sub-skills:** $skills\n**Related:** pour")
        assertTrue(promptFor(card, 4).open)
        assertTrue(promptFor(card, 4).lead.endsWith("reading (left, right)"))
    }

    @Test
    fun aCardWithoutBodyStillHasAPrompt() {
        val prompt = promptFor(Card("a/x", "a", "Moss", "### Moss\n`id: x`"), 0)
        assertEquals("Moss" to "", prompt.question to prompt.answer)
        assertFalse(prompt.introduce)
    }

    @Test
    fun textStylesAreRead() {
        assertEquals(listOf(Span("a "), Span("b ", bold = true), Span("**", bold = true, code = true)), spansOf("a **b `**`**"))
        assertEquals(listOf(Span("2 * 3 * 4")), spansOf("2 * 3 * 4"))
        assertEquals(listOf(Span("one", italic = true), Span(" ∀x ∈ ℕ")), spansOf("*one* ∀x ∈ ℕ"))
        assertEquals(listOf(Span("open **bold")), spansOf("open **bold"))
    }

    @Test
    fun blocksAreRead() {
        val parts = partsOf("Text\n- one\n  2. two\n```\nif x:\n    y\n```\n| a | `b|c` |\n|---|---|\n| 1 | 2 |")
        assertEquals(listOf("", "•", "2."), parts.filterIsInstance<Part.Line>().map(Part.Line::marker))
        assertEquals("if x:\n    y", parts.filterIsInstance<Part.Code>().single().text)
        assertEquals(listOf(2, 2), parts.filterIsInstance<Part.Table>().single().rows.map { it.size })
        assertEquals(1, partsOf("```\nnever closed").size)
    }

    @Test
    fun idsArePlainAndUnique() {
        assertEquals("aequivalenz-groesse", slug("Äquivalenz & Größe (size)"))
        assertEquals("creme-brulee", slug("Crème brûlée?"))
        assertEquals("card", slug("∀∃"))
        assertTrue(slug("a very long question about something that never seems to end at all").length <= 40)
        assertEquals("tea-3", freeId("tea", setOf("tea", "tea-2")))
    }

    @Test
    fun aNewCardIsWrittenInTheFormatOfItsSubjectAndReadBack() {
        val math = definition("Meeresufer")
        val written = writeCard("Welle", "Eine Bewegung\n### kein Titel\n---", "welle", listOf(math), listOf(math))
        assertEquals("**Verwandt:** Meeresufer", written.lines().last())
        assertTrue("`id: welle` · Quelle: Notizen\n**Definition:** Eine Bewegung" in written)
        assertEquals(written, parseBlocks("sea", insertCard("sea", "# Sea\n", written)).single().card.text)
        assertTrue("**Ask:** Why tides?" in writeCard("Why\ntides?", "Moon", "x", emptyList(), emptyList()))
    }

    @Test
    fun aNewCardLandsBehindItsClosestNeighbour() {
        val file = "# Sea\n\n## Water\n\n### Tides\n`id: tides`\nmoon gravity ocean\n\n---\n\n## Birds\n\n### Gull\n`id: gull`\nwhite bird feathers\n"
        val inserted = insertCard("sea", file, "### Spring tide\n`id: spring-tide`\nmoon and sun gravity on the ocean")
        assertEquals(listOf("tides", "spring-tide", "gull"), parseBlocks("sea", inserted).map { it.card.id })
        assertEquals(file, inserted.replace("### Spring tide\n`id: spring-tide`\nmoon and sun gravity on the ocean\n\n", ""))
        assertEquals("gull", parseBlocks("sea", insertCard("sea", file, "### Zebra\n`id: zebra`\nstripes")).map { it.card.id }[1])
    }

    @Test
    fun similarCardsNeedSharedWords() {
        val gull = Card("birds/gull", "birds", "Gull", "### Gull\n`id: gull`\nwhite bird with feathers near harbours")
        val index = Similar(cards + gull)
        assertEquals(gull, index.to("Which bird has white feathers?").first())
        assertTrue(index.to("quantum physics").isEmpty())
        assertTrue(index.to("").isEmpty())
    }

    @Test
    fun storedStateIsReadBack() {
        val events = listOf(
            AddEvent("1", "a/b", "### b\n`id: b`", "b", ""),
            ReviewEvent("2", "a/b", "2027-03-01", 1, "t", listOf("n"), Review("2027-03-01", 0, null, 3)),
            ReviewEvent("3", "a/b", "2027-03-01", 1, "t"),
        )
        val work = Work(events, Attempt("sha", setOf("1"), mapOf("a/b" to "a/b-2")), Held("2027-03-01", setOf("a")))
        assertEquals(work, parseWork(printWork(work)))
        assertEquals(Work(), parseWork(printWork(Work())))
        val copy = RemoteCopy("h", mapOf("progress.json" to Blob("s", "{\"cards\": {\"ä\": 1}}")))
        assertEquals(copy, parseCopy(printCopy(copy)))
    }

    @Test
    fun aSessionSkipsCardsDoneElsewhereAndCanGoBack() {
        val run = Run(listOf("a", "b", "c")).graded(0) { it == "b" }
        assertEquals("c", run.key)
        val again = run.back()
        assertEquals("a" to Stage.ANSWER, again.key to again.stage)
        val end = again.graded(2) { it == "a" || it == "b" }.graded(1) { true }
        assertTrue(end.finished)
        assertEquals(listOf("c"), end.shaky)
        assertNull(Run(listOf("a")).previous())
    }

    @Test
    fun theReminderComesAtTheNextChosenTime() {
        val now = ZonedDateTime.parse("2027-03-27T18:00+01:00[Europe/Berlin]")
        assertEquals("2027-03-28T18:00+02:00[Europe/Berlin]", nextReminder(now, LocalTime.of(18, 0)).toString())
        assertEquals("2027-03-27T18:01+01:00[Europe/Berlin]", nextReminder(now, LocalTime.of(18, 1)).toString())
    }

    @Test
    fun repositoryNamesAreReadFromLinks() {
        listOf("me/cards", " https://github.com/me/cards/ ", "git@github.com:me/cards.git").forEach { assertEquals("me/cards", repositoryName(it)) }
        listOf("cards", "me/cards/../x", "me/ca rds", "").forEach { assertNull(repositoryName(it)) }
    }

    @Test
    fun sharedTextIsSplitIntoBothSides() {
        assertEquals(Draft("Tides", "The moon pulls."), draftFrom(null, "Tides\nThe moon pulls.\n"))
        assertEquals(Draft("Title", "Text"), draftFrom("Title", "Text"))
        assertEquals("", draftFrom(null, "long ".repeat(30)).front)
    }

    @Test
    fun blobNamesMatchGit() {
        assertEquals("ce013625030ba8dba906f756967f9e9ca394464a", blobSha("hello\n"))
        assertNull(newEntry(today).reviewOn(today.toString()))
    }
}
