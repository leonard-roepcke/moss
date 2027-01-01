@file:Suppress("StringShouldBeRawString")

package io.github.leonardroepcke.cards

import io.github.leonardroepcke.cards.core.AddEvent
import io.github.leonardroepcke.cards.core.Entry
import io.github.leonardroepcke.cards.core.Event
import io.github.leonardroepcke.cards.core.Review
import io.github.leonardroepcke.cards.core.ReviewEvent
import io.github.leonardroepcke.cards.core.gradedEntry
import io.github.leonardroepcke.cards.core.moved
import io.github.leonardroepcke.cards.core.newEntry
import io.github.leonardroepcke.cards.core.parseCards
import io.github.leonardroepcke.cards.core.parseProgress
import io.github.leonardroepcke.cards.core.printProgress
import io.github.leonardroepcke.cards.sync.Answer
import io.github.leonardroepcke.cards.sync.Attempt
import io.github.leonardroepcke.cards.sync.GitHub
import io.github.leonardroepcke.cards.sync.Outcome
import io.github.leonardroepcke.cards.sync.Problem
import io.github.leonardroepcke.cards.sync.RemoteCopy
import io.github.leonardroepcke.cards.sync.SyncException
import io.github.leonardroepcke.cards.sync.synchronise
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.LocalDate

private val monday = LocalDate.of(2027, 3, 1)
private val tuesday = monday.plusDays(1)

class SyncTest {
    private val teaCards = "# Tea\n\n---\n\n### Oolong\n`id: oolong`\n**Key idea:** half oxidised\n\n" +
        "### Sencha\n`id: sencha`\n**Key idea:** steamed\n"
    private val start = mapOf(
        "srs.py" to "print()",
        "config.json" to """{"subjects": {"tea": {"max_interval": 14}}}""",
        "progress.json" to "{\n  \"cards\": {}\n}\n",
        "subjects/tea/cards.md" to teaCards,
    )
    private val server = FakeGitHub(start)
    private var copy = RemoteCopy()
    private var attempt: Attempt? = null
    private var queue = listOf<Event>()

    private fun review(key: String, grade: Int, date: LocalDate = monday, seen: Review? = null) =
        ReviewEvent("$key-$grade-$date-${queue.size}", key, date.toString(), grade, "phone", seen = seen)

    private fun sync(): Outcome {
        val outcome = synchronise(GitHub(server, "me/cards"), copy, queue, attempt, tuesday) { attempt = it }
        copy = outcome.copy
        attempt = null
        queue = queue.filter { it.id !in outcome.sent }.map { it.moved(outcome.moved) }
        return outcome
    }

    private fun entries(): Map<String, Entry> = parseProgress(server.files().getValue("progress.json")).cards

    private fun gradeOnPc(key: String, grade: Int, date: LocalDate = monday) {
        val progress = parseProgress(server.files().getValue("progress.json"))
        val entry = gradedEntry(progress.cards[key] ?: newEntry(date), grade, "pc", date, 14)
        server.push(mapOf("progress.json" to printProgress(progress.copy(cards = progress.cards + (key to entry)))), "pc")
    }

    @Test
    fun reviewsArriveInOneCommitAndTheQueueIsEmpty() {
        queue = listOf(review("tea/oolong", 2), review("tea/sencha", 0))
        sync()
        assertEquals(listOf(1, 1), listOf("tea/oolong", "tea/sencha").map { entries().getValue(it).level })
        assertEquals("chore: update progress and cards 2027-03-02", server.commits.getValue(server.head).message)
        assertEquals(2, server.history().size)
        assertEquals("print()", server.files().getValue("srs.py"))
        assertTrue(queue.isEmpty())
        assertEquals(server.files() - "srs.py", copy.blobs.mapValues { it.value.text })
    }

    @Test
    fun nothingNewNeedsOneRequest() {
        sync()
        server.requests.clear()
        sync()
        assertEquals(listOf("GET /git/ref/heads/main"), server.requests)
    }

