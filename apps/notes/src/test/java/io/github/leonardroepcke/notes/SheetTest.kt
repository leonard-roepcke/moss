@file:Suppress("StringShouldBeRawString")

package io.github.leonardroepcke.notes

import io.github.leonardroepcke.notes.core.office.OfficePackage
import io.github.leonardroepcke.notes.core.sheet.Address
import io.github.leonardroepcke.notes.core.sheet.NumberPrinter
import io.github.leonardroepcke.notes.core.sheet.Refusal
import io.github.leonardroepcke.notes.core.sheet.SheetLimit
import io.github.leonardroepcke.notes.core.sheet.Value
import io.github.leonardroepcke.notes.core.sheet.Workbook
import io.github.leonardroepcke.notes.core.sheet.builtInFormat
import io.github.leonardroepcke.notes.core.sheet.columnName
import io.github.leonardroepcke.notes.core.sheet.moveFormula
import io.github.leonardroepcke.notes.core.sheet.normalizeTyped
import io.github.leonardroepcke.notes.core.sheet.parseSpot
import io.github.leonardroepcke.notes.core.sheet.readTyped
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private val files = listOf("budget.xlsx", "budget-openpyxl.xlsx")

class SheetTest {
    private fun at(name: String, sheet: Int = 0) = Address(sheet, requireNotNull(parseSpot(name)))

    private fun open(name: String) = Workbook.open(OfficePackage(fixture(name))).withMissingValues()

    private fun Workbook.value(name: String, sheet: Int = 0) = sheets[sheet].value(at(name).spot)

    private fun Workbook.shown(name: String, sheet: Int = 0, locale: Locale = Locale.GERMANY): String {
        val cell = sheets[sheet][at(name).spot]
        return NumberPrinter(locale).show(cell?.value ?: Value.Empty, styles[cell?.style ?: 0].format)
    }

    private fun Workbook.type(name: String, text: String, sheet: Int = 0) = type(at(name, sheet), text, Locale.GERMANY)

    private fun result(formula: String): Value = open("budget.xlsx").type("A9", "7").type("B9", "=$formula").value("B9")

    @Test
    fun `an unchanged file is saved unchanged`() = files.forEach { name ->
        val source = OfficePackage(fixture(name))
        assertEquals(emptySet<String>(), changedParts(source, saved(Workbook.open(source).toPackage(), "same-$name")))
    }

    @Test
    fun `cells are read with their formats`() {
        val book = open("budget.xlsx")
        assertEquals("12.03.2026", book.shown("B2"))
        assertEquals("129,90 €", book.shown("C2"))
        assertEquals("369,65 €", book.shown("E5"))
        assertEquals("70%", book.shown("B2", 1))
        assertTrue(book.styles[requireNotNull(book.sheets[0][at("A1").spot]).style].bold)
        assertEquals(setOf(SheetLimit.CHARTS, SheetLimit.COMMENTS, SheetLimit.CONDITIONAL_COLORS), book.limits())
    }

    @Test
    fun `a change is calculated through every sheet`() = files.forEach { name ->
        val book = open(name).type("C2", "200").type("E3", "=C3*D3+1")
        assertEquals(name, Value.Number(400.0), book.value("E2"))
        val copy = Workbook.open(saved(book.toPackage(), "edited-$name"))
        assertEquals(name, Value.Number(510.85), copy.value("B1", 1).let { Value.Number(Math.round((it as Value.Number).number * 100) / 100.0) })
        assertEquals(name, Value.Text("high"), copy.value("B3", 1))
        assertEquals(0, book.staleCount)
    }

    @Test
    fun `formulas without a stored result are calculated on opening`() {
        assertEquals(Value.Number(19.95 * 3), open("budget-openpyxl.xlsx").value("E4"))
        assertEquals("70%", open("budget-openpyxl.xlsx").shown("B2", 1))
    }

    @Test
    fun `only the touched parts change`() {
        val source = OfficePackage(fixture("budget.xlsx"))
        val changed = changedParts(source, saved(Workbook.open(source).type("H20", "far away").toPackage(), "far.xlsx"))
        assertEquals(setOf("xl/workbook.xml", "xl/worksheets/sheet1.xml"), changed)
    }

    @Test
    fun `dates and percents get a format`() {
        val book = open("budget.xlsx").type("G1", "24.12.2026").type("G2", "15%")
        val copy = Workbook.open(saved(book.toPackage(), "formats.xlsx"))
        assertEquals("24/12/2026", copy.shown("G1"))
        assertEquals("15%", copy.shown("G2"))
    }

