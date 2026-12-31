import sys
import time
from pathlib import Path

from device import Device

PACKAGE = "io.github.leonardroepcke.store"
TARGET = "io.github.leonardroepcke.dayblock"


def installed(device: Device) -> bool:
    return f"package:{TARGET}" in device.shell(f"pm list packages {TARGET}")


def main() -> None:
    device = Device(sys.argv[1], Path("build/shots-store"))
    device.wait_for_boot()
    device.adb("uninstall", PACKAGE)
    device.adb("uninstall", TARGET)
    print(device.adb("install", "apps/store/build/outputs/apk/debug/store-debug.apk").decode().strip())
    device.shell(f"appops set {PACKAGE} REQUEST_INSTALL_PACKAGES allow")
    device.adb("logcat", "-c")
    device.shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
    device.shell(f"am start -W -n {PACKAGE}/.MainActivity")
    device.check("releases are listed", device.find("install-Dayblock", 15) is not None)
    device.shot("list")
    device.tap("install-Dayblock")
    if device.find("Install", 12):
        device.shot("confirm")
        device.tap("Install")
    for _ in range(20):
        if installed(device):
            break
        time.sleep(0.5)
    device.check("the app is installed from GitHub", installed(device))
    device.check("the store shows it as installed", device.find("uninstall-Dayblock") is not None)
    device.shot("installed")
    device.tap("uninstall-Dayblock")
    device.tap("OK")
    time.sleep(1.5)
    device.check("the app is uninstalled", not installed(device))
    device.check("the store offers it again", device.find("install-Dayblock") is not None)
    crashes = device.shell("logcat -d -b crash")
    device.check("no crashes", PACKAGE not in crashes)
    if device.failures:
        print(crashes[:2500], device.shell("logcat -d -s Store:*")[:1500])
    raise SystemExit(len(device.failures))


main()
