import base64
import re
import sys
import tempfile
import time
import zipfile
from pathlib import Path

from device import Device

PACKAGE = "io.github.leonardroepcke.notes"
ACTIVITY = f"{PACKAGE}/.MainActivity"
OPEN = f"am start -W -n {ACTIVITY}"
RESOURCES = Path("apps/notes/src/test/resources")
WORD = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
SHEET = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"


class Notes(Device):
    def texts(self) -> list[str]:
        return re.findall(r'text="([^"]+)"', self.screen())

    def sees(self, wanted: str, tries: int = 8) -> bool:
        for _ in range(tries):
            if any(wanted in text for text in self.texts()):
                return True
            time.sleep(0.4)
        return False

    def bounds(self, wanted: str) -> list[int]:
        for _ in range(8):
            for node in re.findall(r"<node [^>]*>", self.screen()):
                if f'resource-id="{wanted}"' in node:
                    return list(map(int, re.findall(r"\d+", node.split('bounds="')[1].split('"')[0])))
            time.sleep(0.4)
        self.check(f"found {wanted}", False)
        return [0, 0, 1000, 1000]

    def write(self, text: str) -> None:
        self.shell("input text '" + text.replace(" ", "%s") + "'")
        time.sleep(0.5)

    def press(self, *keys: str) -> None:
        for key in keys:
            self.shell(f"input keyevent KEYCODE_{key}")
        time.sleep(0.4)

    def await_keyboard(self) -> None:
        for _ in range(25):
            if "mInputShown=true" in self.shell("dumpsys input_method | grep mInputShown"):
                time.sleep(1)
                return
            time.sleep(0.4)
        self.check("the keyboard opens", False)

    def hide_keyboard(self) -> None:
        for _ in range(4):
            if "mInputShown=true" in self.shell("dumpsys input_method | grep mInputShown"):
                self.press("BACK")
                return
            time.sleep(0.4)

    def put(self, name: str, mime: str) -> str:
        self.adb("push", str(RESOURCES / name), f"/sdcard/Download/{name}")
        self.shell(f"content call --method scan_file --uri content://media --arg /sdcard/Download/{name}")
        found = self.shell(f"content query --uri content://media/external/file --projection _id --where \"_display_name='{name}'\"")
        numbers = re.findall(r"_id=(\d+)", found)
        self.check(f"{name} is on the device", bool(numbers))
        return f"content://media/external/file/{numbers[-1]}" if numbers else ""

    def view(self, uri: str, mime: str) -> None:
        self.shell(f"am start -W -a android.intent.action.VIEW -d '{uri}' -t '{mime}' --grant-read-uri-permission --grant-write-uri-permission -n {ACTIVITY}")
        time.sleep(1)

    def private(self, path: str) -> bytes:
        return base64.b64decode(self.shell(f"run-as {PACKAGE} base64 {path}"))


def part(content: bytes, name: str) -> str:
    with tempfile.NamedTemporaryFile(suffix=".zip") as file:
        file.write(content)
        file.flush()
        with zipfile.ZipFile(file.name) as package:
            return package.read(name).decode()


def test_note(device: Notes) -> None:
    device.tap("new-note")
    device.await_keyboard()
    device.write("Shopping26")
    device.press("ENTER")
    device.tap("task")
    device.write("milk")
    device.press("ENTER")
    device.write("bread")
    device.hide_keyboard()
    left, top, _, _ = device.bounds("editor")
    density = int(re.findall(r"\d+", device.shell("wm density"))[-1]) / 160
    device.shell(f"input tap {left + int(10 * density)} {top + int((8 + 26 + 12) * density)}")
    time.sleep(0.8)
    device.shot("note")
    device.tap("back")
    time.sleep(1)
    stored = device.private("files/notes/Shopping26.md").decode()
    device.check("a checklist is stored as Markdown", stored == "Shopping26\n- [x] milk\n- [ ] bread")
    device.check("the list shows the note", device.sees("milk bread"))
    device.shell(f"am force-stop {PACKAGE}")
    print(re.findall(r"TotalTime: \d+", device.shell(OPEN)))
    device.check("the note survives the app being killed", device.sees("Shopping26"))


def test_foreign_name(device: Notes) -> None:
    device.shell(f"am force-stop {PACKAGE}")
    device.shell(f"run-as {PACKAGE} sh -c 'echo Written_elsewhere > files/notes/laptop.md'")
    device.shell(OPEN)
    device.tap("Written_elsewhere")
    device.tap("editor")
    device.write("x")
    device.hide_keyboard()
    device.tap("back")
    time.sleep(1)
    names = device.shell(f"run-as {PACKAGE} ls files/notes").split()
    device.check("a note made by another app keeps its file name", "laptop.md" in names)


