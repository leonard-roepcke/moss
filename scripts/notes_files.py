import io
import sys
import zipfile
from datetime import date
from pathlib import Path

import docx
import openpyxl
import pypdf
from docx.shared import Cm
from openpyxl.chart import BarChart, Reference
from openpyxl.comments import Comment
from openpyxl.formatting.rule import CellIsRule
from openpyxl.styles import Font, PatternFill
from openpyxl.worksheet.table import Table
from PIL import Image, ImageDraw
from pypdf.annotations import FreeText
from reportlab.lib.pagesizes import A4
from reportlab.pdfgen import canvas


def picture() -> io.BytesIO:
    image = Image.new("RGB", (480, 200), "#dfe7cf")
    draw = ImageDraw.Draw(image)
    for i, height in enumerate((60, 120, 90, 150)):
        draw.rectangle((60 + i * 100, 180 - height, 120 + i * 100, 180), fill="#5a6b3a")
    stream = io.BytesIO()
    image.save(stream, "PNG")
    stream.seek(0)
    return stream


def make_word(target: Path) -> None:
    document = docx.Document()
    document.sections[0].header.paragraphs[0].text = "Garden club"
    document.add_heading("Trip plan", 0)
    document.add_heading("What we need", 1)
    line = document.add_paragraph("We meet at ")
    line.add_run("nine").bold = True
    line.add_run(" near the ")
    line.add_run("old mill").italic = True
    line.add_run(", rain or shine.")
    for item in ("Water", "Bread", "Map"):
        document.add_paragraph(item, style="List Bullet")
    for item in ("Walk", "Eat"):
        document.add_paragraph(item, style="List Number")
    table = document.add_table(rows=3, cols=3, style="Table Grid")
    for row, texts in enumerate((("Name", "Task", "Euro"), ("Ada", "Tickets", "24"), ("Ben", "Food", "31"))):
        for column, text in enumerate(texts):
            table.cell(row, column).text = text
    document.add_heading("Costs", 2)
    document.add_picture(picture(), width=Cm(8))
    document.add_paragraph("Übrigens: the last bus leaves at 18:40.")
    document.save(target)


def make_sheet(target: Path) -> None:
    book = openpyxl.Workbook()
    sheet = book.active
    sheet.title = "Budget"
    sheet.append(["Item", "Date", "Price", "Count", "Total"])
    rows = [("Tent", date(2026, 3, 12), 129.9, 2), ("Rope", date(2026, 3, 14), 12.5, 4), ("Lamp", date(2026, 4, 2), 19.95, 3)]
    for i, row in enumerate(rows, start=2):
        sheet.append([*row, f"=C{i}*D{i}"])
        sheet.cell(i, 2).number_format = "dd.mm.yyyy"
        sheet.cell(i, 3).number_format = "#,##0.00 €"
        sheet.cell(i, 5).number_format = "#,##0.00 €"
    sheet.append(["Sum", None, None, "=SUM(D2:D4)", "=SUM(E2:E4)"])
    sheet["E5"].number_format = "#,##0.00 €"
    for cell in sheet[1]:
        cell.font = Font(bold=True)
        cell.fill = PatternFill("solid", fgColor="DDE7CF")
    sheet.column_dimensions["B"].width = 14
    sheet.freeze_panes = "A2"
    sheet["A2"].comment = Comment("Ask for a discount", "Test")
    sheet.conditional_formatting.add("E2:E4", CellIsRule(operator="greaterThan", formula=["100"], font=Font(color="9A6110")))
    chart = BarChart()
    chart.add_data(Reference(sheet, min_col=5, min_row=1, max_row=4), titles_from_data=True)
    sheet.add_chart(chart, "G2")
    summary = book.create_sheet("Summary")
    summary["A1"], summary["B1"] = "Total", "=Budget!E5"
    summary["A2"], summary["B2"] = "Share", "=ROUND(Budget!E2/B1,2)"
    summary["B2"].number_format = "0%"
    summary["A3"], summary["B3"] = "Rating", '=IF(B1>300,"high","low")'
    people = book.create_sheet("People")
    for row in (("Name", "Age"), ("Ada", 36), ("Ben", 41)):
        people.append(row)
    people.add_table(Table(displayName="People", ref="A1:B3"))
    book.save(target)


