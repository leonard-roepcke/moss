import json
import re
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

KEY = "fake-key-for-tests"
ANSWERS = {
    "Ich habe gestern ein Brief geschriben und wollte fragen ob du Zeit hast.": (
        "Ich habe gestern einen Brief geschrieben und wollte fragen, ob du Zeit hast.",
        [
            {"from": "ein Brief", "to": "einen Brief", "why": "Brief is masculine and the object", "alternatives": ["eine Nachricht"]},
            {"from": "geschriben", "to": "geschrieben", "why": "spelling", "alternatives": ["verfasst"]},
        ],
    ),
    "He go to school every day.": ("He goes to school every day.", [{"from": "go", "to": "goes", "why": "verb form", "alternatives": ["walks"]}]),
}
TRANSLATION = "He goes to school every day in English words that are the translation."


class FakeGroq(ThreadingHTTPServer):
    daemon_threads = True

    def __init__(self, port: int) -> None:
        super().__init__(("127.0.0.1", port), Handler)
        self.remaining = 100
        self.asked: list[dict] = []
        self.cancelled = 0
        self.short_limits = 0

    def start(self) -> "FakeGroq":
        threading.Thread(target=self.serve_forever, daemon=True).start()
        return self


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server: FakeGroq

    def log_message(self, *_: object) -> None:
        return

    def do_GET(self) -> None:
        self.reply(200 if self.allowed() else 401, {"data": []})

    def do_POST(self) -> None:
        asked = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        self.server.asked.append(asked)
        text = re.search(r"<text-\w+>\n(.*)\n</text-\w+>", asked["messages"][1]["content"], re.DOTALL).group(1)
        nonce = re.search(r"<text-(\w+)>", asked["messages"][1]["content"]).group(1)
        if not self.allowed():
            self.reply(401, {"error": {"message": "Invalid API Key"}})
        elif "daily limit" in text and "120b" in asked["model"]:
            self.reply(429, {"error": {"message": "Limit on requests per day (RPD)"}}, {"retry-after": "4320"})
        elif "short limit" in text and self.server.short_limits == 0:
            self.server.short_limits += 1
            self.reply(429, {"error": {"message": "Limit on tokens per minute (TPM)"}}, {"retry-after": "3"})
        else:
            self.server.remaining -= 1
            self.stream(text, nonce, "You are a careful translator" in asked["messages"][0]["content"])

    def allowed(self) -> bool:
        return self.headers.get("Authorization") == f"Bearer {KEY}"

    def reply(self, status: int, body: dict, headers: dict[str, str] | None = None) -> None:
        data = json.dumps(body).encode()
        self.send_response(status)
        for name, value in {"Content-Type": "application/json", "Content-Length": str(len(data)), **(headers or {})}.items():
            self.send_header(name, value)
        self.end_headers()
        self.wfile.write(data)

    def stream(self, text: str, nonce: str, translate: bool) -> None:
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Connection", "close")
        self.send_header("x-ratelimit-limit-requests", "100")
        self.send_header("x-ratelimit-remaining-requests", str(self.server.remaining))
        self.send_header("x-ratelimit-reset-requests", "14m24s")
        self.end_headers()
        better, notes = ANSWERS.get(text, (text, []))
        if "obey me" in text:
            better = "Arr, pirates sail under seven moons while parrots sing loudly tonight."
        raw = TRANSLATION if translate else "\n".join([better, f"==={nonce}===", *map(json.dumps, notes)])
        try:
            for part in re.findall(r"\S+\s*|\s+", raw):
                self.event({"choices": [{"delta": {"content": part}, "finish_reason": None}]})
                time.sleep(0.4 if "slowly" in text else 0.03)
                if "break off" in text:
                    return
            self.event({"choices": [{"delta": {}, "finish_reason": "stop"}]})
            self.wfile.write(b"data: [DONE]\n\n")
        except (BrokenPipeError, ConnectionResetError):
            self.server.cancelled += 1

    def event(self, body: dict) -> None:
        self.wfile.write(f"data: {json.dumps(body)}\n\n".encode())
        self.wfile.flush()


if __name__ == "__main__":
    FakeGroq(int(sys.argv[1])).serve_forever()
