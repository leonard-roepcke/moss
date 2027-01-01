package io.github.leonardroepcke.write.core

enum class Language { GERMAN, ENGLISH }

private val german = (
    "der die das und ist nicht ich du er wir ihr sie ein eine einen einem einer mit auf für von zu dem den des im am " +
        "auch dass wenn aber oder wie noch habe haben hat bin sind war wird werden kann mir mich dir dich uns euch bitte " +
        "heute morgen danke hallo sehr nur schon mal gerne nach bei aus vom zum zur sich es"
    ).split(" ").toSet()

private val english = (
    "the and is not i you he we they a an with on for of to in at that if but or as have has had am are was will would can " +
        "could me my your our their it this please today tomorrow thanks hello very only just from be been do does did about"
    ).split(" ").toSet()

private val word = Regex("""\p{L}+""")
private const val SAMPLE_CHARS = 1000
private const val UMLAUT_WEIGHT = 2

fun detectLanguage(text: String): Language? {
    val sample = text.take(SAMPLE_CHARS).lowercase()
    val words = word.findAll(sample).map { it.value }.toList()
    val forGerman = words.count { it in german } + UMLAUT_WEIGHT * sample.count { it in "äöüß" }
    val forEnglish = words.count { it in english }
    return when {
        forGerman > forEnglish -> Language.GERMAN
        forEnglish > forGerman -> Language.ENGLISH
        else -> null
    }
}
