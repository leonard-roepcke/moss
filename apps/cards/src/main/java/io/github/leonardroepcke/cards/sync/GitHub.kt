package io.github.leonardroepcke.cards.sync

import io.github.leonardroepcke.cards.core.jsonOf
import io.github.leonardroepcke.cards.core.objects
import io.github.leonardroepcke.cards.core.parseObject
import io.github.leonardroepcke.cards.core.text
import io.github.leonardroepcke.cards.core.textArray
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException

data class Answer(val status: Int, val text: String)

fun interface Transport {
    fun send(method: String, path: String, body: String?, raw: Boolean): Answer
}

enum class Problem { TOKEN, ACCESS, REPOSITORY, NOT_CARDS, BROKEN, BUSY }

class SyncException(val problem: Problem, detail: String = "", cause: Throwable? = null) : Exception("$problem $detail", cause)

private const val BRANCH = "main"

class GitHub(private val transport: Transport, repository: String) {
    private val root = "/repos/$repository"

    fun head(): String = read("$root/git/ref/heads/$BRANCH").getValue("object").jsonObject.text("sha")

    fun treeOf(commit: String): String = read("$root/git/commits/$commit").getValue("tree").jsonObject.text("sha")

    fun files(tree: String): Map<String, String> {
        val listing = read("$root/git/trees/$tree?recursive=1")
        if (listing["truncated"]?.jsonPrimitive?.booleanOrNull == true) throw SyncException(Problem.NOT_CARDS, "too many files")
        return listing.objects("tree").filter { it.text("type") == "blob" }.associate { it.text("path") to it.text("sha") }
    }

    fun blob(sha: String): String = checked(transport.send("GET", "$root/git/blobs/$sha", null, true)).text

    fun commit(parent: String, tree: String, changes: Map<String, String>, message: String): String {
        val entries = changes.map { (path, content) ->
            jsonOf(
                "path" to JsonPrimitive(path),
                "mode" to JsonPrimitive("100644"),
                "type" to JsonPrimitive("blob"),
                "content" to JsonPrimitive(content),
            )
        }
        val made = write("$root/git/trees", jsonOf("base_tree" to JsonPrimitive(tree), "tree" to JsonArray(entries))).text("sha")
        val body = jsonOf("message" to JsonPrimitive(message), "tree" to JsonPrimitive(made), "parents" to textArray(listOf(parent)))
        return write("$root/git/commits", body).text("sha")
    }

    fun advance(commit: String): Boolean {
        val body = jsonOf("sha" to JsonPrimitive(commit), "force" to JsonPrimitive(false))
        val answer = transport.send("PATCH", "$root/git/refs/heads/$BRANCH", body.toString(), false)
        if (answer.status == 409 || answer.status == 422) return false
        checked(answer)
        return true
    }

    fun contains(commit: String): Boolean {
        val answer = transport.send("GET", "$root/compare/$commit...$BRANCH", null, false)
        return answer.status != 404 && parse(checked(answer)).text("status") in setOf("ahead", "identical")
    }

    private fun read(path: String): JsonObject = parse(checked(transport.send("GET", path, null, false)))

    private fun write(path: String, body: JsonObject): JsonObject = parse(checked(transport.send("POST", path, body.toString(), false)))

    private fun parse(answer: Answer): JsonObject = try {
        parseObject(answer.text)
    } catch (error: SerializationException) {
        throw IOException("The answer is not JSON", error)
    }

    private fun checked(answer: Answer): Answer = when (answer.status) {
        in 200..299 -> answer
        401 -> throw SyncException(Problem.TOKEN)
        403 -> if ("rate limit" in answer.text) throw IOException("Rate limit") else throw SyncException(Problem.ACCESS)
        404, in 300..399 -> throw SyncException(Problem.REPOSITORY)
        else -> throw IOException("GitHub answered ${answer.status}")
    }
}
