import argparse
import functools
import http.server
import json
import math
import re
import subprocess
import threading
import time
from collections.abc import Callable
from pathlib import Path

from device import ADB, Device

PACKAGE = "io.github.leonardroepcke.maps"
START = f"am start -W -n {PACKAGE}/.MainActivity"
DRIVES = json.loads(Path("scripts/maps_drives.json").read_text())
APKS = "apps/maps/build/outputs/apk"
SPEECH = "com.google.android.tts"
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


def install(device: Device, apk: str) -> None:
    result = subprocess.run([ADB, "-s", device.serial, "install", "-r", apk], capture_output=True, text=True, timeout=180, check=False)
    done = result.stdout + result.stderr
    device.check(f"{Path(apk).name} is installed", "Success" in done)
    if "Success" not in done:
        raise SystemExit(done)


def prepare(device: Device, apk: str) -> None:
    device.wait_for_boot()
    device.shell("settings put global hide_error_dialogs 1")
    device.adb("uninstall", PACKAGE)
    install(device, apk)
    for permission in ("ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "POST_NOTIFICATIONS"):
        device.shell(f"pm grant {PACKAGE} android.permission.{permission}")
    device.shell("appops set com.android.shell android:mock_location allow")
    device.shell("cmd location providers add-test-provider gps; cmd location providers set-test-provider-enabled gps true")
    device.adb("logcat", "-c")
    device.shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")


def internet(device: Device, on: bool) -> None:
    wanted = "enable" if on else "disable"
    device.shell(f"svc wifi {wanted}; svc data {wanted}; cmd connectivity airplane-mode {'disable' if on else 'enable'}")
    for _ in range(40):
        if ("1 received" in device.shell("ping -c1 -W1 1.1.1.1")) == on:
            return
        time.sleep(1)


def download(device: Device) -> None:
    device.shell(START)
    device.tap("saved")
    device.tap("download-konstanz")
    device.check("Konstanz is downloaded", device.find("delete-konstanz", 60) is not None)
    device.shot("saved")
    internet(device, False)
    device.check("the phone is offline", "1 received" not in device.shell("ping -c1 -W1 1.1.1.1"))


def use_release(device: Device, apk: str) -> None:
    install(device, apk)
    device.shell(f"am force-stop {PACKAGE}")
    device.shell(START)
    device.tap("saved")
    device.check("the minified release keeps the region", device.find("delete-konstanz") is not None)
    device.tap("back")
    starts = []
    for _ in range(3):
        device.shell(f"am force-stop {PACKAGE}")
        starts += re.findall(r"TotalTime: (\d+)", device.shell(START))
    print("cold starts in ms", starts)


def home(device: Device) -> None:
    device.shell(START)
    for _ in range(5):
        if device.find("search", 1) and not device.find("spot-card", 1):
            return
        device.shell("input keyevent KEYCODE_BACK")
        time.sleep(0.5)


def type_fast(device: Device) -> None:
    device.tap("search")
    for word in ("reichenaustr", "universitaet", "hafenstrasse"):
        device.shell(f"input text '{word}'")
        time.sleep(1)
        typed = text_of(device, "query")
        device.check(f"every letter of {word} is kept", typed == word)
        device.shell("input keyevent " + " ".join(["KEYCODE_DEL"] * (len(typed) + 1)))
    home(device)


def save_place(device: Device, query: str, name: str) -> None:
    device.tap("search")
    device.shell(f"input text '{query}'")
    device.check(f"{name} is found offline", device.find(name) is not None)
    device.shot("search")
    device.tap("found")
    device.check(f"{name} opens", name in text_of(device, "spot-name"))
    device.tap("save-pin")
    device.shot("pin-editor")
    device.tap("pin-save")
    device.check(f"{name} is saved as a pin", device.find("Edit") is not None)
    device.shot("place")
    home(device)


def pin_to_pin(device: Device) -> None:
    device.tap("saved")
    device.tap("pin-1")
    device.tap("directions")
    device.tap("plan-from")
    device.tap("pick-pin-2")
    device.tap("mode-FOOT")
    device.check("a route from pin to pin is calculated offline", device.find("route-time") is not None)
    device.tap("steps")
    device.check("the steps are listed", device.find("step-list") is not None)
    device.shot("steps")
    home(device)


def links(device: Device) -> None:
    link(device, "geo:47.6634,9.1759?q=47.6634,9.1759(Minster)")
    device.check("a geo link opens a place", "Minster" in text_of(device, "spot-name"))
    link(device, "moss://maps/show?query=Hafenstrasse")
    device.check("a search link fills in the search", text_of(device, "query") == "Hafenstrasse")
    home(device)
    device.shell(place(DRIVES["car"]["line"][0]))
    link(device, "moss://maps/show?lat=47.7819&lon=9.6127&label=Ravensburg")
    device.shell(place(DRIVES["car"]["line"][0]))
    device.tap("directions")
    device.check("outside the region the app asks first", device.find("route-online") is not None)
    device.shot("outside")


def voice(device: Device) -> None:
    device.shell(place(DRIVES["car"]["line"][0]))
    link(device, "moss://maps/show?lat=47.6634&lon=9.1759&label=Minster")
    device.tap("directions")
    device.tap("start")
    device.find("arrival")
    device.check("the voice is off at first", "Turn voice on" in device.screen())
    device.shell(f"pm disable-user --user 0 {SPEECH}")
    device.tap("voice")
    device.check("a missing voice is explained", device.find("voice-missing") is not None)
    device.shot("voice-missing")
    device.tap("voice-close")
    device.shell(f"pm enable {SPEECH}")
    device.adb("logcat", "-c")
    device.tap("voice")
    time.sleep(4)
    drive(device, walk([tuple(point) for point in DRIVES["car"]["line"]], 14)[:12])
    device.check("directions are spoken", "Speaking" in device.shell("logcat -d -s Maps:I"))
    device.tap("voice")
    device.tap("stop")


def online(device: Device) -> None:
    internet(device, True)
    link(device, "moss://maps/show?lat=47.7819&lon=9.6127&label=Ravensburg")
    device.tap("directions")
    device.tap("mode-CAR")
    device.tap("route-online")
    device.check("a route outside is calculated online", device.find("route-time", 20) is not None)
    device.shot("online-route")
    device.tap("save-route")
    home(device)
    device.tap("saved")
    device.check("the route is saved", wait_until(lambda: saved(device.screen()), 90))
    device.shot("saved-route")
    internet(device, False)
    device.tap("trip-1")
    device.check("the saved route opens offline", device.find("route-time") is not None)
    time.sleep(3)
    device.shot("saved-route-offline")
    internet(device, True)
    link(device, "moss://maps/show?query=Marienplatz%20Muenchen")
    device.tap("search-online")
    device.check("a place is found online", wait_until(lambda: "nchen" in device.screen().replace("Muenchen", ""), 20))
    device.shot("search-online")
    home(device)
    internet(device, False)


def saved(screen: str) -> bool:
    return "Ravensburg" in screen and "ProgressBar" not in screen and "Not complete" not in screen


def wait_until(ready: Callable[[], bool], seconds: int) -> bool:
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        if ready():
            return True
        time.sleep(0.5)
    return False


def night(device: Device) -> None:
    for name, mode in (("dark", "yes"), ("light", "no")):
        device.shell(f"cmd uimode night {mode}")
        link(device, "moss://maps/show?lat=47.6634&lon=9.1759&label=Minster")
        time.sleep(5)
        device.shot(name)
        corner = device.adb("exec-out", "screencap")
        device.check(f"the map is drawn in {name}", len(set(corner[len(corner) // 3 : len(corner) // 2 : 4001])) > 8)
        device.tap("saved")
        device.shot(f"saved-{name}")
        device.tap("back")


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
    wanted = argparse.ArgumentParser()
    wanted.add_argument("serial")
    wanted.add_argument("--data", type=Path, default=Path("build/geo/out"))
    wanted.add_argument("--full", action="store_true")
    options = wanted.parse_args()
    device = Device(options.serial, Path("build/shots-maps"))
    serve(options.data)
    prepare(device, f"{APKS}/debug/maps-debug.apk")
    download(device)
    use_release(device, f"{APKS}/release/maps-release.apk")
    type_fast(device)
    save_place(device, "reichenaustrasse%s37", "Reichenaustraße 37")
    save_place(device, "hafenstrasse%s6", "Hafenstraße 6")
    pin_to_pin(device)
    links(device)
    voice(device)
    for name in ("car", "bike") if options.full else ("car",):
        navigate(device, name)
        finish_locked(device, name)
    if options.full:
        online(device)
    night(device)
    crashes = device.shell("logcat -d -b crash")
    device.check("no crashes", PACKAGE not in crashes)
    if device.failures:
        print(crashes[:3000], re.findall(r"[IW] Maps *: [^\t].*", device.shell("logcat -d -s Maps:*"))[-15:])
        print("failed:", device.failures)
    raise SystemExit(len(device.failures))


main()
