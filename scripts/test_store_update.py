import subprocess
import sys
import tempfile
import time
from pathlib import Path

from device import Device

PACKAGE = "io.github.leonardroepcke.store"
TARGET = "io.github.leonardroepcke.launcher"
OLD = "v0.12.0"


def version(device: Device) -> str:
    found = device.shell(f"dumpsys package {TARGET} | grep versionName").split("=")
    return found[1].split()[0] if len(found) > 1 else ""


def main() -> None:
    device = Device(sys.argv[1], Path("build/shots-update"))
    device.wait_for_boot()
    with tempfile.TemporaryDirectory() as folder:
        subprocess.run(
            ["gh", "release", "download", OLD, "-R", "leonard-roepcke/phone-launcher", "-p", "*.apk", "-D", folder], check=True
        )
        device.adb("uninstall", TARGET)
        device.adb("install", "-i", PACKAGE, str(next(Path(folder).glob("*.apk"))))
    before = version(device)
    device.shell(f"appops set {PACKAGE} REQUEST_INSTALL_PACKAGES allow")
    device.shell(f"am force-stop {PACKAGE}")
    device.shell(f"am start -W -n {PACKAGE}/.MainActivity")
    device.shell("input keyevent KEYCODE_HOME")
    device.shell(f"cmd jobscheduler run -f {PACKAGE} 1")
    deadline = time.monotonic() + 30
    while version(device) == before and time.monotonic() < deadline:
        time.sleep(1)
    print(before, "->", version(device))
    device.check("the background job updates without a question", version(device) != before)
    if device.failures:
        print(device.shell("logcat -d -s Store:*")[-1500:])
    device.adb("uninstall", TARGET)
    raise SystemExit(len(device.failures))


main()
