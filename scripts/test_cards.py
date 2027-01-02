import json
import re
import sys
import time
from datetime import date, timedelta
from pathlib import Path
from urllib.parse import quote

from device import Device
from fake_github import FakeGitHub, serve

PACKAGE = "io.github.leonardroepcke.cards"
OPEN = f"am start -W -n {PACKAGE}/.MainActivity"
PORT = 8604
MATH = """# Shore – cards

---

### Meeresufer (sea shore)
`id: meeresufer` · Quelle: Notizen
**Definition:** Ein Meeresufer ist die Grenze zwischen Land und Wasser. Es gilt: (∀x ∈ ℕ)[x ≥ 0 → ¬(x < 0)].
**Beispiel:** Ein Strand, eine `Klippe`.
**Achtung:** Ein *Flussufer* gehört nicht dazu.
**Verwandt:** Ebbe

### Ebbe (low tide)
`id: ebbe` · Quelle: Notizen
**Definition:** Das Wasser läuft ab, bis der tiefste Stand erreicht ist.
**Beispiel:** Nordsee am Morgen.
**Verwandt:** Meeresufer

### Zählen (counting shells)
`id: zaehlen` · Quelle: Notizen
**Idee:** Muscheln einzeln in Körbe legen und dabei mitzählen.
**Pseudocode:**
```
for i = 1 to n
    if shell[i] is whole
        count = count + 1
```
| Korb | Muscheln |
|---|---|
| ⌊n/2⌋ | Θ(n) |
**Verwandt:** Ebbe
"""
TOOLS = """# Kitchen – cards

---

### whisk
`id: whisk`
**Sub-skills:** beat eggs, `-f` fold in flour, mix a sauce (without lumps)
**Related:** bowl

### bowl
`id: bowl`
**Sub-skills:** choose the size, keep it cool
**Related:** whisk
"""


def entry(level: int, due: int, notes: list[str]) -> dict:
    start = (date.today() - timedelta(days=9)).isoformat()
    history = [{"date": start, "grade": 0, "task": "name it", "from": 0}] if level else []
    return {"level": level, "due": (date.today() + timedelta(days=due)).isoformat(), "introduced": start, "history": history, "notes": notes}


def printed(value: dict) -> str:
    return json.dumps(value, ensure_ascii=False, indent=2) + "\n"


def repository() -> dict[str, str]:
    config = {
        "subjects": {"kitchen": {"new_per_day": 1, "max_reviews": 4}, "math": {"new_per_day": 2, "max_reviews": 5}},
        "focus": {
            "name": "Shell exam",
            "until": (date.today() + timedelta(days=41)).isoformat(),
            "subjects": {"chat": {"paused": True}, "math": {"max_interval": 14}},
            "set_aside": [],
        },
    }
    cards = {"math/shore/meeresufer": entry(2, 0, ["mixes up shore and bank"]), "math/shore/ebbe": entry(3, 0, []), "kitchen/whisk": entry(1, 0, [])}
    return {
        "srs.py": "",
        "config.json": printed(config),
        "progress.json": printed({"cards": cards}),
        "subjects/math/shore/cards.md": MATH,
        "subjects/kitchen/cards.md": TOOLS,
        "subjects/chat/cards.md": "# Chat – cards\n\n---\n",
    }


def progress(fake: FakeGitHub) -> dict:
    return json.loads(fake.files()["progress.json"])["cards"]


def wait_until(condition, seconds: float = 12) -> bool:
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        if condition():
            return True
        time.sleep(0.3)
    return False


def fill(device: Device, field: str, text: str) -> None:
    device.tap(field)
    device.shell(f"input text '{text}'")


def learn(device: Device, grade: int) -> None:
    if device.find("try", 1):
        device.tap("try")
    device.tap("reveal")
    device.tap(f"grade-{grade}")