def test_delete(device: Notes) -> None:
    device.shell(f"am start -W -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT 'Shared_text' -n {ACTIVITY}")
    device.check("shared text becomes a note", device.sees("Shared_text"))
    device.tap("more")
    device.tap("Delete")
    device.tap("Undo")
    device.check("delete can be undone", device.sees("Shared_text"))
    device.shell(f"am start -W -a android.intent.action.VIEW -d 'moss://notes/new?text=Offered' -n {ACTIVITY}")
    device.check("a link only fills in the note", device.find("save-note") is not None and "Offered" not in device.shell(f"run-as {PACKAGE} ls files/notes"))
    device.tap("back")
    device.tap("search")
    device.write("bread")
    device.check("search looks into notes", device.sees("Shopping26") and not any("Shared" in text for text in device.texts()))
    device.tap("clear-search")
    device.hide_keyboard()


def test_word(device: Notes) -> None:
    device.view(device.put("trip.docx", WORD), WORD)
    device.check("Word text is shown", device.sees("We meet at nine"))
    device.check("the app says what it cannot show", device.sees("headers and footers"))
    device.tap("Bread")
    device.press("MOVE_END")
    device.write(" and jam")
    device.press("ENTER")
    device.write("Cheese")
    device.shot("word")
    time.sleep(2)
    device.hide_keyboard()
    device.tap("back")
    time.sleep(2)
    text = part(device.adb("exec-out", "cat", "/sdcard/Download/trip.docx"), "word/document.xml")
    device.check("Word changes are in the original file", "Bread and jam" in text and "Cheese" in text and "headerReference" in text)


def test_sheet(device: Notes) -> None:
    device.view(device.put("budget.xlsx", SHEET), SHEET)
    device.check("the sheet opens", device.find("grid") is not None)
    left, top, _, _ = device.bounds("grid")
    density = int(re.findall(r"\d+", device.shell("wm density"))[-1]) / 160
    device.shell(f"input tap {left + int(80 * density)} {top + int((26 + 30 * 8 + 15) * density)}")
    device.tap("cell")
    device.write("=SUM(D2:D4)*2")
    device.tap("enter")
    time.sleep(1)
    device.shot("sheet")
    device.tap("sheet-1")
    device.shot("sheet-2")
    device.hide_keyboard()
    device.tap("back")
    time.sleep(2)
    text = part(device.adb("exec-out", "cat", "/sdcard/Download/budget.xlsx"), "xl/worksheets/sheet1.xml")
    device.check("a formula is calculated and saved", "<f>SUM(D2:D4)*2</f><v>18</v>" in text)


def test_pdf(device: Notes) -> None:
    device.view(device.put("lecture.pdf", "application/pdf"), "application/pdf")
    device.check("the PDF opens", device.sees("1 / 4"))
    device.tap("edit-pdf")
    device.tap("pen")
    left, top, right, _ = device.bounds("pdf")
    device.shell(f"input swipe {left + 200} {top + 500} {right - 300} {top + 700} 300")
    device.tap("highlighter")
    device.shell(f"input swipe {left + 150} {top + 330} {right - 300} {top + 335} 300")
    device.tap("text-note")
    device.shell(f"input tap {left + 300} {top + 900}")
    device.sees("Write a note")
    device.write("Ask again")
    device.tap("Done")
    device.shot("pdf")
    device.tap("more")
    device.tap("Rotate page 1")
    time.sleep(3)
    device.shot("pdf-turned")
    device.tap("back")
    time.sleep(3)
    content = device.adb("exec-out", "cat", "/sdcard/Download/lecture.pdf")
    Path("build/shots/lecture.pdf").write_bytes(content)
    device.check("notes are saved in the PDF", content.startswith(b"%PDF") and content.count(b"moss-") >= 1 or b"ObjStm" in content)


def main() -> None:
    device = Notes(sys.argv[1], Path("build/shots"))
    apk = sys.argv[2] if len(sys.argv) > 2 else "apps/notes/build/outputs/apk/debug/notes-debug.apk"
    device.wait_for_boot()
    device.shell("settings put global hide_error_dialogs 1; settings put secure show_ime_with_hard_keyboard 0")
    device.adb("uninstall", PACKAGE)
    print(device.adb("install", apk).decode().strip())
    device.adb("logcat", "-c")
    device.shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
    print(re.findall(r"TotalTime: \d+", device.shell(OPEN)))
    test_note(device)
    test_foreign_name(device)
    test_delete(device)
    test_word(device)
    test_sheet(device)
    test_pdf(device)
    device.shot("list")
    device.shell("cmd uimode night yes")
    time.sleep(1)
    device.shot("list-dark")
    device.tap("trip")
    time.sleep(1)
    device.shot("word-dark")
    crashes = device.shell("logcat -d -b crash")
    device.check("no crashes", PACKAGE not in crashes)
    if PACKAGE in crashes:
        print(crashes[:4000])
    raise SystemExit(len(device.failures))


main()
