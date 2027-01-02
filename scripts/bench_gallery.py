import re
import sys
import time
from pathlib import Path

from device import Device
from test_gallery import OPEN, PACKAGE, ROOT, wait_for_boot

FOLDER = "/sdcard/DCIM/Many"
PREFERENCES = f"/data/data/{PACKAGE}/shared_prefs/settings.xml"
COLUMNS = {1: 4, 3: 9, 6: 30}


def push_archive(device: Device, archive: Path) -> None:
    device.shell(f"mkdir -p {FOLDER}")
    device.adb("push", str(archive), "/data/local/tmp/many.tar")
    device.shell(f"tar -x -f /data/local/tmp/many.tar -C {FOLDER}; rm /data/local/tmp/many.tar")
    device.shell("nohup content call --uri content://media --method scan_volume --arg external_primary >/dev/null 2>&1 &")


def wait_until_prepared(device: Device) -> None:
    for _ in range(120):
        device.shell(f"cmd jobscheduler run -f {PACKAGE} 1")
        time.sleep(10)
        lines = re.findall(r"Prepared (\d+) of (\d+) pictures in (\d+) ms", device.shell("logcat -d -s Gallery"))
        print(lines[-1:], flush=True)
        if lines and lines[-1][1] == "0":
            return


def ui_times(device: Device) -> list[float]:
    table = device.shell(f"dumpsys gfxinfo {PACKAGE} framestats").split("---PROFILEDATA---")
    rows = [row.split(",") for row in table[1].strip().splitlines()] if len(table) > 1 else []
    if not rows:
        return []
    begin, end = rows[0].index("HandleInputStart"), rows[0].index("SyncQueued")
    return [(int(row[end]) - int(row[begin])) / 1e6 for row in rows[1:] if row[0] == "0"]


def pinch(device: Device, start: int, end: int) -> None:
    nodes = device.shell("getevent -pl").split("add device")
    node = next(re.search(r"/dev/input/event\d+", part).group() for part in nodes if "ABS_MT_SLOT" in part)
    lines = []
    for step in range(13):
        gap = start + (end - start) * step // 12
        for slot, side in enumerate((-1, 1)):
            lines.append(f"sendevent {node} 3 47 {slot}")
            if step == 0:
                lines.append(f"sendevent {node} 3 57 {slot + 10}")
            lines.append(f"sendevent {node} 3 53 16384; sendevent {node} 3 54 {16384 + side * gap}")
            lines.append(f"sendevent {node} 3 58 1024")
        lines.append(f"sendevent {node} 0 0 0")
    halfway = len(lines) * 3 // 4
    device.shell("; ".join(lines[:halfway]))
    device.shot(f"pinch-{start}-half")
    device.shell("; ".join(lines[halfway:]))
    device.shell(f"sendevent {node} 3 47 0; sendevent {node} 3 57 4294967295; sendevent {node} 3 47 1; sendevent {node} 3 57 4294967295; sendevent {node} 0 0 0")
    time.sleep(1.5)
    device.shot(f"pinch-{start}-done")


def measure(device: Device, density: int) -> None:
    device.shell(f"am force-stop {PACKAGE}")
    folder = PREFERENCES.rpartition("/")[0]
    owner = device.shell(f"stat -c %u /data/data/{PACKAGE}").strip()
    saved = f"<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><int name='density' value='{density}' /></map>"
    device.shell(f'mkdir -p {folder}; echo "{saved}" > {PREFERENCES}; chown -R {owner}:{owner} {folder}; chmod 771 {folder}; restorecon -R {folder}')
    started = re.findall(r"TotalTime: (\d+)", device.shell(OPEN))
    time.sleep(4)
    device.shot(f"bench-{COLUMNS[density]}")
    device.shell(f"dumpsys gfxinfo {PACKAGE} reset")
    times = []
    for i in range(8):
        way = "500 1900 500 500" if i < 4 else "500 500 500 1900"
        device.shell(f"input swipe {way} 90; sleep 1.2")
        times += ui_times(device)
    report = device.shell(f"dumpsys gfxinfo {PACKAGE}")
    wanted = ("Total frames rendered", "Janky frames:", "50th percentile", "90th percentile", "99th percentile")
    times.sort()
    print(f"{COLUMNS[density]} columns, start {started} ms")
    print("  ", "; ".join(line.strip() for line in report.splitlines() if line.startswith(wanted)))
    if times:
        print(f"   main thread per frame: median {times[len(times) // 2]:.1f} ms, 90% {times[len(times) * 9 // 10]:.1f} ms, worst {times[-1]:.1f} ms")
    device.shot(f"bench-{COLUMNS[density]}-after")
    print("  ", " ".join(re.findall(r"TOTAL PSS:\s+\d+|Graphics:\s+\d+|Java Heap:\s+\d+", device.shell(f"dumpsys meminfo {PACKAGE}"))), flush=True)


def main() -> None:
    device = Device(sys.argv[1], ROOT / "build/shots")
    wait_for_boot(device)
    print(device.adb("root").decode().strip())
    device.adb("wait-for-device")
    time.sleep(3)
    if "uid=0" not in device.shell("id"):
        raise SystemExit("this benchmark needs a root shell")
    device.shell("settings put global hide_error_dialogs 1; input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; logcat -G 4M")
    device.adb("uninstall", PACKAGE)
    print(device.adb("install", "-g", sys.argv[2]).decode().strip())
    push_archive(device, Path(sys.argv[3]))
    device.shell(OPEN)
    wait_until_prepared(device)
    print("pictures", re.findall(r"\d+", device.shell("content query --uri content://media/external/images/media --projection _id | wc -l")))
    device.shell(f"cmd package compile -m speed-profile -f {PACKAGE}")
    print("cache", device.shell(f"du -sh /data/data/{PACKAGE}/files").strip())
    for density in COLUMNS:
        measure(device, density)
    pinch(device, 1500, 9000)
    pinch(device, 9000, 4000)
    print("density after pinching", re.findall(r'density" value="(\d)', device.shell(f"cat {PREFERENCES}")))
    crashes = device.shell("logcat -d -b crash")
    print("crashed" if PACKAGE in crashes else "no crashes", crashes[:3000] if PACKAGE in crashes else "")


main()
