package io.github.leonardroepcke.write.core

const val MAX_CHARS = 5000

enum class Mode { IMPROVE, TRANSLATE }

enum class Tone(val instruction: String) {
    NEUTRAL("Keep the author's tone."),
    SIMPLER("Use simpler words and shorter sentences, but keep all information."),
    FORMAL("Make it formal and polite. In German, address the reader with Sie."),
    FRIENDLIER("Make it warmer and friendlier without exaggerating."),
}

enum class Target(val english: String) {
    AUTO(""),
    ENGLISH("English"),
    GERMAN("German"),
    FRENCH("French"),
    SPANISH("Spanish"),
    ITALIAN("Italian"),
    PORTUGUESE("Portuguese"),
    DUTCH("Dutch"),
    POLISH("Polish"),
    TURKISH("Turkish"),
    UKRAINIAN("Ukrainian"),
}

data class Request(
    val text: String,
    val mode: Mode = Mode.IMPROVE,
    val tone: Tone = Tone.NEUTRAL,
    val target: Target = Target.AUTO,
) {
    fun normalised(): Request = if (mode == Mode.IMPROVE) copy(target = Target.AUTO) else copy(tone = Tone.NEUTRAL)
}

data class Note(val from: String, val to: String, val why: String, val alternatives: List<String> = emptyList())

data class Answer(val text: String, val notes: List<Note> = emptyList(), val doubtful: Boolean = false)

sealed interface Problem {
    data object BadKey : Problem

    data object Offline : Problem

    data object TooLong : Problem

    data object Broken : Problem

    data object ServiceDown : Problem

    data object Refused : Problem

    data class DailyLimit(val waitMillis: Long?) : Problem

    data class ShortLimit(val seconds: Int) : Problem
}