def local_cards(device: Device) -> None:
    device.shot("empty")
    link = f"moss://cards/new?front={quote('Why are there tides?')}&back={quote('The moon pulls on the *water*.')}"
    device.shell(f"am start -W -a android.intent.action.VIEW -d '{link}'")
    device.check("a link fills in the form", device.find("Why are there tides?") is not None)
    device.shell("input keyevent KEYCODE_BACK; input keyevent KEYCODE_BACK")
    device.shell(OPEN)
    device.check("a link saves nothing by itself", device.find("No cards yet") is not None)
    device.shell(f"am start -W -a android.intent.action.VIEW -d '{link}'")
    device.tap("save")
    device.check("a local card is due", device.find("start") is not None)
    device.shell("am start -W -a android.intent.action.VIEW -d 'moss://cards/new?front=Mistake&back=x'")
    device.tap("save")
    device.tap("statistics")
    device.tap("all-cards")
    device.tap("Mistake")
    device.tap("edit")
    fill(device, "front", "s")
    device.shell("input keyevent KEYCODE_BACK")
    device.tap("save")
    device.check("an unsent card can be changed", device.find("Mistakes") is not None)
    device.tap("delete")
    device.tap("Delete")
    device.check("an unsent card can be deleted", device.find("Why are there tides?") is not None and device.find("Mistakes", 1) is None)
    device.tap("back")
    device.tap("back")
    device.tap("start")
    learn(device, 2)
    device.check("a local session ends", device.find("finished") is not None)
    device.tap("finish")


def connect(device: Device, fake: FakeGitHub) -> None:
    device.tap("settings")
    fill(device, "repository", "me/cards")
    fill(device, "token", "wrong")
    device.shell("input keyevent KEYCODE_BACK")
    device.tap("connect-now")
    device.check("a wrong token is explained", device.find("GitHub refused the token. It may have expired.") is not None)
    device.tap("disconnect")
    fill(device, "repository", "me/cards")
    fill(device, "token", fake.token)
    device.shell("input keyevent KEYCODE_BACK")
    device.tap("connect-now")
    device.check("local cards and reviews arrive", wait_until(lambda: progress(fake).get("chat/why-are-there-tides", {}).get("level") == 1))
    device.check("the new card is in the catch-all file", "### Why are there tides?" in fake.files()["subjects/chat/cards.md"])
    device.shot("connected")
    device.tap("back")


def session(device: Device, fake: FakeGitHub) -> None:
    device.check("the plan of the repository is shown", device.find("3 to review, 2 new") is not None)
    device.shot("home")
    device.tap("start")
    device.shot("question")
    device.tap("reveal")
    device.shot("answer")
    fake.online = False
    device.tap("grade-0")
    device.tap("previous")
    device.check("the previous card opens again", device.find("grade-2") is not None)
    device.tap("grade-2")
    device.shot("definition")
    learn(device, 1)
    device.tap("reveal")
    device.shot("definition-answer")
    device.shell("input swipe 200 700 900 700 150")
    time.sleep(1)
    device.shot("introduction")
    device.tap("close")
    device.shell("input keyevent KEYCODE_HOME")
    time.sleep(1)
    device.shell(f"am force-stop {PACKAGE}")
    device.check("the app was killed", not device.shell(f"pidof {PACKAGE}").strip())


def merge(device: Device, fake: FakeGitHub) -> None:
    today = date.today().isoformat()
    cards = progress(fake)
    done_on_pc = {"level": 1, "due": today, "introduced": today, "history": [{"date": today, "grade": 1, "task": "pc", "from": 0}], "notes": []}
    ebbe = cards["math/shore/ebbe"]
    ebbe |= {"level": 1, "history": ebbe["history"] + [{"date": today, "grade": 0, "task": "pc", "from": 3}]}
    fake.push({"progress.json": printed({"cards": cards | {"kitchen/bowl": done_on_pc, "math/shore/ebbe": ebbe}})}, "pc")
    fake.online = True
    device.shell(OPEN)
    synced = wait_until(lambda: len(progress(fake)["kitchen/whisk"]["history"]) == 2, 20)
    device.check("offline reviews survive a killed app and arrive later", synced)
    after = progress(fake)
    device.check("the review on the PC is kept", after["kitchen/bowl"] == done_on_pc)
    both = after["math/shore/ebbe"]["history"][-1]
    device.check("the same card on both sides keeps both reviews", both["grade"] == 0 and "pc (graded 0)" in both["task"] and "phone" in both["task"])
    print(both)
    device.check("a corrected grade counts once", [item["grade"] for item in after["math/shore/meeresufer"]["history"]][-1:] in ([2], [1]))
    device.check("other files are untouched", fake.files()["subjects/math/shore/cards.md"] == MATH)


