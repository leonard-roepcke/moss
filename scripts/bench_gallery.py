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
    for _ in range(6):
        device.shell("input swipe 500 1900 500 500 90; sleep 1.2")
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
    time.sleep(3)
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


main()
