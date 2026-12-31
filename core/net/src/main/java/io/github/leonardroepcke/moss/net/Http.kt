package io.github.leonardroepcke.moss.net

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

sealed interface Reply {
    data class Fresh(val text: String, val etag: String?) : Reply

    data object Unchanged : Reply
}

class HttpException(val status: Int) : IOException("The server answered $status")

object Http {
    private const val TIMEOUT_MILLIS = 15_000
    private const val BUFFER_BYTES = 64 * 1024

    fun text(url: String, etag: String? = null): Reply = open(url) { connection ->
        etag?.let { connection.setRequestProperty("If-None-Match", it) }
        when (val status = connection.responseCode) {
            HttpURLConnection.HTTP_NOT_MODIFIED -> Reply.Unchanged
            HttpURLConnection.HTTP_OK -> {
                val body = connection.inputStream.use { it.readBytes().decodeToString() }
                Reply.Fresh(body, connection.getHeaderField("ETag"))
            }
            else -> throw HttpException(status)
        }
    }

    fun download(url: String, target: File, onProgress: (Float) -> Unit) = open(url) { connection ->
        if (connection.responseCode != HttpURLConnection.HTTP_OK) throw HttpException(connection.responseCode)
        val total = connection.contentLengthLong
        val buffer = ByteArray(BUFFER_BYTES)
        var done = 0L
        connection.inputStream.use { source ->
            target.outputStream().use { sink ->
                generateSequence { source.read(buffer).takeIf { it >= 0 } }.forEach { count ->
                    sink.write(buffer, 0, count)
                    done += count
                    if (total > 0) onProgress(done.toFloat() / total)
                }
            }
        }
    }

    private fun <T> open(url: String, use: (HttpURLConnection) -> T): T {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MILLIS
        connection.readTimeout = TIMEOUT_MILLIS
        connection.setRequestProperty("User-Agent", "Moss")
        return try {
            use(connection)
        } finally {
            connection.disconnect()
        }
    }
}
