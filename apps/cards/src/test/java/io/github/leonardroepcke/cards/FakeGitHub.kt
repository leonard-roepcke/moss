package io.github.leonardroepcke.cards

import io.github.leonardroepcke.cards.core.jsonOf
import io.github.leonardroepcke.cards.core.maybeText
import io.github.leonardroepcke.cards.core.objects
import io.github.leonardroepcke.cards.core.parseObject
import io.github.leonardroepcke.cards.core.text
import io.github.leonardroepcke.cards.core.texts
import io.github.leonardroepcke.cards.sync.Answer
import io.github.leonardroepcke.cards.sync.Transport
import io.github.leonardroepcke.cards.sync.blobSha
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException

data class FakeCommit(val parent: String?, val tree: String, val message: String)

class FakeGitHub(files: Map<String, String>) : Transport {
    private val blobs = mutableMapOf<String, String>()
    private val trees = mutableMapOf<String, Map<String, String>>()
    val commits = mutableMapOf<String, FakeCommit>()
    var head = ""
    var before: (String, String) -> Answer? = { _, _ -> null }
    var after: (String, String) -> Unit = { _, _ -> }
    val requests = mutableListOf<String>()

    init {
        push(files, "start")
    }

    fun files(): Map<String, String> = trees.getValue(commits.getValue(head).tree).mapValues { blobs.getValue(it.value) }

    fun push(changes: Map<String, String>, message: String) {
        head = commit(tree(if (head.isEmpty()) emptyMap() else files(), changes), head.ifEmpty { null }, message)
    }

    fun history(): List<String> = generateSequence(head) { commits.getValue(it).parent }.toList()

    override fun send(method: String, path: String, body: String?, raw: Boolean): Answer {
        val route = path.removePrefix("/repos/me/cards")
        requests += "$method $route"
        before(method, route)?.let { return it }
        return answer(method, route, body?.let(::parseObject), raw).also { after(method, route) }
    }

    private fun answer(method: String, route: String, body: JsonObject?, raw: Boolean): Answer = when {
        method == "PATCH" -> move(body!!.text("sha"))
        method == "POST" && route == "/git/trees" -> {
            val base = trees.getValue(body!!.text("base_tree")).mapValues { blobs.getValue(it.value) }
            ok("sha" to JsonPrimitive(tree(base, body.objects("tree").associate { it.text("path") to it.text("content") })))
        }
        method == "POST" -> commit(body!!.text("tree"), body.texts("parents").single(), body.maybeText("message").orEmpty())
            .let { ok("sha" to JsonPrimitive(it)) }
        route == "/git/ref/heads/main" -> ok("object" to jsonOf("sha" to JsonPrimitive(head)))
        route.startsWith("/git/commits/") -> ok("tree" to jsonOf("sha" to JsonPrimitive(commits.getValue(route.substringAfterLast('/')).tree)))
        route.startsWith("/git/trees/") -> ok("tree" to listing(route.substringAfterLast('/').substringBefore('?')))
        route.startsWith("/git/blobs/") -> if (raw) Answer(200, blobs.getValue(route.substringAfterLast('/'))) else Answer(500, "")
        route.startsWith("/compare/") -> {
            val sha = route.removePrefix("/compare/").removeSuffix("...main")
            ok("status" to JsonPrimitive(if (sha == head) "identical" else if (sha in history()) "ahead" else "diverged"))
        }
        else -> Answer(404, "{}")
    }

    private fun move(sha: String): Answer {
        if (commits.getValue(sha).parent != head) return Answer(422, "{}")
        head = sha
        return ok()
    }

    private fun listing(sha: String) = JsonArray(
        trees.getValue(sha).map { (path, blob) ->
            jsonOf("path" to JsonPrimitive(path), "type" to JsonPrimitive("blob"), "sha" to JsonPrimitive(blob))
        },
    )

    private fun tree(base: Map<String, String>, changes: Map<String, String>): String {
        val all = (base + changes).mapValues { (_, text) -> blobSha(text).also { blobs[it] = text } }
        return blobSha("tree ${all.toSortedMap()}").also { trees[it] = all }
    }

    private fun commit(tree: String, parent: String?, message: String): String =
        blobSha("commit ${commits.size} $tree").also { commits[it] = FakeCommit(parent, tree, message) }

    private fun ok(vararg pairs: Pair<String, kotlinx.serialization.json.JsonElement>) = Answer(200, jsonOf(*pairs).toString())

    companion object {
        fun offline(): Nothing = throw IOException("offline")
    }
}
