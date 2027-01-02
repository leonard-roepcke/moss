import time
from datetime import datetime, timedelta

from device import Device
from test_clock import PACKAGE, finish, install
from test_clock_links import set_alarm
from test_clock_lock import PIN, check_ringing, set_clock, wait_until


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


def seconds_until(device: Device, moment: datetime) -> float:
    now = datetime.strptime(device.shell("date +%Y%m%d%H%M%S").strip(), "%Y%m%d%H%M%S")
    return (moment - now).total_seconds()


def planned(device: Device) -> bool:
    return f"{PACKAGE}/.ring.RingReceiver" in device.shell(f"dumpsys alarm | grep {PACKAGE}")


def save_alarm(device: Device) -> None:
    device.find("Save", 20)
    device.tap("Save")
    time.sleep(2)
    device.check("the alarm is planned", planned(device))
    if device.failures:
        raise SystemExit("no alarm was saved, nothing to test")


def unlock(device: Device) -> None:
    device.shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
    time.sleep(2)
    device.shell(f"input text {PIN}; input keyevent KEYCODE_ENTER")
    time.sleep(5)
    device.shell(f"locksettings clear --old {PIN}")


def plan_alarm(device: Device, label: str, seconds: int) -> datetime:
    now = datetime.strptime(device.shell("date +%Y%m%d%H%M").strip(), "%Y%m%d%H%M")
    due = now + timedelta(minutes=1 + seconds // 60)
    set_alarm(device, due.hour, due.minute, label)
    save_alarm(device)
    device.shell(f"locksettings set-pin {PIN}; input keyevent KEYCODE_SLEEP")
    time.sleep(12)
    return due


def check_late_ring(device: Device, name: str, due: datetime) -> None:
    device.check(f"{name}: nobody unlocked the phone", "RUNNING_LOCKED" in device.shell("dumpsys user"))
    device.check(f"{name}: starts ringing", wait_until(device, True, max(0, int(seconds_until(device, due))) + 30))
    print(f"{name}: ringing {-seconds_until(device, due):.0f} s after its time")
    check_ringing(device, name)
    device.tap("Stop")
    device.check(f"{name}: stop ends the ringing", wait_until(device, False, 5))
    device.check(f"{name}: no crashes", PACKAGE not in device.shell("logcat -d -b crash"))
    unlock(device)


def main() -> None:
    device = install()
    set_clock(device, datetime.now().strftime("%m%d%H%M%Y.%S"))
    due = plan_alarm(device, "Lecture", 120)
    restart(device)
    device.check("the phone started before the alarm", seconds_until(device, due) > 5)
    device.shell("input keyevent KEYCODE_SLEEP")
    device.check("silent before its time", not wait_until(device, True, max(1, int(seconds_until(device, due)) - 4)))
    check_late_ring(device, "alarm before unlock", due)

    due = plan_alarm(device, "Train", 60)
    time.sleep(max(0, seconds_until(device, due) - 8))
    restart(device)
    device.check("the phone started after the alarm", seconds_until(device, due) < 0)
    check_late_ring(device, "alarm due while starting", due)
    finish(device)


if __name__ == "__main__":
    main()
