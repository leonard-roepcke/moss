import io
import re
import struct
import sys
import tempfile
import time
import zipfile
import zlib
from pathlib import Path

from device import Device

PACKAGE = "io.github.leonardroepcke.files"
HOME = "/sdcard/Download/moss"
OPEN = f"am start -W -n {PACKAGE}/.MainActivity"


def picture(width: int, height: int) -> bytes:
    def part(kind: bytes, body: bytes) -> bytes:
        return struct.pack(">I", len(body)) + kind + body + struct.pack(">I", zlib.crc32(kind + body))

    rows = b"".join(b"\0" + bytes([90, 107 + row % 100, 58]) * width for row in range(height))
    head = struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + part(b"IHDR", head) + part(b"IDAT", zlib.compress(rows)) + part(b"IEND", b"")


def archive(entries: dict[str, str]) -> bytes:
    memory = io.BytesIO()
    with zipfile.ZipFile(memory, "w") as output:
        for name, text in entries.items():
            output.writestr(name, text)
    return memory.getvalue()


def push(device: Device, name: str, body: bytes) -> None:
    with tempfile.NamedTemporaryFile() as file:
        file.write(body)
        file.flush()
        device.adb("push", file.name, f"{HOME}/{name}")


def exists(device: Device, path: str) -> bool:
    return "yes" in device.shell(f"[ -e '{path}' ] && echo yes")


def eventually(check, seconds: float = 6) -> bool:
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        if check():
            return True
        time.sleep(0.2)
    return False


def hold(device: Device, wanted: str) -> None:
    spot = device.find(wanted)
    if spot is None:
        device.check(f"found {wanted}", False)
        return
    device.shell(f"input swipe {spot[0]} {spot[1]} {spot[0]} {spot[1]} 700")
    time.sleep(0.3)


def show(device: Device, path: str) -> None:
    device.shell(f"am start -W -a android.intent.action.VIEW -d 'moss://files/show?path={path}' {PACKAGE}")
    time.sleep(0.4)


def prepare(device: Device, apk: str) -> None:
    device.shell("settings put global hide_error_dialogs 1")
    device.adb("uninstall", PACKAGE)
    print(device.adb("install", apk).decode().strip())
    device.shell(f"rm -rf {HOME} /sdcard/.moss-trash; mkdir -p {HOME}/source {HOME}/target {HOME}/many")
    device.shell(f"cd {HOME}/many && seq -f 'file %g.txt' 1 1000 | tr '\\n' '\\0' | xargs -0 touch")
    device.shell(f"cd {HOME} && echo hello > source/letter.txt && echo old > target/letter.txt && echo note > plan.md && echo x > .secret")
    push(device, "photo.png", picture(800, 600))
    push(device, "good.zip", archive({"unpacked/one.txt": "one", "unpacked/two.txt": "two"}))
    push(device, "evil.zip", archive({"ok.txt": "ok", "../../escaped.txt": "evil"}))
    device.adb("logcat", "-c")
    device.shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")


def test_access(device: Device) -> None:
    device.shell(OPEN)
    device.check("without access the app explains itself", device.find("allow") is not None and device.find("choose") is not None)
    device.shot("access")
    device.shell(f"appops set {PACKAGE} MANAGE_EXTERNAL_STORAGE allow")
    device.shell(f"am force-stop {PACKAGE}")
    print(re.findall(r"TotalTime: \d+", device.shell(OPEN)))
    device.check("recent files appear", device.find("row-photo.png", 12) is not None or device.find("Recent") is not None)
    device.shot("home")


def test_folder(device: Device) -> None:
    show(device, "/storage/emulated/0/Download/moss")
    device.check("a link opens a folder", device.find("row-source") is not None)
    device.check("hidden files stay hidden", "row-.secret" not in device.screen())
    device.shot("folder")
    device.tap("row-many")
    device.check("1,000 files open", device.find("row-file 1.txt") is not None)
    device.shot("many")
    device.shell("input keyevent KEYCODE_BACK")


def test_move(device: Device) -> None:
    device.tap("row-source")
    hold(device, "row-letter.txt")
    device.shot("selection")
    device.tap("move")
    device.shell("input keyevent KEYCODE_BACK")
    device.tap("row-target")
    device.tap("put-down")
    device.check("a conflict asks", device.find("Keep both") is not None)
    device.shot("conflict")
    device.tap("Keep both")
    both = eventually(lambda: exists(device, f"{HOME}/target/letter (2).txt"))
    device.check("both files are kept", both and "old" in device.shell(f"cat {HOME}/target/letter.txt"))
    device.check("the source is gone", not exists(device, f"{HOME}/source/letter.txt"))


def test_trash(device: Device) -> None:
    hold(device, "row-letter.txt")
    device.tap("delete")
    device.shot("deleted")
    device.check("delete works", eventually(lambda: not exists(device, f"{HOME}/target/letter.txt")))
    device.tap("Undo")
    device.check("undo brings it back", eventually(lambda: exists(device, f"{HOME}/target/letter.txt")))
    device.shell("input keyevent KEYCODE_BACK")


def test_archives(device: Device) -> None:
    device.tap("row-good.zip")
    device.tap("Unzip")
    device.check("unzip works", eventually(lambda: exists(device, f"{HOME}/unpacked/two.txt")))
    device.tap("row-evil.zip")
    device.tap("Unzip")
    device.check("an unsafe zip is refused", device.find("Not everything worked") is not None)
    device.shot("unsafe")
    device.tap("OK")
    device.check("nothing escaped", not exists(device, "/sdcard/escaped.txt") and not exists(device, "/sdcard/Download/escaped.txt"))


def test_rename(device: Device) -> None:
    hold(device, "row-source")
    device.tap("more")
    device.tap("rename")
    device.shell("input text Source")
    device.tap("dialog-Rename")
    device.check("changing only the case works", eventually(lambda: "Source" in device.shell(f"ls {HOME}").split()))


def test_search(device: Device) -> None:
    device.tap("search")
    device.shell("input text letter")
    device.check("search finds a file", device.find("row-letter (2).txt") is not None)
    device.shot("search")


def main() -> None:
    device = Device(sys.argv[1], Path("build/shots-files"))
    apk = sys.argv[2] if len(sys.argv) > 2 else "apps/files/build/outputs/apk/debug/files-debug.apk"
    device.wait_for_boot()
    prepare(device, apk)
    for test in (test_access, test_folder, test_move, test_trash, test_archives, test_rename, test_search):
        test(device)
    crashes = device.shell("logcat -d -b crash")
    device.check("no crashes", PACKAGE not in crashes)
    if PACKAGE in crashes:
        print(crashes[:3000])
    raise SystemExit(len(device.failures))


if __name__ == "__main__":
    main()
