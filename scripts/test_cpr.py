import re
import sys
import time
from pathlib import Path

from device import Device

PACKAGE = "io.github.leonardroepcke.cpr"
OPEN = f"am start -W -n {PACKAGE}/.MainActivity"
BEATS_PER_SECOND = 110 / 60


def label(device: Device, tag: str) -> str:
    for node in re.findall(r"<node [^>]*>", device.screen()):
        if f'resource-id="{tag}"' in node:
            return re.search(r'text="([^"]*)"', node).group(1)
    return ""


def records(device: Device) -> int:
    return device.screen().count('resource-id="record"')


def playing(device: Device) -> bool:
    lines = [line for line in device.shell("dumpsys audio").splitlines() if "USAGE_ALARM" in line and "state:started" in line]
    return bool(lines)


def main() -> None:
    apk = sys.argv[2] if len(sys.argv) > 2 else "apps/cpr/build/outputs/apk/debug/cpr-debug.apk"
    device = Device(sys.argv[1], Path("build/shots"))
    device.wait_for_boot()
    device.shell("settings put global hide_error_dialogs 1")
    device.adb("uninstall", PACKAGE)
    print(device.adb("install", apk).decode().strip())
    device.adb("logcat", "-c")
    device.shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; cmd uimode night no")
    print(re.findall(r"TotalTime: \d+", device.shell(OPEN)))

    device.shell("cmd media_session volume --stream 4 --set 2")
    device.check("nothing blocks the start button", device.find("start") is not None)
    device.shot("ready")
    device.tap("volume")
    device.check("volume goes to maximum", re.search(r"volume is (\d+) in range \[\d+\.\.\1\]", device.shell("cmd media_session volume --stream 4 --get")) is not None)
    time.sleep(3)
    device.shell("input keyevent KEYCODE_WAKEUP")

    device.tap("start")
    device.shot("metronome")
    device.check("alarm sound is playing", playing(device))
    device.check("no permission question during a session", "permissioncontroller" not in device.screen())
    device.check("screen is kept on", "KEEP_SCREEN_ON" in device.shell("dumpsys window windows"))
    device.shell("input keyevent KEYCODE_HOME")
    device.check("continues in another app", playing(device))
    device.shell("cmd notification post -t Other other hello; input keyevent KEYCODE_SLEEP")
    time.sleep(3)
    device.check("continues with the screen off", playing(device))
    device.shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
    device.shell(OPEN)

    device.adb("emu", "gsm", "call", "5551234")
    time.sleep(2)
    device.check("continues while the phone rings", playing(device))
    device.adb("emu", "gsm", "accept", "5551234")
    time.sleep(2)
    device.check("continues during a call", playing(device))
    device.adb("emu", "gsm", "cancel", "5551234")
    time.sleep(2)
    device.shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
    device.shell(OPEN)
    device.tap("stop")
    time.sleep(1)
    device.check("notifications are asked for after the session", "permissioncontroller" in device.screen())
    device.shell("input keyevent KEYCODE_BACK")
    device.check("summary follows the session", device.find("summary") is not None)
    text = device.screen()
    minutes, seconds = map(int, re.search(r'text="(\d\d):(\d\d)"', text).groups())
    beats = int(re.search(r'text="(\d+) beats"', text).group(1))
    wanted = (minutes * 60 + seconds) * BEATS_PER_SECOND
    print("seconds", minutes * 60 + seconds, "beats", beats)
    device.check("beats fit the elapsed time", wanted - 1 <= beats <= wanted + 3)

    device.tap("start")
    device.tap("mode-15:2")
    seen = set()
    deadline = time.monotonic() + 24
    while time.monotonic() < deadline and not {"Compressions", "Breathe 1/2", "Breathe 2/2"} <= seen:
        phase = label(device, "phase")
        if phase not in seen:
            device.shot(f"phase-{len(seen)}")
        seen.add(phase)
    print(seen)
    device.check("compressions and both breaths are shown", {"Compressions", "Breathe 1/2", "Breathe 2/2"} <= seen)
    device.shell("am start -W -a android.intent.action.VIEW -d moss://cpr/show")
    device.check("a link does not end the session", device.find("stop") is not None)
    device.tap("stop")
    device.check("sound stops", not playing(device))
    device.check("summary is shown", device.find("summary") is not None)
    device.shot("summary")
    device.shell(f"am force-stop {PACKAGE}")
    device.shell("am start -W -a android.intent.action.VIEW -d moss://cpr/show")
    device.check("a link does not start a session", device.find("start") is not None and not playing(device))
    device.tap("sessions")
    device.check("the protocol was saved", device.find("record") is not None)
    device.shot("sessions")
    device.check("two sessions are listed", records(device) == 2)
    device.tap("delete")
    device.shot("delete")
    device.tap("confirm-delete")
    device.check("one session is deleted, the other stays", records(device) == 1)
    device.shell("input keyevent KEYCODE_HOME")
    time.sleep(1)
    device.shell(OPEN)
    device.check("reopening always shows the start button", device.find("start") is not None)

    crashes = [line for line in device.adb("logcat", "-d", "-b", "crash").decode(errors="replace").splitlines() if PACKAGE in line]
    device.check("no crash", not crashes)
    print("\n".join(crashes[:20]))
    raise SystemExit(len(device.failures))


main()
