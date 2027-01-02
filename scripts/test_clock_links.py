import re
import time

from device import Device
from test_clock import OPEN, PACKAGE, finish, install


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
    before = newest_timer(device)
    follow_link(device, "moss://clock/timer?minutes=12&label=Tea")
    filled = device.screen()
    device.shot("timer-link")
    device.check("a timer link fills in the form", 'text="Tea"' in filled and "12:00" in filled)
    device.check("a timer link starts nothing", newest_timer(device) == before)
    device.tap("start-timer")
    device.check("a tap starts the linked timer", newest_timer(device) > before)
    before = newest_timer(device)
    extra = "android.intent.extra.alarm"
    device.shell(f"am start -W -a android.intent.action.SET_TIMER -p {PACKAGE} --ei {extra}.LENGTH 90 --es {extra}.MESSAGE Eggs --ez {extra}.SKIP_UI true")
    filled = device.screen()
    device.check("SET_TIMER fills in the form", 'text="Eggs"' in filled and "1:30" in filled)
    device.check("SET_TIMER starts nothing", newest_timer(device) == before)
    set_alarm(device, 6, 45, "Gym")
    device.check("SET_ALARM fills in the form", device.find("Gym") is not None)
    device.shot("alarm-intent")
    device.shell("cmd uimode night yes")
    time.sleep(2)
    device.check("the alarm form survives a switch to dark", device.find("Gym") is not None and device.find("Save") is not None)
    device.shell("cmd uimode night no")
    time.sleep(2)
    device.tap("Cancel")
    device.check("SET_ALARM saves nothing by itself", "06:45" not in device.screen())
    follow_link(device, "moss://clock/alarm?time=05:15&label=Train")
    device.tap("Save")
    device.check("a tap saves the linked alarm", device.find("05:15") is not None)


def main() -> None:
    device = install()
    device.shell(OPEN)
    check_links(device)
    finish(device)


if __name__ == "__main__":
    main()
