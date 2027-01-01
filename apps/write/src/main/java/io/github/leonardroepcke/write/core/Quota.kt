package io.github.leonardroepcke.write.core

data class Quota(val limit: Int, val remaining: Int, val resetsAt: Long) {
    fun at(now: Long): Quota? = takeIf { now < resetsAt }
}

private const val MANUAL_BELOW = 20
private const val SHORT_PAUSE = 700L
private const val LONG_PAUSE = 2000L
private const val DAILY_WAIT_SECONDS = 300.0
private val durationPart = Regex("""([\d.]+)(ms|h|m|s|d)""")

fun pauseBeforeCheck(text: String): Long = if (text.trimEnd().lastOrNull() in setOf('.', '!', '?')) SHORT_PAUSE else LONG_PAUSE

fun checksByItself(text: String, quota: Quota?): Boolean =
    text.length <= MAX_CHARS && text.trim().any { it.isWhitespace() } && (quota == null || quota.remaining > MANUAL_BELOW)

fun parseSeconds(duration: String?): Double? {
    val text = duration?.trim().orEmpty()
    text.toDoubleOrNull()?.let { return it }
    val parts = durationPart.findAll(text).toList()
    if (parts.isEmpty() || parts.joinToString("") { it.value } != text) return null
    return parts.sumOf { part ->
        val amount = part.groupValues[1].toDoubleOrNull() ?: 0.0
        amount * when (part.groupValues[2]) {
            "d" -> 86_400.0
            "h" -> 3_600.0
            "m" -> 60.0
            "ms" -> 0.001
            else -> 1.0
        }
    }
}

fun readQuota(now: Long, header: (String) -> String?): Quota? {
    val limit = header("x-ratelimit-limit-requests")?.toIntOrNull() ?: return null
    val remaining = header("x-ratelimit-remaining-requests")?.toIntOrNull() ?: return null
    val reset = parseSeconds(header("x-ratelimit-reset-requests")) ?: 0.0
    return Quota(limit, remaining, now + (reset * 1000).toLong())
}

fun readProblem(status: Int, message: String, header: (String) -> String?): Problem = when (status) {
    401, 403 -> Problem.BadKey
    413 -> Problem.TooLong
    429, 498 -> readLimit(message, header)
    in 500..599 -> Problem.ServiceDown
    else -> Problem.Refused
}

private fun readLimit(message: String, header: (String) -> String?): Problem {
    val seconds = parseSeconds(header("retry-after"))
    val daily = "per day" in message || header("x-ratelimit-remaining-requests") == "0" || (seconds ?: 0.0) > DAILY_WAIT_SECONDS
    return if (daily) Problem.DailyLimit(seconds?.let { (it * 1000).toLong() }) else Problem.ShortLimit(kotlin.math.ceil(seconds ?: 10.0).toInt())
}
