import re
import struct
import subprocess
import sys
import tempfile
import time
from pathlib import Path

from device import ADB, Device

PACKAGE = "io.github.leonardroepcke.gallery"
OPEN = f"am start -W -n {PACKAGE}/.MainActivity"
FOLDER = "/sdcard/DCIM/MossTest"
NEWEST = 1_798_000_000
ROOT = Path(__file__).resolve().parent.parent


def ffmpeg(*args: str) -> None:
    subprocess.run(["ffmpeg", "-v", "error", "-y", *args], check=True)


def rationals(value: float) -> bytes:
    degrees = int(value)
    minutes = int((value - degrees) * 60)
    seconds = round(((value - degrees) * 60 - minutes) * 60 * 100)
    return struct.pack("<6I", degrees, 1, minutes, 1, seconds, 100)


def with_exif(jpeg: bytes, turn: int, latitude: float, longitude: float) -> bytes:
    model = b"Moss test camera\0"
    first = 8 + 2 + 3 * 12 + 4
    gps = first + len(model) + 1
    data = gps + 2 + 4 * 12 + 4
    tiff = struct.pack("<2sHI", b"II", 42, 8) + struct.pack("<H", 3)
    tiff += struct.pack("<HHII", 0x0110, 2, len(model), first)
    tiff += struct.pack("<HHIHH", 0x0112, 3, 1, turn, 0)
    tiff += struct.pack("<HHII", 0x8825, 4, 1, gps) + struct.pack("<I", 0) + model + b"\0"
    tiff += struct.pack("<H", 4) + struct.pack("<HHI4s", 1, 2, 2, b"N\0\0\0") + struct.pack("<HHII", 2, 5, 3, data)
    tiff += struct.pack("<HHI4s", 3, 2, 2, b"E\0\0\0") + struct.pack("<HHII", 4, 5, 3, data + 24) + struct.pack("<I", 0)
    tiff += rationals(latitude) + rationals(longitude)
    body = b"Exif\0\0" + tiff
    return jpeg[:2] + b"\xff\xe1" + struct.pack(">H", len(body) + 2) + body + jpeg[2:]


def make_pictures(folder: Path) -> None:
    ffmpeg("-f", "lavfi", "-i", "testsrc2=size=4000x3000", "-frames:v", "1", "-q:v", "4", str(folder / "a.jpg"))
    (folder / "a.jpg").write_bytes(with_exif((folder / "a.jpg").read_bytes(), 6, 47.6603, 9.1758))
    ffmpeg("-f", "lavfi", "-i", "testsrc2=size=1280x720:rate=30:duration=20", "-pix_fmt", "yuv420p", str(folder / "b.mp4"))
    ffmpeg("-f", "lavfi", "-i", "gradients=size=1200x900:speed=0.0001:seed=5", "-frames:v", "3", str(folder / "c%d.jpg"))
    ffmpeg("-f", "lavfi", "-i", "mandelbrot=size=600x450:rate=2:end_pts=60", "-vf", "hue=H=0.3*n", "-frames:v", "45", str(folder / "d%02d.jpg"))
    moment = NEWEST
    for i, file in enumerate(sorted(folder.iterdir())):
        moment -= 1 if file.name[0] == "c" else 15_000
        subprocess.run(["touch", "-d", f"@{moment}", str(file)], check=True)


def push(device: Device, folder: Path) -> None:
    device.shell(f"rm -rf {FOLDER}; mkdir -p {FOLDER}")
    archive = subprocess.run(["tar", "-C", str(folder), "-c", "."], capture_output=True, check=True).stdout
    subprocess.run([ADB, "-s", device.serial, "exec-in", f"tar -x -C {FOLDER}"], input=archive, check=True)
    device.shell("content call --uri content://media --method scan_volume --arg external_primary")


def shows(device: Device, expected: str) -> bool:
    found = None
    for _ in range(10):
        found = re.search(r'content-desc="(\d+ pictures?)"', device.screen())
        if found and found.group(1) == expected:
            return True
        time.sleep(0.5)
    print("      wanted", expected, "but saw", found and found.group(1))
    return False


def hold_and_drag(device: Device, start: tuple[int, int], end: tuple[int, int]) -> None:
    steps = "; ".join(
        f"input motionevent MOVE {start[0] + (end[0] - start[0]) * i // 5} {start[1] + (end[1] - start[1]) * i // 5}" for i in range(1, 6)
    )
    device.shell(f"input motionevent DOWN {start[0]} {start[1]}; sleep 0.8; {steps}; input motionevent UP {end[0]} {end[1]}")
    time.sleep(0.4)


def back(device: Device) -> None:
    device.shell("input keyevent KEYCODE_BACK")
    time.sleep(0.5)


def wait_for_boot(device: Device) -> None:
    for _ in range(4):
        try:
            return device.wait_for_boot()
        except (SystemExit, subprocess.TimeoutExpired):
            print("still booting", flush=True)
    raise SystemExit("the device did not boot")


def prepare(device: Device) -> None:
    wait_for_boot(device)
    device.shell("settings put global hide_error_dialogs 1; input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; cmd uimode night no; settings put secure key_repeat_enabled 0")
    device.adb("uninstall", PACKAGE)
    apk = sys.argv[2] if len(sys.argv) > 2 else ROOT / "apps/gallery/build/outputs/apk/debug/gallery-debug.apk"
    print(device.adb("install", str(apk)).decode().strip())
    device.adb("logcat", "-c")
    with tempfile.TemporaryDirectory() as folder:
        make_pictures(Path(folder))
        push(device, Path(folder))


