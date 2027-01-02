package io.github.leonardroepcke.maps.core

import kotlin.math.roundToInt

enum class Call { EARLY, NOW }

data class Spoken(val maneuver: Int = 0, val call: Call? = null)

data class Phrase(val text: String, val spoken: Spoken)

fun phraseFor(route: Route, progress: Progress, speed: Double, spoken: Spoken, german: Boolean): Phrase? {
    val next = route.maneuvers.getOrNull(progress.next) ?: return null
    val distance = route.startOf(progress.next) - progress.along
    val done = spoken.call.takeIf { spoken.maneuver == progress.next }
    val nowDistance = (speed * 5).coerceIn(25.0, 200.0)
    val earlyDistance = (speed * 25).coerceIn(120.0, 1500.0)
    return when {
        done == Call.NOW -> null
        distance <= nowDistance -> Phrase(next.now, Spoken(progress.next, Call.NOW))
        done == null && distance <= earlyDistance && distance > nowDistance * 1.6 ->
            Phrase(early(distance, next.alert, german), Spoken(progress.next, Call.EARLY))
        else -> null
    }
}

private fun early(distance: Double, alert: String, german: Boolean): String {
    val rounded = roundedMeters(distance)
    val far = rounded >= 1000
    val amount = if (far) "%.1f".format(java.util.Locale.ROOT, rounded / 1000.0).removeSuffix(".0") else rounded.toString()
    return if (german) {
        "In ${amount.replace('.', ',')} ${if (far) "Kilometern" else "Metern"}: $alert"
    } else {
        "In $amount ${if (far) "kilometres" else "metres"}, ${alert.replaceFirstChar(Char::lowercase)}"
    }
}

fun roundedMeters(distance: Double): Int {
    val step = when {
        distance < 100 -> 10
        distance < 1000 -> 50
        else -> 100
    }
    return (distance / step).roundToInt() * step
}

fun distanceText(meters: Double): String = when {
    roundedMeters(meters) < 1000 -> "${roundedMeters(meters)} m"
    meters < 99_950 -> "%.1f km".format(java.util.Locale.ROOT, meters / 1000)
    else -> "${(meters / 1000).roundToInt()} km"
}

fun durationText(seconds: Double): String {
    val minutes = (seconds / 60).roundToInt().coerceAtLeast(1)
    return if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"
}

fun sizeText(bytes: Long): String = if (bytes < 1_000_000) "${bytes / 1000} KB" else "${(bytes / 1e6).roundToInt()} MB"
