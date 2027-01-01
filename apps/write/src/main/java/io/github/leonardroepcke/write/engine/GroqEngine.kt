package io.github.leonardroepcke.write.engine

import io.github.leonardroepcke.write.core.MAX_CHARS
import io.github.leonardroepcke.write.core.Problem
import io.github.leonardroepcke.write.core.Request
import io.github.leonardroepcke.write.core.answerTokens
import io.github.leonardroepcke.write.core.parseAnswer
import io.github.leonardroepcke.write.core.readProblem
import io.github.leonardroepcke.write.core.readQuota
import io.github.leonardroepcke.write.core.systemPrompt
import io.github.leonardroepcke.write.core.userMessage
import io.github.leonardroepcke.write.core.visibleText
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom

private const val CONNECT_MILLIS = 8_000
private const val READ_MILLIS = 30_000
private const val MAX_ANSWER_CHARS = 60_000

class GroqEngine(override val id: String, private val model: String, private val endpoint: String) : Engine {
    override val keyName = "groq"

    override fun run(request: Request, key: String): Flow<Progress> = channelFlow {
        if (request.text.length > MAX_CHARS) throw EngineException(Problem.TooLong)
        val connection = open("chat/completions", key)
        val guard = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                connection.disconnect()
            }
        }
        reportingNetwork { exchange(connection, request) }
        guard.cancel()
    }.flowOn(Dispatchers.IO)

    override suspend fun check(key: String) = withContext(Dispatchers.IO) {
        reportingNetwork {
            val connection = open("models", key)
            connection.failUnlessOk()
            connection.inputStream.use { it.readBytes() }
            Unit
        }
    }

    private suspend fun ProducerScope<Progress>.exchange(connection: HttpURLConnection, request: Request) {
        val nonce = newNonce()
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.outputStream.use { it.write(body(request, nonce).encodeToByteArray()) }
        readQuota(System.currentTimeMillis(), connection::getHeaderField)?.let { send(Progress.Limits(it)) }
        connection.failUnlessOk()
        val raw = StringBuilder()
        var finish = ""
        connection.inputStream.bufferedReader().use { reader ->
            while (true) {
                val chunk = readChunk(reader.readLine() ?: break) ?: continue
                raw.append(chunk.text)
                finish = chunk.finish.ifEmpty { finish }
                if (raw.length > MAX_ANSWER_CHARS) throw EngineException(Problem.Broken)
                if (chunk.text.isNotEmpty()) send(Progress.Partial(visibleText(raw.toString(), nonce)))
            }
        }
        val answer = if (finish == "stop") parseAnswer(raw.toString(), request, nonce) else null
        send(Progress.Done(answer ?: throw EngineException(Problem.Broken)))
    }

    private fun open(path: String, key: String): HttpURLConnection {
        val connection = URL("$endpoint/$path").openConnection() as HttpURLConnection
        connection.connectTimeout = CONNECT_MILLIS
        connection.readTimeout = READ_MILLIS
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Authorization", "Bearer $key")
        connection.setRequestProperty("User-Agent", "Moss")
        return connection
    }

    private fun body(request: Request, nonce: String): String = JSONObject()
        .put("model", model)
        .put("stream", true)
        .put("temperature", 0.2)
        .put("reasoning_effort", "low")
        .put("include_reasoning", false)
        .put("max_completion_tokens", answerTokens(request))
        .put(
            "messages",
            JSONArray()
                .put(JSONObject().put("role", "system").put("content", systemPrompt(request, nonce)))
                .put(JSONObject().put("role", "user").put("content", userMessage(request, nonce))),
        )
        .toString()
}

data class Chunk(val text: String, val finish: String)

fun readChunk(line: String): Chunk? {
    val data = line.takeIf { it.startsWith("data:") }?.removePrefix("data:")?.trim()
    if (data.isNullOrEmpty() || data == "[DONE]") return null
    val json = try {
        JSONObject(data)
    } catch (_: JSONException) {
        throw EngineException(Problem.Broken)
    }
    if (json.has("error")) throw EngineException(Problem.ServiceDown)
    val choice = json.optJSONArray("choices")?.optJSONObject(0) ?: return null
    return Chunk(choice.optJSONObject("delta").text("content"), choice.text("finish_reason"))
}

private fun JSONObject?.text(name: String): String = if (this == null || isNull(name)) "" else optString(name)

private fun HttpURLConnection.failUnlessOk() {
    if (responseCode == HttpURLConnection.HTTP_OK) return
    val message = errorStream?.use { it.readBytes().decodeToString() }.orEmpty()
    throw EngineException(readProblem(responseCode, message, ::getHeaderField))
}

private suspend fun <T> reportingNetwork(work: suspend () -> T): T = try {
    work()
} catch (error: EngineException) {
    throw error
} catch (_: IOException) {
    currentCoroutineContext().ensureActive()
    throw EngineException(Problem.Offline)
}

private fun newNonce(): String = ByteArray(6).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