    @Test
    fun reviewsOfDifferentCardsOnBothSidesAreKept() {
        sync()
        gradeOnPc("tea/sencha", 1)
        queue = listOf(review("tea/oolong", 2))
        sync()
        assertEquals(listOf("pc", "phone"), listOf("tea/sencha", "tea/oolong").map { entries().getValue(it).history.single().task })
    }

    @Test
    fun theSameCardOnTheSameDayCountsTheLowerGradeAndNamesBoth() {
        sync()
        gradeOnPc("tea/oolong", 0)
        queue = listOf(review("tea/oolong", 2))
        sync()
        val entry = entries().getValue("tea/oolong")
        assertEquals(1, entry.level)
        assertEquals(listOf(Review("2027-03-01", 0, "pc (graded 0) + phone (graded 2)", 0)), entry.history)
    }

    @Test
    fun aCorrectedGradeReplacesItsOwnReviewOnly() {
        queue = listOf(review("tea/oolong", 0))
        sync()
        val own = entries().getValue("tea/oolong").history.single()
        queue = listOf(review("tea/oolong", 2, seen = own))
        sync()
        assertEquals(listOf(2), entries().getValue("tea/oolong").history.map(Review::grade))
    }

    @Test
    fun aCorrectionInTheQueueDoesNotCountAsConflict() {
        val first = review("tea/oolong", 0)
        queue = listOf(first, review("tea/oolong", 2, seen = Review("2027-03-01", 0, "phone", 0)))
        gradeOnPc("tea/oolong", 1)
        sync()
        assertEquals("pc (graded 1) + phone (graded 2)", entries().getValue("tea/oolong").history.single().task)
    }

    @Test
    fun anOlderPhoneReviewIsInsertedBeforeTheNewerPcReview() {
        gradeOnPc("tea/oolong", 2, tuesday)
        queue = listOf(review("tea/oolong", 2, monday))
        sync()
        val entry = entries().getValue("tea/oolong")
        assertEquals(listOf("2027-03-01" to 0, "2027-03-02" to 1), entry.history.map { it.date to it.from })
        assertEquals(2, entry.level)
        assertEquals("2027-03-04", entry.due)
        assertEquals("2027-03-01", entry.introduced)
    }

    @Test
    fun aPushThatLosesTheRaceIsMergedAgain() {
        queue = listOf(review("tea/oolong", 2))
        var races = 2
        server.before = { method, _ ->
            if (method == "PATCH" && races-- > 0) gradeOnPc("tea/sencha", races, monday.plusDays(races.toLong()))
            null
        }
        sync()
        assertEquals(setOf("tea/oolong", "tea/sencha"), entries().keys)
        assertEquals(2, entries().getValue("tea/sencha").history.size)
    }

    @Test
    fun anEndlessRaceGivesUpAndKeepsTheQueue() {
        queue = listOf(review("tea/oolong", 2))
        server.before = { method, _ -> if (method == "PATCH") Answer(409, "{}") else null }
        assertEquals(Problem.BUSY, assertThrows(SyncException::class.java) { sync() }.problem)
        assertEquals(1, queue.size)
        server.before = { _, _ -> null }
        sync()
        assertEquals(1, entries().getValue("tea/oolong").history.size)
    }

    @Test
    fun aLostAnswerDoesNotCountTheReviewTwice() {
        queue = listOf(review("tea/oolong", 2))
        server.after = { method, _ -> if (method == "PATCH") FakeGitHub.offline() }
        assertThrows(IOException::class.java) { sync() }
        server.after = { _, _ -> }
        gradeOnPc("tea/sencha", 2)
        queue = queue + review("tea/oolong", 2, tuesday)
        sync()
        val entry = entries().getValue("tea/oolong")
        assertEquals(listOf("phone", "phone"), entry.history.map(Review::task))
        assertEquals(2, entry.level)
        assertTrue(queue.isEmpty())
    }

