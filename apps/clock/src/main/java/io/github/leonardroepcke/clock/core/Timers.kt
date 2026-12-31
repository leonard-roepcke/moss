package io.github.leonardroepcke.clock.core

data class Timer(val id: Long, val label: String, val lengthMillis: Long, val leftMillis: Long = lengthMillis, val endsAt: Long? = null) {
    val running: Boolean get() = endsAt != null

    fun left(now: Long): Long = endsAt?.let { it - now } ?: leftMillis

    fun ringing(now: Long): Boolean = running && left(now) <= 0
}

fun Timer.start(now: Long): Timer = if (running || leftMillis <= 0) this else copy(endsAt = now + leftMillis)

fun Timer.pause(now: Long): Timer = if (running) copy(leftMillis = left(now).coerceAtLeast(0), endsAt = null) else this

fun Timer.reset(): Timer = copy(leftMillis = lengthMillis, endsAt = null)

fun Timer.extend(extraMillis: Long, now: Long): Timer {
    val left = left(now).coerceAtLeast(0) + extraMillis
    return if (running) copy(endsAt = now + left) else copy(leftMillis = left)
}
