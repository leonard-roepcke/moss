package io.github.leonardroepcke.cards.core

import java.util.Locale

data class Field(val label: String, val text: String)

data class Prompt(
    val title: String,
    val lead: String,
    val question: String,
    val answer: String,
    val links: String,
    val task: String,
    val open: Boolean = false,
    val introduce: Boolean = false,
)

private data class Way(val lead: String, val question: String)

private val fieldStart = Regex("""^\*\*([^*]+?):?\*\*:?\s*(.*)$""")
private val letters = Regex("\\p{L}+")
private val asking = setOf("Ask", "Frage", "Question")
private val linking = setOf("Related", "Verwandt")
private val meanings = setOf("Definition", "Key idea", "Idee", "Idee / Definition")
private val germanLabels = setOf("Verwandt", "Beispiel", "Merke", "Achtung", "Satz", "Regel", "Idee", "Frage", "Eigenschaften")
private const val SHORTEST_DEFINITION = 30
private const val STEM = 4

private val germanLeads = linkedMapOf(
    "Definition" to "Was bedeutet das? Antworte in einem Satz.",
    "Idee" to "Was ist die Idee dahinter?",
    "Satz" to "Wie lautet der Satz?",
    "Regel" to "Wie lautet die Regel?",
    "Beispiel" to "Nenne ein Beispiel.",
    "Gegenbeispiel" to "Nenne ein Gegenbeispiel.",
    "Pseudocode" to "Wie läuft der Algorithmus ab?",
    "Invariante" to "Wie lautet die Invariante?",
    "Eigenschaften" to "Welche Eigenschaften hat es?",
    "Achtung" to "Welche typische Falle gibt es hier?",
)

private val englishLeads = linkedMapOf(
    "Definition" to "What does it mean? Answer in one sentence.",
    "Key idea" to "What is the key idea?",
    "Example" to "Give an example.",
)

fun fieldsOf(card: Card): List<Field> = linesOf(card.text).drop(2).fold(emptyList()) { fields, line ->
    val match = fieldStart.find(line)
    when {
        match != null -> fields + Field(match.groupValues[1].trim(), match.groupValues[2])
        fields.isEmpty() -> if (line.isBlank()) fields else listOf(Field("", line))
        else -> fields.dropLast(1) + fields.last().let { it.copy(text = it.text + "\n" + line) }
    }
}

fun promptFor(card: Card, reviews: Int): Prompt {
    val fields = fieldsOf(card)
    val german = "Quelle:" in linesOf(card.text)[1] || fields.any { it.label in germanLabels }
    val ask = fields.firstOrNull { it.label in asking }
    val skills = fields.firstOrNull { it.label == "Sub-skills" }?.let { splitSkills(it.text) }.orEmpty()
    val answer = fields.filter { it.label !in asking && it.label !in linking }.joinToString("\n", transform = ::printField).trim()
    val links = fields.filter { it.label in linking }.joinToString(", ") { it.text.trim() }
    val prompt = Prompt(card.title, "", card.title, answer, links, card.title)
    return when {
        ask != null -> ask.text.trim().let { question ->
            prompt.copy(lead = card.title.takeUnless { it == question }.orEmpty(), question = question, task = question)
        }
        skills.isNotEmpty() -> skills[reviews % skills.size].let { skill ->
            prompt.copy(lead = "Where would you use it, and how? Focus on: $skill", task = skill, open = true)
        }
        else -> waysFor(card, fields, german).let { ways ->
            val way = ways[reviews % ways.size]
            prompt.copy(lead = way.lead, question = way.question, task = way.lead, introduce = reviews == 0 && answer.isNotEmpty())
        }
    }
}

private fun waysFor(card: Card, fields: List<Field>, german: Boolean): List<Way> {
    val leads = if (german) germanLeads else englishLeads
    val direct = leads.filterKeys { label -> fields.any { it.label.startsWith(label) } }.values.map { Way(it, card.title) }
    val hidden = fields.firstOrNull { it.label in meanings }?.let { hideTitle(card.title, it.text.trim()) }
    val reverse = hidden?.let { Way(if (german) "Welcher Begriff ist das?" else "Which term is this?", it) }
    val usual = Way(if (german) "Was weißt du darüber?" else "What do you remember about this?", card.title)
    return (direct.take(1) + listOfNotNull(reverse) + direct.drop(1)).ifEmpty { listOf(usual) }
}

fun hideTitle(title: String, definition: String): String? {
    val stems = letters.findAll(title)
        .map { it.value.lowercase(Locale.ROOT) }
        .filter { it.length >= STEM }
        .map { it.take(maxOf(STEM, it.length - 2)) }
        .toList()
    if (stems.isEmpty() || definition.length < SHORTEST_DEFINITION) return null
    return letters.replace(definition) { found ->
        val lower = found.value.lowercase(Locale.ROOT)
        if (stems.any { lower.startsWith(it) }) "___" else found.value
    }
}

fun splitSkills(text: String): List<String> {
    val parts = mutableListOf(StringBuilder())
    var code = false
    var depth = 0
    text.replace('\n', ' ').forEach { char ->
        if (char == '`') code = !code
        if (!code && char == '(') depth++
        if (!code && char == ')') depth--
        if (!code && depth == 0 && (char == ',' || char == ';')) parts.add(StringBuilder()) else parts.last().append(char)
    }
    return parts.map { it.trim().toString() }.filter(String::isNotEmpty)
}

private fun printField(field: Field): String = if (field.label.isEmpty()) field.text else "**${field.label}:** ${field.text}"