    @Test
    fun everyPossibleConnectionLossKeepsEachReviewOnce() {
        val steps = 12
        (0 until steps).forEach { broken ->
            listOf(true, false).forEach { beforeAnswer ->
                val test = SyncTest()
                test.queue = listOf(test.review("tea/oolong", 2), AddEvent("a", "tea/matcha", "### Matcha\n`id: matcha`\nground"))
                var count = 0
                val fail = { if (count++ == broken) FakeGitHub.offline() }
                if (beforeAnswer) test.server.before = { _, _ -> fail().let { null } } else test.server.after = { _, _ -> fail() }
                repeat(2) { runCatching { test.sync() } }
                test.server.before = { _, _ -> null }
                test.server.after = { _, _ -> }
                test.sync()
                assertEquals(1, test.entries().getValue("tea/oolong").level)
                assertEquals("phone", test.entries().getValue("tea/oolong").history.single().task)
                assertEquals(1, test.server.files().getValue("subjects/tea/cards.md").split("`id: matcha`").size - 1)
                assertTrue(test.queue.isEmpty())
            }
        }
    }

    @Test
    fun aNewCardWithATakenIdMovesTogetherWithItsReviews() {
        sync()
        server.push(mapOf("subjects/tea/cards.md" to "$teaCards\n### Matcha\n`id: matcha`\nfrom the pc\n"), "pc")
        queue = listOf(AddEvent("a", "tea/matcha", "### Matcha\n`id: matcha`\nfrom the phone"), review("tea/matcha", 2))
        sync()
        val texts = parseCards(copy.library.files).associate { it.key to it.text.lines().last() }
        assertEquals(listOf("from the pc", "from the phone"), listOf(texts["tea/matcha"], texts["tea/matcha-2"]))
        assertEquals(setOf("tea/matcha-2"), entries().keys)
    }

    @Test
    fun localCardsJoinTheCatchAllSubjectWhenConnecting() {
        server.push(mapOf("subjects/chat/cards.md" to "# Chat – cards\n\n---\n"), "pc")
        queue = listOf(AddEvent("a", "general/moss", "### Moss\n`id: moss`\nplant"), review("general/moss", 1))
        sync()
        assertEquals("# Chat – cards\n\n---\n\n### Moss\n`id: moss`\nplant\n", server.files().getValue("subjects/chat/cards.md"))
        assertEquals(setOf("chat/moss"), entries().keys)
    }

    @Test
    fun aCardMovedToAnotherSubjectKeepsItsReview() {
        sync()
        server.push(mapOf("subjects/tea/cards.md" to "# Tea\n", "subjects/drinks/cards.md" to teaCards), "pc")
        queue = listOf(review("tea/oolong", 2))
        sync()
        assertEquals(setOf("drinks/oolong"), entries().keys)
    }

    @Test
    fun problemsAreNamedAndNothingIsWritten() {
        val cases = mapOf(401 to Problem.TOKEN, 403 to Problem.ACCESS, 404 to Problem.REPOSITORY, 301 to Problem.REPOSITORY)
        queue = listOf(review("tea/oolong", 2))
        cases.forEach { (status, problem) ->
            server.before = { _, _ -> Answer(status, "{}") }
            assertEquals(problem, assertThrows(SyncException::class.java) { sync() }.problem)
        }
        server.before = { _, _ -> null }
        server.push(mapOf("progress.json" to "<<<<<<< HEAD"), "broken")
        assertEquals(Problem.BROKEN, assertThrows(SyncException::class.java) { sync() }.problem)
        assertEquals("<<<<<<< HEAD", server.files().getValue("progress.json"))
        assertEquals(1, queue.size)
    }

    @Test
    fun anUnrelatedRepositoryIsNeverChanged() {
        val other = FakeGitHub(mapOf("README.md" to "hello"))
        val error = assertThrows(SyncException::class.java) {
            synchronise(GitHub(other, "me/cards"), copy, listOf(review("tea/oolong", 2)), null, monday) { }
        }
        assertEquals(Problem.NOT_CARDS, error.problem)
        assertEquals(1, other.commits.size)
    }
}
