package io.github.leonardroepcke.notes.data

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestOutputStream
import java.security.MessageDigest

fun hashOf(bytes: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(bytes))

private object Nowhere : OutputStream() {
    override fun write(value: Int) = Unit

    override fun write(bytes: ByteArray, offset: Int, length: Int) = Unit
}

fun hashOf(input: InputStream): String = copyHashed(input, Nowhere)

fun hashOf(file: File): String = file.inputStream().use(::hashOf)

fun copyHashed(input: InputStream, output: OutputStream): String {
    val digest = MessageDigest.getInstance("SHA-256")
    DigestOutputStream(output, digest).also { input.copyTo(it, 128 * 1024) }.flush()
    return hex(digest.digest())
}

private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

fun writeSafely(target: File, content: ByteArray) {
    val fresh = File(target.parentFile, ".${target.name}.new")
    fresh.outputStream().use { stream ->
        stream.write(content)
        stream.fd.sync()
    }
    moveOver(fresh, target)
}

fun moveOver(fresh: File, target: File) {
    if (!fresh.renameTo(target)) throw IOException("${target.name} could not be replaced")
}
