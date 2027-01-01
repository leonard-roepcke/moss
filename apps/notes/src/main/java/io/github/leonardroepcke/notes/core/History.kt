package io.github.leonardroepcke.notes.core

private const val MERGE_MILLIS = 1200L
private const val MAX_STEPS = 100

class History<T>(
    val now: T,
    private val past: List<T> = emptyList(),
    private val future: List<T> = emptyList(),
    private val group: Any? = null,
    private val since: Long = 0
) {
    val canUndo: Boolean get() = past.isNotEmpty()
    val canRedo: Boolean get() = future.isNotEmpty()

    fun push(next: T, group: Any?, time: Long): History<T> {
        val merges = group != null && group == this.group && time - since < MERGE_MILLIS && past.isNotEmpty()
        return History(next, if (merges) past else (past + now).takeLast(MAX_STEPS), emptyList(), group, time)
    }

    fun undo(): History<T> = if (past.isEmpty()) this else History(past.last(), past.dropLast(1), listOf(now) + future)

    fun redo(): History<T> = if (future.isEmpty()) this else History(future.first(), past + now, future.drop(1))
}
