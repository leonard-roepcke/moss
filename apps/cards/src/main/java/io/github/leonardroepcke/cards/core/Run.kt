package io.github.leonardroepcke.cards.core

enum class Stage { INTRODUCTION, QUESTION, ANSWER }

data class Run(
    val keys: List<String>,
    val index: Int = 0,
    val stage: Stage = Stage.QUESTION,
    val grades: Map<String, Int> = emptyMap(),
    val practice: Boolean = false,
) {
    val key: String? get() = keys.getOrNull(index)
    val finished: Boolean get() = index >= keys.size
    val shaky: List<String> get() = keys.filter { (grades[it] ?: 2) < 2 }

    fun following(isDone: (String) -> Boolean): Int =
        (index + 1 until keys.size).firstOrNull { keys[it] in grades || !isDone(keys[it]) } ?: keys.size

    fun graded(grade: Int, isDone: (String) -> Boolean): Run =
        copy(index = following(isDone), stage = Stage.QUESTION, grades = grades + (keys[index] to grade))

    fun back(): Run = copy(index = previous() ?: index, stage = Stage.ANSWER)

    fun previous(): Int? = (index - 1 downTo 0).firstOrNull { keys[it] in grades }
}
