import functools
import http.server
import json
import math
import re
import sys
import threading
import time
from pathlib import Path

from device import Device

PACKAGE = "io.github.leonardroepcke.maps"
START = f"am start -W -n {PACKAGE}/.MainActivity"
DRIVES = json.loads(Path("scripts/maps_drives.json").read_text())
Point = tuple[float, float]


class Quiet(http.server.SimpleHTTPRequestHandler):
    def log_message(self, *_: object) -> None:
        return


def serve(folder: Path) -> None:
    regions = [json.loads(path.read_text()) for path in folder.glob("*.json") if path.name != "regions.json"]
    (folder / "regions.json").write_text(json.dumps(regions))
    server = http.server.ThreadingHTTPServer(("127.0.0.1", 8123), functools.partial(Quiet, directory=str(folder)))
    threading.Thread(target=server.serve_forever, daemon=True).start()


def meters(start: Point, end: Point) -> float:
    return math.hypot(end[0] - start[0], (end[1] - start[1]) * math.cos(math.radians(start[0]))) * 111195


def walk(line: list[Point], step: float) -> list[Point]:
    points = [line[0]]
    left = step
    for start, end in zip(line, line[1:]):
        length = meters(start, end)
        done = left
        while done <= length:
            share = done / length
            points.append((start[0] + (end[0] - start[0]) * share, start[1] + (end[1] - start[1]) * share))
            done += step
        left = done - length
    return [*points, line[-1]]


def place(point: Point) -> str:
    return f"cmd location providers set-test-provider-location gps --location {point[0]:.6f},{point[1]:.6f} --accuracy 4"


def drive(device: Device, points: list[Point], pause: float = 0.6) -> None:
    script = "\n".join(f"{place(point)}; sleep {pause}" for point in points)
    local = device.shots / "drive.sh"
    local.write_text(script)
    device.adb("push", str(local), "/data/local/tmp/drive.sh")
    device.shell("sh /data/local/tmp/drive.sh")


def text_of(device: Device, tag: str) -> str:
    for node in re.findall(r"<node [^>]*>", device.screen()):
        if f'resource-id="{tag}"' in node:
            return node.split('text="')[1].split('"')[0]
    return ""


def link(device: Device, uri: str) -> None:
    device.shell(f"am start -W -a android.intent.action.VIEW -d '{uri}' {PACKAGE}")


def notice(device: Device) -> str:
    found = re.search(r"android.title=String \((.*)\)", device.shell(f"dumpsys notification --noredact | grep -A40 'pkg={PACKAGE}'"))
    return found.group(1) if found else ""


def prepare(device: Device, apk: str) -> None:
    device.wait_for_boot()
    device.shell("settings put global hide_error_dialogs 1")
    device.adb("uninstall", PACKAGE)
    print(device.adb("install", apk).decode().strip())
    for permission in ("ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "POST_NOTIFICATIONS"):
        device.shell(f"pm grant {PACKAGE} android.permission.{permission}")
    device.shell("appops set com.android.shell android:mock_location allow")
    device.shell("cmd location providers add-test-provider gps; cmd location providers set-test-provider-enabled gps true")
    device.adb("logcat", "-c")
    device.shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")


def download(device: Device) -> None:
    device.shell(START)
    device.tap("saved")
    device.tap("download-konstanz")
    device.check("Konstanz is downloaded", device.find("delete-konstanz", 60) is not None)
    device.shot("saved")
    device.shell("svc wifi disable; svc data disable; cmd connectivity airplane-mode enable")
    time.sleep(1)
    device.check("the phone is offline", "1 received" not in device.shell("ping -c1 -W1 1.1.1.1"))
    device.tap("back")


def find_places(device: Device) -> None:
    device.tap("search")
    device.shell("input text 'reichenaustr%s37'")
    device.check("an address is found offline", device.find("Reichenaustraße 37") is not None)
    device.shot("search")
    device.tap("found")
    device.check("the place opens", "Reichenaustra" in text_of(device, "spot-name"))
    device.shot("place")
    device.tap("save-pin")
    device.tap("pin-save")
    device.check("a pin is saved", device.find("Edit") is not None)
    device.shell("input keyevent KEYCODE_BACK")


def navigate(device: Device, name: str) -> None:
    route = DRIVES[name]
    line = [tuple(point) for point in route["line"]]
    away = [tuple(point) for point in route["away"]]
    device.shell(place(line[0]))
    link(device, f"moss://maps/show?lat={line[-1][0]}&lon={line[-1][1]}&label=Goal")
    device.shell(place(line[0]))
    device.tap("directions")
    device.tap(f"mode-{route['mode']}")
    device.check(f"{name}: a route is calculated offline", device.find("route-time") is not None)
    device.shot(f"{name}-route")
    device.tap("start")
    device.check(f"{name}: guidance starts", device.find("arrival") is not None)
    points = walk(line, route["step"])
    third = len(points) // 3
    drive(device, points[:third])
    before = text_of(device, "left")
    device.shot(f"{name}-drive")
    device.check(f"{name}: the next turn is shown", device.find("next-distance") is not None)
    drive(device, walk(away, route["step"]))
    time.sleep(1.5)
    log = device.shell("logcat -d -s Maps:I")
    device.check(f"{name}: a new route is found after leaving", "New route: true" in log)
    device.shot(f"{name}-new-route")
    print(name, "left before", before, "after", text_of(device, "left"), re.findall(r"New route.*", log))
    device.adb("logcat", "-c")


def finish_locked(device: Device, name: str) -> None:
    route = DRIVES[name]
    points = walk([tuple(point) for point in route["home"]], route["step"])
    half = len(points) // 2
    device.shell("input keyevent KEYCODE_SLEEP")
    time.sleep(1)
    before = notice(device)
    drive(device, points[:half])
    device.check(f"{name}: guidance goes on with the screen off", notice(device) != before and " · " in notice(device))
    device.shell("input keyevent KEYCODE_WAKEUP")
    time.sleep(1)
    device.check(f"{name}: guidance is shown over the lock screen", device.find("next-distance") is not None)
    device.shot(f"{name}-locked")
    drive(device, points[half:])
    device.check(f"{name}: the arrival is noticed", device.find("arrived") is not None)
    device.shot(f"{name}-arrived")
    device.tap("stop")
    device.shell("wm dismiss-keyguard")
    time.sleep(1)
    device.check(f"{name}: guidance ends", "NavigationService" not in device.shell(f"dumpsys activity services {PACKAGE}"))


def main() -> None:
    device = Device(sys.argv[1], Path("build/shots-maps"))
    serve(Path(sys.argv[2] if len(sys.argv) > 2 else "build/geo/out"))
    prepare(device, "apps/maps/build/outputs/apk/debug/maps-debug.apk")
    download(device)
    find_places(device)
    for name in ("car", "bike"):
        navigate(device, name)
        finish_locked(device, name)
    device.shell("cmd uimode night yes")
    time.sleep(5)
    device.shot("dark")
    crashes = device.shell("logcat -d -b crash")
    device.check("no crashes", PACKAGE not in crashes)
    if device.failures:
        print(crashes[:3000], device.shell("logcat -d -s Maps:*")[-1500:])
    raise SystemExit(len(device.failures))


main()
