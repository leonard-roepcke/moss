package io.github.leonardroepcke.files.core

enum class Choice { KEEP_BOTH, REPLACE, SKIP }

data class Step(val source: String, val target: String, val replace: Boolean = false)

fun unfinishedPart(record: String, path: String): String? =
    path.takeIf { it.startsWith("/") && nameOf(it) == record && record.startsWith(PART_PREFIX) && record != PART_PREFIX }

data class Plan(val conflicts: List<String>, val impossible: List<String>)

fun checkPlan(sources: List<String>, folder: String, move: Boolean, exists: (String) -> Boolean): Plan {
    val impossible = sources.filter { isInside(folder, it) }
    val conflicts = (sources - impossible.toSet()).filter { parentOf(it) != folder && exists(child(folder, nameOf(it))) }
    return Plan(conflicts, if (move) impossible + sources.filter { parentOf(it) == folder } else impossible)
}

fun canReplace(source: String, folder: String): Boolean = !isInside(source, child(folder, nameOf(source)))

fun steps(sources: List<String>, folder: String, plan: Plan, choices: Map<String, Choice>): List<Step> = sources
    .filter { it !in plan.impossible && choices[it] != Choice.SKIP }
    .map { source ->
        val replace = choices[source] == Choice.REPLACE && canReplace(source, folder)
        Step(source, child(folder, nameOf(source)), replace)
    }
