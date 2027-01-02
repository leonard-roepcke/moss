package io.github.leonardroepcke.clock.core

private const val SECOND = 1000L
private const val MINUTE = 60L
private const val HOUR = 3600L

private fun Long.padded() = toString().padStart(2, '0')

private fun clockText(seconds: Long): String {
    val rest = "${(seconds % HOUR / MINUTE).padded()}:${(seconds % MINUTE).padded()}"
    return if (seconds >= HOUR) "${seconds / HOUR}:$rest" else rest
}

fun countdownText(millis: Long): String = clockText((millis.coerceAtLeast(0) + SECOND - 1) / SECOND)

fun stopwatchText(millis: Long): String = "${clockText(millis / SECOND)}.${(millis % SECOND / 10).padded()}"

fun secondsToDigits(seconds: Long): String =
    listOf(seconds / HOUR, seconds % HOUR / MINUTE, seconds % MINUTE).joinToString("") { it.padded() }.trimStart('0')

fun wholeMinutes(millis: Long): Long = (millis + MINUTE * SECOND - 1) / (MINUTE * SECOND)

fun digitsToMillis(digits: String): Long {
    val padded = digits.filter(Char::isDigit).takeLast(6).padStart(6, '0')
    val (hours, minutes, seconds) = padded.chunked(2).map(String::toLong)
    return (hours * HOUR + minutes * MINUTE + seconds) * SECOND
}
