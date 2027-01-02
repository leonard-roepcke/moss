package io.github.leonardroepcke.cards.sync

import io.github.leonardroepcke.cards.core.Config
import io.github.leonardroepcke.cards.core.Event
import io.github.leonardroepcke.cards.core.Library
import io.github.leonardroepcke.cards.core.Merged
import io.github.leonardroepcke.cards.core.Progress
import io.github.leonardroepcke.cards.core.cardPath
import io.github.leonardroepcke.cards.core.merge
import io.github.leonardroepcke.cards.core.moved
import io.github.leonardroepcke.cards.core.parseCards
import io.github.leonardroepcke.cards.core.parseConfig
import io.github.leonardroepcke.cards.core.parseProgress
import io.github.leonardroepcke.cards.core.printProgress
import io.github.leonardroepcke.cards.core.subjectOf
import java.security.MessageDigest
import java.time.LocalDate

const val PROGRESS_FILE = "progress.json"
const val CONFIG_FILE = "config.json"
private const val TRIES = 5

data class Blob(val sha: String, val text: String)

data class RemoteCopy(val head: String = "", val blobs: Map<String, Blob> = emptyMap()) {
    val library: Library by lazy {
        Library(
            files = blobs.mapNotNull { (path, blob) -> subjectOf(path)?.let { it to blob.text } }.toMap(),
            progress = blobs[PROGRESS_FILE]?.let { parseProgress(it.text) } ?: Progress(),
            config = blobs[CONFIG_FILE]?.let { parseConfig(it.text) } ?: Config(),
        )
    }
}

data class Attempt(val commit: String, val events: Set<String>, val moved: Map<String, String> = emptyMap())

data class Outcome(val copy: RemoteCopy, val sent: Set<String>, val moved: Map<String, String>)

fun synchronise(
    gitHub: GitHub,
    previous: RemoteCopy,
    events: List<Event>,
    attempt: Attempt?,
    today: LocalDate,
    remember: (Attempt) -> Unit,
): Outcome {
    val arrived = attempt?.takeIf { gitHub.contains(it.commit) }
    val sent = arrived?.events.orEmpty()
    val moved = arrived?.moved.orEmpty()
    val left = events.filter { it.id !in sent }.map { it.moved(moved) }
    repeat(TRIES) {
        val head = gitHub.head()
        val copy = if (head == previous.head) previous else fetch(gitHub, head, previous)
        if (left.isEmpty()) return Outcome(copy, sent, moved)
        val merged = mergeInto(copy, left)
        val changes = changesFor(copy, merged.library)
        val allMoved = moved + merged.moved
        val allSent = sent + left.map(Event::id)
        if (changes.isEmpty()) return Outcome(copy, allSent, allMoved)
        val commit = gitHub.commit(head, gitHub.treeOf(head), changes, "chore: update progress and cards $today")
        remember(Attempt(commit, allSent, allMoved))
        val updated = RemoteCopy(commit, copy.blobs + changes.mapValues { Blob(blobSha(it.value), it.value) })
        if (gitHub.advance(commit)) return Outcome(updated, allSent, allMoved)
    }
    throw SyncException(Problem.BUSY)
}

private fun fetch(gitHub: GitHub, head: String, previous: RemoteCopy): RemoteCopy {
    val wanted = gitHub.files(gitHub.treeOf(head)).filterKeys { it == PROGRESS_FILE || it == CONFIG_FILE || subjectOf(it) != null }
    if (PROGRESS_FILE !in wanted && wanted.keys.none { subjectOf(it) != null }) throw SyncException(Problem.NOT_CARDS)
    val known = previous.blobs.values.associate { it.sha to it.text }
    val copy = RemoteCopy(head, wanted.mapValues { (_, sha) -> Blob(sha, known[sha] ?: gitHub.blob(sha)) })
    checkReadable(copy)
    return copy
}

private fun checkReadable(copy: RemoteCopy) = try {
    parseCards(copy.library.files)
} catch (error: RuntimeException) {
    throw SyncException(Problem.BROKEN, error.message.orEmpty(), error)
}

private fun mergeInto(copy: RemoteCopy, events: List<Event>): Merged = try {
    merge(copy.library, events)
} catch (error: RuntimeException) {
    throw SyncException(Problem.BROKEN, error.message.orEmpty(), error)
}

private fun changesFor(copy: RemoteCopy, library: Library): Map<String, String> {
    val files = library.files.mapKeys { cardPath(it.key) } + (PROGRESS_FILE to printProgress(library.progress))
    return files.filter { (path, text) -> copy.blobs[path]?.text != text }
}

fun blobSha(text: String): String {
    val bytes = text.encodeToByteArray()
    val digest = MessageDigest.getInstance("SHA-1").apply { update("blob ${bytes.size}\u0000".encodeToByteArray()) }.digest(bytes)
    return digest.joinToString("") { "%02x".format(it) }
}
