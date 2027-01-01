package io.github.leonardroepcke.notes.core.sheet

private class Compiled(val term: Term?, val sources: List<Pair<Int, Area>>)

class FormulaGraph private constructor(private val compiled: Map<Address, Compiled>, private val names: Map<String, Int>) {
    private val bySpot: Map<Address, List<Address>> by lazy {
        val found = HashMap<Address, MutableList<Address>>()
        compiled.forEach { (address, formula) ->
            formula.sources.filter { it.second.isSmall() }.forEach { (sheet, area) ->
                area.spots().forEach { found.getOrPut(Address(sheet, it)) { mutableListOf() }.add(address) }
            }
        }
        found
    }

    private val byArea: List<Triple<Int, Area, Address>> by lazy {
        compiled.flatMap { (address, formula) -> formula.sources.filterNot { it.second.isSmall() }.map { Triple(it.first, it.second, address) } }
    }

    fun withoutValue(sheets: List<Sheet>): List<Address> = compiled.keys.filter { sheets[it.sheet].value(it.spot) is Value.Empty }

    fun prepare(): Int = bySpot.size + byArea.size

    fun with(address: Address, formula: String?, sheetNames: List<String>): FormulaGraph {
        val next = if (formula == null) compiled - address else compiled + (address to compile(formula, address.sheet, indexNames(sheetNames)))
        return FormulaGraph(next, names)
    }

    private fun dependents(address: Address): Set<Address> =
        (bySpot[address].orEmpty() + byArea.filter { (sheet, area, _) -> sheet == address.sheet && address.spot in area }.map { it.third }).toSet()

    fun recalculate(sheets: List<Sheet>, changed: List<Address>): List<Sheet> {
        val edges = HashMap<Address, Set<Address>>()
        val waiting = ArrayDeque(changed)
        while (waiting.isNotEmpty()) {
            val next = waiting.removeFirst()
            if (next in edges) continue
            edges[next] = dependents(next).also(waiting::addAll)
        }
        val open = HashMap<Address, Int>()
        edges.values.forEach { targets -> targets.forEach { open.merge(it, 1, Int::plus) } }
        return Calculation(sheets, compiled, names).run(edges, open, changed)
    }

    companion object {
        fun of(sheets: List<Sheet>): FormulaGraph {
            val names = indexNames(sheets.map { it.name })
            val compiled = HashMap<Address, Compiled>()
            sheets.forEachIndexed { i, sheet ->
                sheet.cells.forEach { (spot, cell) -> cell.formula?.let { compiled[Address(i, spot)] = compile(it, i, names) } }
            }
            return FormulaGraph(compiled, names)
        }

        private fun indexNames(names: List<String>): Map<String, Int> = names.withIndex().associate { it.value.lowercase() to it.index }

        private fun compile(formula: String, sheet: Int, names: Map<String, Int>): Compiled = try {
            val term = parseFormula(formula)
            val sources = references(term).map { range -> sheetOf(range, sheet, names) to range.area }
            Compiled(term, sources)
        } catch (_: UnsupportedFormula) {
            Compiled(null, looseSources(formula, sheet, names))
        }

        private fun looseSources(formula: String, sheet: Int, names: Map<String, Int>): List<Pair<Int, Area>> = try {
            tokenize(formula).filter { it.kind == TokenKind.REFERENCE }.flatMap { references(parseFormula(it.text)) }
                .mapNotNull { range -> (if (range.sheet == null) sheet else names[range.sheet.lowercase()])?.let { it to range.area } }
        } catch (_: UnsupportedFormula) {
            emptyList()
        }
    }
}

private fun sheetOf(range: Term.Range, own: Int, names: Map<String, Int>): Int =
    if (range.sheet == null) own else names[range.sheet.lowercase()] ?: throw UnsupportedFormula("Unknown sheet ${range.sheet}")

private fun Area.isSmall(): Boolean = rows.toLong() * columns <= 64

private fun Area.spots(): List<Spot> = (top..bottom).flatMap { row -> (left..right).map { Spot(row, it) } }

private class Calculation(private val sheets: List<Sheet>, private val compiled: Map<Address, Compiled>, private val names: Map<String, Int>) {
    private val updates = List(sheets.size) { HashMap<Spot, Cell>() }

    fun run(edges: Map<Address, Set<Address>>, open: HashMap<Address, Int>, changed: List<Address>): List<Sheet> {
        val ready = ArrayDeque(changed.filter { it !in open })
        val done = HashSet<Address>()
        while (ready.isNotEmpty()) {
            val next = ready.removeFirst()
            done += next
            calculate(next)
            edges[next].orEmpty().forEach { target ->
                val left = open.merge(target, -1, Int::plus)
                if (left == 0) ready.addLast(target)
            }
        }
        (edges.keys - done).forEach { address -> cell(address)?.let { put(address, it.copy(stale = true)) } }
        return sheets.mapIndexed { i, sheet -> if (updates[i].isEmpty()) sheet else sheet.with(updates[i]) }
    }

    private fun cell(address: Address): Cell? = updates[address.sheet][address.spot] ?: sheets[address.sheet][address.spot]

    private fun put(address: Address, cell: Cell) {
        updates[address.sheet][address.spot] = cell
    }

    private fun calculate(address: Address) {
        val cell = cell(address)?.takeIf { it.formula != null } ?: return
        val formula = compiled[address]
        val result = try {
            formula?.term?.takeIf { formula.sources.none(::isStale) }?.let { term -> evaluate(term) { resolve(it, address.sheet) } }
        } catch (_: UnsupportedFormula) {
            null
        }
        put(address, if (result == null) cell.copy(stale = true) else cell.copy(value = result, stale = false))
    }

    private fun isStale(source: Pair<Int, Area>): Boolean {
        val (sheet, area) = source
        if (area.isSmall()) return area.spots().any { cell(Address(sheet, it))?.stale == true }
        return updates[sheet].any { (spot, cell) -> cell.stale && spot in area } || sheets[sheet].stale.any { it in area }
    }

    private fun resolve(range: Term.Range, own: Int): Grid {
        val sheet = sheetOf(range, own, names)
        val changed = updates[sheet]
        val lookup = { spot: Spot -> (changed[spot] ?: sheets[sheet][spot])?.value ?: Value.Empty }
        val filled = sheets[sheet].filled(range.area).map { (spot, value) -> spot to (changed[spot]?.value ?: value) }
        val known = filled.mapTo(HashSet()) { it.first }
        val added = changed.filterKeys { it in range.area && it !in known }.map { it.key to it.value.value }
        return Grid(range.area, (filled + added).filter { it.second !is Value.Empty }, lookup)
    }
}
