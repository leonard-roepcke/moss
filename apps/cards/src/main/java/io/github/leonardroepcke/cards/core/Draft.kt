package io.github.leonardroepcke.cards.core

private const val LONGEST_FRONT = 80

data class Draft(val front: String = "", val back: String = "")

fun draftFrom(subject: String?, text: String): Draft {
    val clean = text.trim()
    if (!subject.isNullOrBlank()) return Draft(subject.trim(), clean)
    val first = clean.lines().first().trim()
    return when {
        first.length > LONGEST_FRONT -> Draft("", clean)
        else -> Draft(first, clean.removePrefix(clean.lines().first()).trim())
    }
}
