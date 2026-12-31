package io.github.leonardroepcke.files.core

sealed interface Screen {
    data object Home : Screen
    data object Trash : Screen
    data class Folder(val path: String) : Screen
    data class Search(val under: String?) : Screen
    data class Picked(val tree: String, val document: String, val name: String) : Screen
}

private const val SEPARATOR = '\u0000'

fun encodeScreen(screen: Screen): String = when (screen) {
    Screen.Home -> "home"
    Screen.Trash -> "trash"
    is Screen.Folder -> "folder$SEPARATOR${screen.path}"
    is Screen.Search -> "search$SEPARATOR${screen.under.orEmpty()}"
    is Screen.Picked -> listOf("picked", screen.tree, screen.document, screen.name).joinToString(SEPARATOR.toString())
}

fun decodeScreen(text: String): Screen {
    val parts = text.split(SEPARATOR)
    return when (parts.first()) {
        "trash" -> Screen.Trash
        "folder" -> Screen.Folder(parts[1])
        "search" -> Screen.Search(parts[1].ifEmpty { null })
        "picked" -> Screen.Picked(parts[1], parts[2], parts[3])
        else -> Screen.Home
    }
}

fun stackFor(path: String, roots: List<String>): List<Screen> {
    val root = roots.filter { isInside(path, it) }.maxByOrNull { it.length } ?: return listOf(Screen.Home)
    val folders = generateSequence(path) { parentOf(it) }.takeWhile { isInside(it, root) }.toList().reversed()
    return listOf(Screen.Home) + folders.map { Screen.Folder(it) }
}
