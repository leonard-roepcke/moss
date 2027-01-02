import sys
import time
from pathlib import Path

from device import Device
from test_clock import OPEN, PACKAGE

FALLOW = "io.github.leonardroepcke.fallow"
PERMISSION = f"{FALLOW}.permission.COMMANDS"


def install(device: Device, *apks: str) -> None:
    device.adb("uninstall", PACKAGE)
    device.adb("uninstall", FALLOW)
    for apk in apks:
        print(device.adb("install", "-r", apk).decode().strip(), apk)
    device.shell(f"pm grant {PACKAGE} android.permission.POST_NOTIFICATIONS")
    device.shell(f"am start -W -n {FALLOW}/.MainActivity")
    time.sleep(2)
    device.shell(OPEN)
    time.sleep(1)


def is_allowed(device: Device) -> bool:
    return f"{PERMISSION}: granted=true" in device.shell(f"dumpsys package {PACKAGE}")


def ask(device: Device, line: str) -> str:
    return device.shell(f"am broadcast -a {FALLOW}.debug.RUN -n {FALLOW}/.debug.DebugReceiver --es line '{line}'")


def main() -> None:
    serial, fallow, trusted, stranger = sys.argv[1:5]
    device = Device(serial, Path("build/shots"))
    device.wait_for_boot()
    device.shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")

    install(device, fallow, stranger)
    device.check("a stranger gets no access", not is_allowed(device))
    device.check("a stranger is not offered focus", device.find("quick-5") is not None and device.find("focus", 2) is None)

    install(device, trusted, fallow)
    device.check("the known certificate gets access", is_allowed(device))
    device.check("focus is offered", device.find("focus") is not None)
    device.shot("focus-off")
    device.tap("quick-5")
    device.check("focus is off by default", "No focus session" in ask(device, "focus status"))
    device.tap("timer-name")
    device.shell("input text Reading")
    device.shell("input keyevent KEYCODE_BACK")
    device.tap("focus")
    device.shot("focus-on")
    device.tap("quick-15")
    time.sleep(2)
    device.shot("focus-started")
    status = ask(device, "focus status")
    print(status.strip())
    device.check("the timer starts focus for the same time", "15m left" in status or "15 min left" in status)
    device.check("no crashes", "leonardroepcke" not in device.shell("logcat -d -b crash"))
    raise SystemExit(len(device.failures))


if __name__ == "__main__":
    main()
