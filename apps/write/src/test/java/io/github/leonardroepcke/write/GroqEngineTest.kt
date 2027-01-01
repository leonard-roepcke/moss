package io.github.leonardroepcke.write

import io.github.leonardroepcke.write.core.Mode
import io.github.leonardroepcke.write.core.Problem
import io.github.leonardroepcke.write.core.Request
import io.github.leonardroepcke.write.engine.EngineException
import io.github.leonardroepcke.write.engine.GroqEngine
import io.github.leonardroepcke.write.engine.Progress
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

private class OneAnswer(private val head: String, private val lines: List<String>, private val endless: Boolean = false) : AutoCloseable {
    private val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
    val address = "http://127.0.0.1:${server.localPort}"
    val closedByApp = CountDownLatch(1)
    var body = ""

    private val worker = thread(isDaemon = true) {
        try {
            server.accept().use(::answer)
        } catch (_: IOException) {
            closedByApp.countDown()
        }
    }

    private fun answer(socket: Socket) {
        val input = socket.getInputStream().bufferedReader()
        val headers = generateSequence { input.readLine()?.takeIf { it.isNotEmpty() } }.toList()
        val size = headers.firstOrNull { it.startsWith("Content-Length", true) }?.substringAfter(':')?.trim()?.toInt() ?: 0
        body = CharArray(size).also { target -> repeat(size) { target[it] = input.read().toChar() } }.concatToString()
        val output = socket.getOutputStream()
        output.write(listOf(head, "Connection: close", "", "").joinToString("\r\n").encodeToByteArray())
        lines.forEach { output.write("$it\n\n".encodeToByteArray()) }
        output.flush()
        while (endless) {
            Thread.sleep(20)
            output.write(": wait\n".encodeToByteArray())
            output.flush()
        }
    }

    override fun close() {
        server.close()
        worker.join(1000)
    }
}

private val okHead = listOf(
    "HTTP/1.1 200 OK",
    "x-ratelimit-limit-requests: 100",
    "x-ratelimit-remaining-requests: 73",
    "x-ratelimit-reset-requests: 14m24s",
).joinToString("\r\n")

private fun delta(text: String): String {
    val choice = mapOf("delta" to mapOf("content" to text), "finish_reason" to null)
    return "data: " + JSONObject(mapOf("choices" to listOf(choice)))
}

private fun finish(reason: String) = """data: {"choices":[{"delta":{},"finish_reason":"$reason"}]}"""

class GroqEngineTest {
    private val request = Request("Das is gut.")

    private fun run(server: OneAnswer): List<Progress> = runBlocking {
        withTimeout(5000) { GroqEngine("test", "model", server.address).run(request, "secret").toList() }
    }

    private fun problem(head: String, vararg lines: String): Problem = OneAnswer(head, lines.toList()).use { server ->
        try {
            run(server)
            throw AssertionError("expected a problem")
        } catch (error: EngineException) {
            error.problem
        }
    }

    @Test
    fun `answer arrives in parts`() = OneAnswer(okHead, listOf(delta("Das "), delta("ist gut."), finish("stop"), "data: [DONE]")).use { server ->
        val steps = run(server)
        assertEquals(73, (steps.first() as Progress.Limits).quota.remaining)
        assertEquals(listOf("Das", "Das ist gut."), steps.filterIsInstance<Progress.Partial>().map { it.text })
        assertEquals("Das ist gut.", (steps.last() as Progress.Done).answer.text)
        val messages = JSONObject(server.body).getJSONArray("messages")
        assertTrue("Das is gut." !in messages.getJSONObject(0).getString("content"))
        assertTrue("Das is gut." in messages.getJSONObject(1).getString("content"))
    }

    @Test
    fun `broken answers are never delivered`() {
        assertEquals(Problem.Broken, problem(okHead, delta("Das ist")))
        assertEquals(Problem.Broken, problem(okHead, delta("Das ist"), finish("length")))
        assertEquals(Problem.Broken, problem(okHead, """data: {"choices": oops"""))
        assertEquals(Problem.Broken, problem(okHead, finish("stop")))
        assertEquals(Problem.Broken, problem(okHead, "<html>login</html>"))
        assertEquals(Problem.ServiceDown, problem(okHead, delta("Das"), """data: {"error":{"message":"failed"}}"""))
    }

    @Test
    fun `errors of the service are understood`() {
        assertEquals(Problem.BadKey, problem("HTTP/1.1 401 Unauthorized", """{"error":{}}"""))
        assertEquals(Problem.ShortLimit(4), problem("HTTP/1.1 429 Too Many\r\nretry-after: 4", "tokens per minute"))
        assertEquals(Problem.ServiceDown, problem("HTTP/1.1 503 Busy"))
        assertEquals(Problem.TooLong, problem("HTTP/1.1 413 Large"))
    }

    @Test
    fun `cancelling closes the connection`() = OneAnswer(okHead, listOf(delta("Das ")), endless = true).use { server ->
        val partial = runBlocking {
            val steps = GroqEngine("test", "model", server.address).run(request.copy(mode = Mode.TRANSLATE), "k")
            withTimeout(5000) { steps.first { it is Progress.Partial } }
        }
        assertEquals(Progress.Partial("Das"), partial)
        assertTrue(server.closedByApp.await(3, TimeUnit.SECONDS))
    }
}