def make_pdf(target: Path) -> None:
    sheet = canvas.Canvas(str(target), pagesize=A4)
    for page in range(1, 5):
        sheet.setFont("Helvetica-Bold", 22)
        sheet.drawString(60, 770, f"Lecture notes, page {page}")
        sheet.setFont("Helvetica", 12)
        for line in range(28):
            sheet.drawString(60, 730 - line * 20, f"{page}.{line + 1}  A graph is connected when every pair of vertices has a path.")
        sheet.showPage()
    sheet.save()


def make_form(target: Path) -> None:
    sheet = canvas.Canvas(str(target), pagesize=A4)
    sheet.setFont("Helvetica-Bold", 20)
    sheet.drawString(60, 770, "Registration")
    sheet.setFont("Helvetica", 12)
    sheet.drawString(60, 720, "Name")
    sheet.acroForm.textfield(name="name", x=160, y=708, width=260, height=26, borderStyle="underlined", forceBorder=True)
    sheet.drawString(60, 670, "Vegetarian")
    sheet.acroForm.checkbox(name="vegetarian", x=160, y=662, size=20, buttonStyle="check")
    sheet.drawString(60, 620, "Day")
    sheet.acroForm.choice(name="day", x=160, y=608, width=140, height=24, options=["Friday", "Saturday"], value="Friday")
    sheet.save()
    writer = pypdf.PdfWriter(clone_from=target)
    note = FreeText(text="Please send back", rect=(320, 560, 500, 590), font_size="12pt", background_color="fff3c4")
    writer.add_annotation(0, note)
    writer.write(target)


def make(folder: Path) -> None:
    folder.mkdir(parents=True, exist_ok=True)
    make_word(folder / "trip.docx")
    make_sheet(folder / "budget.xlsx")
    make_pdf(folder / "lecture.pdf")
    make_form(folder / "form.pdf")


def parts(path: Path) -> dict[str, bytes]:
    with zipfile.ZipFile(path) as package:
        return {name: package.read(name) for name in package.namelist() if not name.endswith("/")}


def changed_parts(before: Path, after: Path) -> list[str]:
    old, new = parts(before), parts(after)
    return sorted(name for name in old.keys() | new.keys() if old.get(name) != new.get(name))


def show(before: Path, after: Path) -> None:
    if after.suffix == ".pdf":
        for i, page in enumerate(pypdf.PdfReader(after).pages):
            print(i, page.rotation, [note.get_object().get("/Subtype") for note in page.get("/Annots", [])], page.extract_text()[:40])
        print({name: field.get("/V") for name, field in (pypdf.PdfReader(after).get_fields() or {}).items()})
        return
    print("changed parts:", changed_parts(before, after))
    if after.suffix == ".docx":
        document = docx.Document(after)
        for paragraph in document.paragraphs:
            print(f"{paragraph.style.name}: {[(run.text, run.bold) for run in paragraph.runs]}")
        print([[cell.text for cell in row.cells] for table in document.tables for row in table.rows])
        return
    book = openpyxl.load_workbook(after)
    values = openpyxl.load_workbook(after, data_only=True)
    for sheet in book:
        print(sheet.title, [[cell.value for cell in row] for row in sheet.iter_rows()])
        print(sheet.title, [[cell.value for cell in row] for row in values[sheet.title].iter_rows()])


if __name__ == "__main__":
    if sys.argv[1] == "make":
        make(Path(sys.argv[2]))
    else:
        show(Path(sys.argv[2]), Path(sys.argv[3]))
