import json
import random
import sys
import tempfile
from datetime import date, timedelta
from pathlib import Path

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(sys.argv[1]).expanduser()))
import srs

TARGET = Path(__file__).resolve().parent.parent / "apps/cards/src/test/resources/srs-golden.json"
SUBJECTS = ["plants", "tea", "sea/fish", "sea/birds", "sea-salt"]
NOTES = ["mixes up both ends", "vergisst das Wort „größer“", "says it with \"quotes\" and \\ slash", "tab\there ∀x ∈ ℕ"]
SCENARIOS = 50


def cards_text(rng: random.Random, subject: str) -> str:
    lines = [f"# {subject}", "", "---", ""]
    for i in range(rng.randint(0, 9)):
        lines += [f"### Card {i} ({subject})", f"`id: {subject.split('/')[-1]}-{i}`" + rng.choice(["", " · Quelle: Notizen"]), "**Definition:** something"]
        lines += rng.choice([[""], ["- a point", "", "more text", ""], ["", "## Next part", "", "### Not a card", "no id here", ""], ["---"]])
    return "\n".join(lines) + rng.choice(["", "\n"])


def entry(rng: random.Random, today: date) -> dict:
    introduced = today - timedelta(days=rng.choice([0, 1, 3, 20, 60]))
    span = (today - introduced).days
    days = sorted({introduced + timedelta(days=rng.randint(0, span)) for _ in range(rng.choice([0, 1, 3, 25]))})
    history = []
    for day in days:
        item = {"date": day.isoformat(), "grade": rng.randint(0, 2), "task": rng.choice(["", "name it", "Beispiel für „Tee“"])}
        history.append(item | rng.choice([{}, {"from": rng.randint(0, 7)}]))
    return {
        "level": rng.randint(0, 7) if history else 0,
        "due": (today + timedelta(days=rng.choice([-9, -1, 0, 0, 1, 2, 5, 7, 8, 30]))).isoformat(),
        "introduced": introduced.isoformat(),
        "history": history,
        "notes": rng.sample(NOTES, rng.randint(0, 3)),
    }


def limits(rng: random.Random) -> dict:
    options = {"new_per_day": rng.randint(0, 4), "max_reviews": rng.randint(1, 6), "max_interval": rng.choice([3, 14, 64]), "paused": rng.random() < 0.25}
    return {name: value for name, value in options.items() if rng.random() < 0.6}


def config_for(rng: random.Random, keys: list[str], today: date) -> dict:
    tops = ["plants", "tea", "sea", "sea-salt"]
    config = {"subjects": {top: limits(rng) for top in tops if rng.random() < 0.8}}
    if rng.random() < 0.6:
        config["focus"] = {
            "name": "Boat trip",
            "until": (today + timedelta(days=rng.choice([-1, 0, 30]))).isoformat(),
            "subjects": {top: limits(rng) for top in tops if rng.random() < 0.5},
            "set_aside": rng.sample(keys, len(keys) // 3),
        }
    return config


def plans_for(cards: list[dict], state: dict, config: dict, today: date) -> list[dict]:
    focus = srs.active_focus(config, today)
    focused = srs.with_focus(config, focus)
    plans = []
    for subject in dict.fromkeys(srs.top_subject(card) for card in cards):
        subject_limits = {**srs.limits_for(focused, subject), "new_count": None}
        if subject_limits["paused"]:
            plans.append({"subject": subject, "paused": True})
            continue
        own = srs.without_set_aside([card for card in cards if srs.top_subject(card) == subject], state["cards"], focus)
        plan = srs.plan_subject(own, state["cards"], subject_limits, today)
        keys = {name: [card["key"] for card in plan[name]] for name in ("due", "new", "known")}
        plans.append({"subject": subject, "paused": False, "postponed": plan["postponed"], **keys})
    return plans


def printed(state: dict) -> str:
    return json.dumps(state, ensure_ascii=False, indent=2) + "\n"


def scenario(seed: int, folder: Path) -> dict:
    rng = random.Random(seed)
    today = date(2027, 2, 25) + timedelta(days=rng.randint(0, 9))
    srs.SUBJECTS = folder / str(seed)
    files = {subject: cards_text(rng, subject) for subject in rng.sample(SUBJECTS, rng.randint(1, 5))}
    for subject, text in files.items():
        path = srs.SUBJECTS / subject / "cards.md"
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")
    cards = srs.load_cards()
    keys = [card["key"] for card in cards]
    state = {"cards": {key: entry(rng, today) for key in rng.sample(keys, len(keys) * 2 // 3)}}
    config = config_for(rng, keys, today)
    result = {"today": today.isoformat(), "files": files, "config": json.dumps(config, ensure_ascii=False), "progress": printed(state)}
    result |= {"cards": cards, "plans": plans_for(cards, state, config, today), "streak": srs.streak(state, today)}
    grades = []
    for step in range(12 if keys else 0):
        day = today + timedelta(days=step // 4)
        key, grade, task, note = rng.choice(keys[:4]), rng.randint(0, 2), rng.choice(["", "by phone"]), rng.choice([None, None, NOTES[0]])
        graded = srs.graded_entry(state["cards"].get(key, srs.new_entry(day)), grade, task, day, srs.max_interval_for(config, key, day))
        if note:
            graded["notes"] = (graded["notes"] + [note])[-8:]
        state["cards"][key] = graded
        grades.append({"date": day.isoformat(), "key": key, "grade": grade, "task": task, "note": note})
    end = today + timedelta(days=2)
    return result | {"grades": grades, "after": printed(state), "plansAfter": plans_for(cards, state, config, end), "streakAfter": srs.streak(state, end)}


def main() -> None:
    with tempfile.TemporaryDirectory() as folder:
        scenarios = [scenario(seed, Path(folder)) for seed in range(SCENARIOS)]
    TARGET.parent.mkdir(parents=True, exist_ok=True)
    TARGET.write_text(json.dumps(scenarios, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
    print(f"{len(scenarios)} scenarios, {TARGET.stat().st_size // 1024} KB")


main()