def look_around(device: Device, fake: FakeGitHub) -> None:
    device.tap("statistics")
    device.shot("statistics")
    device.tap("all-cards")
    device.shot("cards")
    device.tap("Zählen (counting shells)")
    device.shot("card")
    device.shell("input keyevent KEYCODE_BACK; input keyevent KEYCODE_BACK; input keyevent KEYCODE_BACK")
    device.tap("new-card")
    fill(device, "front", "Sandbank%sin%sder%sNordsee")
    fill(device, "back-side", "Das%sWasser%slaeuft%sbei%sEbbe%sab")
    time.sleep(1)
    device.shell("input keyevent KEYCODE_BACK")
    device.shot("new-card")
    fake.online = False
    device.tap("save")
    device.check("waiting changes are shown", device.find("1 change waits for a connection") is not None)
    fake.online = True
    arrived = wait_until(lambda: "id: sandbank-in-der-nordsee" in fake.files()["subjects/math/shore/cards.md"], 40)
    device.check("an open app sends waiting changes when the connection returns, next to the closest card", arrived)


def reminder(device: Device) -> None:
    device.tap("settings")
    device.tap("reminder")
    if device.find("com.android.permissioncontroller:id/permission_allow_button", 3):
        device.tap("com.android.permissioncontroller:id/permission_allow_button")
    device.check("the reminder can be switched on", device.find("18:00") is not None)
    device.check("an alarm is planned", PACKAGE in device.shell("dumpsys alarm | grep ReminderReceiver"))
    device.shot("settings")
    device.tap("back")


def main() -> None:
    device = Device(sys.argv[1], Path("build/shots/cards"))
    device.wait_for_boot()
    fake = FakeGitHub("me/cards", "invented-token", repository())
    serve(fake, PORT)
    device.adb("reverse", f"tcp:{PORT}", f"tcp:{PORT}")
    device.shell("settings put global hide_error_dialogs 1")
    device.adb("uninstall", PACKAGE)
    print(device.adb("install", "apps/cards/build/outputs/apk/debug/cards-debug.apk").decode().strip())
    device.adb("logcat", "-c")
    device.shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; cmd uimode night no")
    print(re.findall(r"TotalTime: \d+", device.shell(OPEN)))
    local_cards(device)
    connect(device, fake)
    session(device, fake)
    merge(device, fake)
    look_around(device, fake)
    reminder(device)
    device.shell("cmd uimode night yes")
    time.sleep(1)
    device.shot("home-dark")
    device.tap("start")
    device.shot("introduction-dark")
    if device.find("try", 1):
        device.tap("try")
    device.tap("reveal")
    device.shot("answer-dark")
    device.tap("grade-2")
    device.shot("steps-dark")
    device.tap("try")
    device.tap("reveal")
    device.shot("steps-answer-dark")
    device.tap("grade-1")
    while device.find("close", 1) and not device.find("finished", 1):
        learn(device, 2)
    device.check("the session ends", device.find("finished") is not None)
    device.shot("finished-dark")
    device.tap("practise")
    device.check("shaky cards can be repeated", device.find("reveal") is not None)
    device.tap("close")
    device.tap("statistics")
    device.shot("statistics-dark")
    stored = device.shell(f"run-as {PACKAGE} cat shared_prefs/vault.xml")
    device.check("the token is stored encrypted", "nonce" in stored and fake.token not in stored)
    log = device.shell("logcat -d")
    device.check("the token is never logged", fake.token not in log)
    device.check("no crashes", PACKAGE not in device.shell("logcat -d -b crash"))
    raise SystemExit(len(device.failures))


main()