def test_access(device: Device) -> None:
    device.shell(OPEN)
    device.check("it explains itself without access", device.find("allow") is not None)
    device.shell(f"pm grant {PACKAGE} android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
    device.shell(f"am force-stop {PACKAGE}; {OPEN}")
    device.check("chosen pictures only shows a notice", device.find("choose-more") is not None)
    for name in ("READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "ACCESS_MEDIA_LOCATION"):
        device.shell(f"pm grant {PACKAGE} android.permission.{name}")
    print(re.findall(r"TotalTime: \d+", device.shell(f"am force-stop {PACKAGE}; {OPEN}")))
    time.sleep(1.5)
    device.check("all pictures are listed", shows(device, "50 pictures"))
    device.shot("grid-light")


def test_viewer(device: Device) -> None:
    device.shell("input tap 130 420")
    time.sleep(1.2)
    device.shot("viewer-light")
    device.shell("input swipe 900 1200 150 1200 250")
    device.check("swiping shows the next picture", device.find("play", 15) is not None)
    device.shell("input swipe 150 1200 900 1200 250")
    time.sleep(1.5)
    device.shell("input tap 540 1200 & sleep 0.08; input tap 540 1200")
    time.sleep(1.5)
    device.shot("viewer-zoomed")
    back(device)
    device.shell("input tap 130 420")
    device.tap("more")
    device.tap("details-entry")
    time.sleep(1)
    screen = device.screen()
    device.check("details show camera and place", "Moss test camera" in screen and "47.66" in screen)
    device.shot("details")
    back(device)
    time.sleep(1.5)
    device.shell("input swipe 900 1200 150 1200 250")
    device.check("swiping works after closing the details", device.find("play", 15) is not None)
    button = device.find("play") or (0, 0)
    device.shell(f"input tap {button[0]} {button[1]}; sleep 4")
    device.shot("video")
    device.shell(f"input tap {button[0]} {button[1]}; sleep 1")
    device.check("the video plays and pauses", re.search(r'text="0:(0[1-9]|1\d) / 0:20"', device.screen()) is not None)
    device.tap("favourite")
    back(device)


def test_groups(device: Device) -> None:
    device.tap("more")
    device.tap("series")
    time.sleep(1)
    device.check("similar shots become one", shows(device, "48 pictures"))
    device.shot("grouped")
    device.tap("more")
    device.tap("series")
    hold_and_drag(device, (130, 1100), (680, 1100))
    device.check("dragging selects three", 'text="3"' in device.screen())
    device.shot("selecting")
    device.tap("album")
    device.tap("new-album-row")
    device.shell("input text Trip")
    device.tap("Save")
    device.shell("input tap 130 1100; sleep 0.7")
    back(device)
    hold_and_drag(device, (130, 1100), (410, 1100))
    device.tap("hide")
    device.check("hidden pictures leave the main view", shows(device, "48 pictures"))
    stored = device.shell("content query --uri content://media/external/images/media --projection _display_name")
    device.check("hiding changes no file", all(f"d{i:02d}.jpg" in stored for i in range(1, 46)))
    device.tap("tab-1")
    device.tap("album-Trip")
    device.check("the album holds three", shows(device, "3 pictures"))
    back(device)
    device.shot("albums-light")


def test_trash(device: Device) -> None:
    device.tap("tab-0")
    hold_and_drag(device, (680, 1100), (681, 1100))
    device.tap("delete")
    device.check("the system asks before deleting", device.find("Allow") is not None)
    device.shot("delete-question")
    device.tap("Deny")
    device.check("refusing keeps the picture", shows(device, "48 pictures"))
    hold_and_drag(device, (680, 1100), (681, 1100))
    device.tap("delete")
    device.tap("Allow")
    time.sleep(1)
    device.check("a deleted picture disappears", shows(device, "47 pictures"))
    device.tap("Undo")
    device.tap("Allow")
    time.sleep(2)
    device.check("undo brings it back", shows(device, "48 pictures"))


def test_search_and_pick(device: Device) -> None:
    device.shell('am start -W -a android.intent.action.VIEW -d "moss://gallery/show?query=video"')
    time.sleep(1)
    device.check("search finds the video", shows(device, "1 picture"))
    device.shell("am start -W -a android.intent.action.GET_CONTENT -t 'image/*' --ez android.intent.extra.ALLOW_MULTIPLE true " + PACKAGE)
    time.sleep(1)
    device.check("other apps can pick", device.find("add") is not None and shows(device, "47 pictures"))
    back(device)
    device.shell("cmd uimode night yes")
    device.shell(f"am force-stop {PACKAGE}; {OPEN}")
    time.sleep(1)
    device.check("albums and hiding survive a restart", shows(device, "48 pictures"))
    device.shot("grid-dark")
    device.tap("tab-1")
    device.shot("albums-dark")
    device.shell("cmd uimode night no")


def main() -> None:
    device = Device(sys.argv[1], ROOT / "build/shots")
    prepare(device)
    test_access(device)
    test_viewer(device)
    test_groups(device)
    test_trash(device)
    test_search_and_pick(device)
    crashes = device.shell("logcat -d -b crash")
    device.check("no crashes", PACKAGE not in crashes)
    if PACKAGE in crashes:
        print(crashes[:4000])
    raise SystemExit(len(device.failures))


if __name__ == "__main__":
    main()
