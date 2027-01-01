import re
import sys
import time
from pathlib import Path

from device import Device

PACKAGE = "io.github.leonardroepcke.clock"
OPEN = f"am start -W -n {PACKAGE}/.MainActivity"


def install() -> Device:
    device = Device(sys.argv[1], Path("build/shots"))
    device.wait_for_boot()
    device.shell("settings put global hide_error_dialogs 1")
    device.adb("uninstall", PACKAGE)
    print(device.adb("install", "apps/clock/build/outputs/apk/debug/clock-debug.apk").decode().strip())
    device.shell(f"pm grant {PACKAGE} android.permission.POST_NOTIFICATIONS")
    device.adb("logcat", "-c")
    device.shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
    return device


def finish(device: Device) -> None:
    crashes = device.shell("logcat -d -b crash")
    device.check("no crashes", PACKAGE not in crashes)
    if PACKAGE in crashes:
        print(crashes[:3000])
    raise SystemExit(len(device.failures))


def times(device: Device) -> list[str]:
    return re.findall(r'text="((?:\d+:)?\d\d:\d\d(?:\.\d\d)?)"', device.screen())


def main() -> None:
    device = install()
    print(re.findall(r"TotalTime: \d+", device.shell(OPEN)))

    device.tap("quick-5")
    device.tap("quick-10")
    device.shot("timers")
    device.check("two timers run at once", device.find("timer-1") is not None and device.find("timer-2") is not None)
    device.shell("input keyevent KEYCODE_HOME")
    time.sleep(2)
    device.shell(f"am kill {PACKAGE}")
    device.shell(OPEN)
    device.check("timers survive the app being killed", device.find("timer-2") is not None)

    device.tap("tab-1")
    device.tap("start-stopwatch")
    device.tap("start-stopwatch")
    first, second = times(device), times(device)
    device.check("two stopwatches run at once", len(first) == 2 and all(before != after for before, after in zip(first, second)))
    device.shot("stopwatches")
    device.tap("tab-2")
    device.tap("new-alarm")
    device.shot("alarm-editor")
    device.tap("Save")
    device.check("an alarm is saved", device.find("07:00") is not None)
    device.shot("alarms")

    device.tap("tab-0")
    device.tap("digits")
    device.shell("input text 8")
    device.shell("input keyevent KEYCODE_BACK")
    device.tap("start-timer")
    device.shell("input keyevent KEYCODE_SLEEP")
    time.sleep(10)
    device.check("ringing wakes the screen", "mWakefulness=Awake" in device.shell("dumpsys power"))
    device.check("the ring screen opens", "RingActivity" in device.shell("dumpsys activity activities | grep -i resumed"))
    device.check("the alarm sound plays", "USAGE_ALARM" in device.shell("dumpsys audio | grep -i 'state:started'"))
    device.shot("ringing")
    device.tap("Stop")
    time.sleep(1)
    device.check("stop ends the ringing", "RingService" not in device.shell(f"dumpsys activity services {PACKAGE}"))
    finish(device)


if __name__ == "__main__":
    main()