    @Test
    fun `table headings and broken formulas are refused`() {
        val book = open("budget.xlsx")
        assertEquals(Refusal.LOCKED, book.refusal(at("A1", 2), "x"))
        assertEquals(Refusal.FORMULA, book.refusal(at("A9"), "=SUM(A1"))
        assertEquals(null, book.refusal(at("A9"), "=SUMME(A1;B2)"))
    }

    @Test
    fun `circles are marked instead of looping`() {
        val book = open("budget.xlsx").type("A8", "=B8").type("B8", "=A8")
        assertEquals(2, book.staleCount)
    }

    @Test
    fun `a long chain is calculated`() {
        val start = open("budget.xlsx").type("K1", "1")
        val book = (2..1500).fold(start) { book, row -> book.type("K$row", "=K${row - 1}+1") }.type("K1", "2")
        assertEquals(Value.Number(1501.0), book.value("K1500"))
    }

    @Test
    fun `common formulas give the known results`() {
        val expected = mapOf(
            "2+3*4" to 14.0, "-2^2" to 4.0, "50%*4" to 2.0, "SUM(D2:D4;1)" to 10.0, "MITTELWERT(D2:D4)" to 3.0, "RUNDEN(2,345;2)" to 2.35,
            "MOD(-3,5)" to 2.0, "COUNTIF(D:D,\">3\")" to 2.0, "SUMIF(A2:A4,\"T*\",D2:D4)" to 2.0, "SVERWEIS(\"rope\";A2:D4;4;0)" to 4.0,
            "INDEX(D2:D4,MATCH(\"Lamp\",A2:A4,0))" to 3.0, "WENNFEHLER(1/0;9)" to 9.0, "YEAR(B2)" to 2026.0, "SUMPRODUCT(C2:C4,D2:D4)" to 369.65,
            "IF(AND(A9=7,NOT(FALSE)),1,2)" to 1.0, "SUMIFS(D2:D4,D2:D4,\">2\",A2:A4,\"R*\")" to 4.0, "MEDIAN(1,2,10)" to 2.0
        )
        expected.forEach { (formula, wanted) -> assertEquals(formula, wanted, (result(formula) as? Value.Number)?.number ?: Double.NaN, 1e-9) }
        assertEquals(Value.Text("a7"), result("\"a\"&A9"))
        assertEquals(Value.Error("#DIV/0!"), result("1/0"))
        assertEquals(Value.Error("#N/A"), result("VLOOKUP(\"x\",A2:D4,2,FALSE)"))
    }

    @Test
    fun `formulas move with their cell`() {
        assertEquals("B3+\$A\$1*Data!C\$2+SUM(B:B)", moveFormula("A1+\$A\$1*Data!B\$2+SUM(A:A)", 2, 1))
        assertEquals("ROUND(1.5,2)&\"a;b,c\"", normalizeTyped("RUNDEN(1,5;2)&\"a;b,c\""))
        assertEquals(listOf("A", "Z", "AA", "XFD"), listOf(0, 25, 26, 16383).map(::columnName))
    }

    @Test
    fun `numbers are shown like in a spreadsheet`() {
        val printer = NumberPrinter(Locale.US)
        val cases = listOf(
            Triple(1234.5, "#,##0.00", "1,234.50"), Triple(-5.0, "0;(0)", "(5)"), Triple(0.256, "0.0%", "25.6%"), Triple(1e6, "General", "1000000"),
            Triple(0.1 + 0.2, "General", "0.3"), Triple(46093.5, "yyyy-mm-dd hh:mm", "2026-03-12 12:00"), Triple(1.5, "[h]:mm", "36:00"),
            Triple(12.0, "[\$€-407] #,##0", "€ 12"), Triple(46093.0, "d. mmmm yyyy", "12. March 2026"), Triple(0.0, "0;-0;;@", ""),
            Triple(7.0, "000", "007"), Triple(1500.0, "0.0,\"k\"", "1.5k"), Triple(3.0, "General \"kg\"", "3 kg")
        )
        cases.forEach { (number, format, wanted) -> assertEquals(format, wanted, printer.show(Value.Number(number), format)) }
        assertEquals("General", builtInFormat(999))
    }

    @Test
    fun `typed text is understood in both languages`() {
        assertEquals(Value.Number(1234.5), readTyped("1.234,5", Locale.GERMANY).value)
        assertEquals(Value.Number(1234.5), readTyped("1,234.5", Locale.US).value)
        assertEquals(Value.Number(1.5), readTyped("1,5", Locale.US).value)
        assertEquals(Value.Text("0176"), readTyped("0176", Locale.US).value)
        assertEquals(Value.Text("31.02.2026"), readTyped("31.02.2026", Locale.US).value)
    }
}
