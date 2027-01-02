import re
import subprocess
import time
from pathlib import Path

ADB = Path.home() / "Android/Sdk/platform-tools/adb"


class Device:
    def __init__(self, serial: str, shots: Path) -> None:
        self.serial = serial
        self.shots = shots
        self.failures: list[str] = []
        shots.mkdir(parents=True, exist_ok=True)

    def adb(self, *args: str) -> bytes:
        return subprocess.run([ADB, "-s", self.serial, *args], capture_output=True, timeout=90, check=False).stdout

    def shell(self, command: str) -> str:
        return self.adb("shell", command).decode(errors="replace")

    def wait_for_boot(self) -> None:
        deadline = time.monotonic() + 80
        while time.monotonic() < deadline:
            if self.shell("getprop sys.boot_completed").strip() == "1":
                return
            time.sleep(1)
        raise SystemExit("the device did not boot in 80 s")

    def screen(self) -> str:
        self.shell("uiautomator dump /data/local/tmp/ui.xml")
        return self.shell("cat /data/local/tmp/ui.xml")

    def find(self, wanted: str, tries: int = 6) -> tuple[int, int] | None:
        for _ in range(tries):
            for node in re.findall(r"<node [^>]*>", self.screen()):
                if f'resource-id="{wanted}"' in node or f'text="{wanted}"' in node:
                    left, top, right, bottom = map(int, re.findall(r"\d+", node.split('bounds="')[1].split('"')[0]))
                    return (left + right) // 2, (top + bottom) // 2
            time.sleep(0.3)
        return None

    def tap(self, wanted: str) -> None:
        spot = self.find(wanted)
        if spot is None:
            self.check(f"found {wanted}", False)
            return
        self.shell(f"input tap {spot[0]} {spot[1]}")
        time.sleep(0.4)

    def shot(self, name: str) -> None:
        (self.shots / f"{name}.png").write_bytes(self.adb("exec-out", "screencap", "-p"))

    def check(self, name: str, passed: bool) -> None:
        print("PASS " if passed else "FAIL ", name, flush=True)
        if not passed:
            self.failures.append(name)
            self.shot(f"fail-{len(self.failures)}")
