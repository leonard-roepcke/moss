import re
import sys
import time
from pathlib import Path

from device import Device

PACKAGE = "io.github.leonardroepcke.clock"
OPEN = f"am start -W -n {PACKAGE}/.MainActivity"


def follow_link(device: Device, link: str) -> None:
    device.shell(f"am start -W -a android.intent.action.VIEW -d '{link}'")
    time.sleep(0.5)


def set_alarm(device: Device, hour: int, minute: int, label: str) -> None:
    extra = "android.intent.extra.alarm"
    values = f"--ei {extra}.HOUR {hour} --ei {extra}.MINUTES {minute} --es {extra}.MESSAGE {label} --ez {extra}.SKIP_UI true"
    device.shell(f"am start -W -a android.intent.action.SET_ALARM -p {PACKAGE} {values}")
    time.sleep(0.5)


def newest_timer(device: Device) -> int:
    return max((int(number) for number in re.findall(r'resource-id="timer-(\d+)"', device.screen())), default=0)


def check_links(device: Device) -> None:
    device.tap("tab-0")
    before = newest_timer(device)
    follow_link(device, "moss://clock/timer?minutes=12&label=Tea")
    filled = device.screen()
    device.shot("timer-link")
    device.check("a timer link fills in the form", 'text="Tea"' in filled and "12:00" in filled)
    device.check("a timer link starts nothing", newest_timer(device) == before)
    device.tap("start-timer")
    device.check("a tap starts the linked timer", newest_timer(device) > before)
    set_alarm(device, 6, 45, "Gym")
    device.check("SET_ALARM fills in the form", device.find("Gym") is not None)
    device.shot("alarm-intent")
    device.tap("Cancel")
    device.check("SET_ALARM saves nothing by itself", "06:45" not in device.screen())
    follow_link(device, "moss://clock/alarm?time=05:15&label=Train")
    device.tap("Save")
    device.check("a tap saves the linked alarm", device.find("05:15") is not None)


def times(device: Device) -> list[str]:
    return re.findall(r'text="((?:\d+:)?\d\d:\d\d(?:\.\d\d)?)"', device.screen())


def main() -> None:
    device = Device(sys.argv[1], Path("build/shots"))
    device.wait_for_boot()
    device.shell("settings put global hide_error_dialogs 1")
    device.adb("uninstall", PACKAGE)
    print(device.adb("install", "apps/clock/build/outputs/apk/debug/clock-debug.apk").decode().strip())
    device.shell(f"pm grant {PACKAGE} android.permission.POST_NOTIFICATIONS")
    device.adb("logcat", "-c")
    device.shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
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

    check_links(device)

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
    crashes = device.shell("logcat -d -b crash")
    device.check("no crashes", PACKAGE not in crashes)
    if PACKAGE in crashes:
        print(crashes[:3000])
    raise SystemExit(len(device.failures))


if __name__ == "__main__":
    main()
