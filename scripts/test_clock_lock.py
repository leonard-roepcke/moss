import sys
import time
from pathlib import Path

from device import Device
from test_clock import PACKAGE, set_alarm

PIN = "1234"


def set_clock(device: Device, moment: str) -> None:
    device.adb("root")
    device.adb("wait-for-device")
    device.shell("settings put global auto_time 0")
    device.shell(f"date {moment}")


def rings(device: Device) -> bool:
    return "RingService" in device.shell(f"dumpsys activity services {PACKAGE}")


def wait_until(device: Device, wanted: bool, seconds: int = 25) -> bool:
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        if rings(device) == wanted:
            return True
        time.sleep(0.5)
    return False


def restart(device: Device) -> None:
    before = device.shell("cat /proc/sys/kernel/random/boot_id")
    device.adb("reboot")
    deadline = time.monotonic() + 300
    while time.monotonic() < deadline:
        now = device.shell("cat /proc/sys/kernel/random/boot_id; getprop sys.boot_completed").split()
        if len(now) == 2 and now[0] != before.strip():
            return
        time.sleep(1)
    raise SystemExit("the phone did not restart")


def check_ringing(device: Device, name: str) -> None:
    device.check(f"{name}: rings", wait_until(device, True))
    time.sleep(2)
    device.check(f"{name}: wakes the screen", "mWakefulness=Awake" in device.shell("dumpsys power"))
    device.check(f"{name}: phone stays locked", "mInputRestricted=true" in device.shell("dumpsys window"))
    device.check(f"{name}: plays the sound", "USAGE_ALARM" in device.shell("dumpsys audio | grep -i 'state:started'"))
    device.check(f"{name}: shows the ring screen", device.find("Stop") is not None)
    device.shot(name.replace(" ", "-"))


def prepare(device: Device) -> None:
    device.wait_for_boot()
    device.shell("settings put global hide_error_dialogs 1")
    device.adb("uninstall", PACKAGE)
    apk = sys.argv[2] if len(sys.argv) > 2 else "apps/clock/build/outputs/apk/debug/clock-debug.apk"
    print(device.adb("install", apk).decode().strip())
    device.shell(f"pm grant {PACKAGE} android.permission.POST_NOTIFICATIONS")
    set_clock(device, "010112002027.00")
    device.shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
    for minute, label in ((30, "Wake"), (45, "Lecture")):
        set_alarm(device, 6, minute, label)
        device.tap("Save")
    device.adb("logcat", "-c")
    device.shell(f"locksettings set-pin {PIN}")


def main() -> None:
    device = Device(sys.argv[1], Path("build/shots"))
    prepare(device)
    device.shell("input keyevent KEYCODE_HOME; input keyevent KEYCODE_SLEEP")
    time.sleep(1)
    device.shell(f"am kill {PACKAGE}")
    set_clock(device, "010206292027.55")
    check_ringing(device, "locked alarm")
    device.tap("Snooze 10 min")
    device.check("snooze ends the ringing", wait_until(device, False, 5))
    device.shell("input keyevent KEYCODE_SLEEP")
    device.shell("cmd deviceidle force-idle")
    time.sleep(1)
    pending = device.shell("dumpsys alarm | grep -A3 'Next alarm clock'")
    device.check("snooze plans the next ring", "06:4" in pending)
    device.shell("cmd deviceidle unforce")

    restart(device)
    device.check("nobody unlocked the phone", "RUNNING_LOCKED" in device.shell("dumpsys user"))
    set_clock(device, "010306442027.55")
    check_ringing(device, "alarm before unlock")
    device.tap("Stop")
    device.check("stop ends the ringing", wait_until(device, False, 5))
    device.shell(f"locksettings clear --old {PIN}")
    crashes = device.shell("logcat -d -b crash")
    device.check("no crashes", PACKAGE not in crashes)
    if PACKAGE in crashes:
        print(crashes[:3000])
    raise SystemExit(len(device.failures))


if __name__ == "__main__":
    main()
