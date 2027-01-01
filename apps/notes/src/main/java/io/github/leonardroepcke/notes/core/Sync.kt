package io.github.leonardroepcke.notes.core

sealed interface SyncStep {
    val name: String

    data class Push(override val name: String) : SyncStep

    data class Pull(override val name: String) : SyncStep

    data class DeleteHere(override val name: String) : SyncStep

    data class DeleteThere(override val name: String) : SyncStep

    data class KeepBoth(override val name: String) : SyncStep

    data class Same(override val name: String) : SyncStep
}

fun planSync(here: Map<String, String>, there: Map<String, String>, before: Map<String, String>): List<SyncStep> =
    (here.keys + there.keys).sorted().mapNotNull { name ->
        val own = here[name]
        val other = there[name]
        val last = before[name]
        when {
            own == other -> if (last == own) null else SyncStep.Same(name)
            own == null -> if (last == other) SyncStep.DeleteThere(name) else SyncStep.Pull(name)
            other == null -> if (last == own) SyncStep.DeleteHere(name) else SyncStep.Push(name)
            last == own -> SyncStep.Pull(name)
            last == other -> SyncStep.Push(name)
            else -> SyncStep.KeepBoth(name)
        }
    }

fun conflictName(name: String, taken: Set<String>): String =
    generateSequence(1) { it + 1 }.map { "${name.removeSuffix(".md")} (other version${if (it == 1) "" else " $it"}).md" }.first { it !in taken }
