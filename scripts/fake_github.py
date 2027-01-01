import hashlib
import json
import re
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


def digest(kind: str, text: str) -> str:
    body = text.encode()
    return hashlib.sha1(f"{kind} {len(body)}\0".encode() + body).hexdigest()


class FakeGitHub:
    def __init__(self, repository: str, token: str, files: dict[str, str]) -> None:
        self.root = f"/repos/{repository}"
        self.token = token
        self.online = True
        self.blobs: dict[str, str] = {}
        self.trees: dict[str, dict[str, str]] = {}
        self.commits: dict[str, dict] = {}
        self.head = ""
        self.push(files, "start")

    def files(self) -> dict[str, str]:
        return {path: self.blobs[sha] for path, sha in self.trees[self.commits[self.head]["tree"]].items()} if self.head else {}

    def push(self, changes: dict[str, str], message: str) -> None:
        self.head = self.commit(self.tree(self.files() | changes), self.head, message)

    def history(self) -> list[str]:
        shas, sha = [], self.head
        while sha:
            shas.append(sha)
            sha = self.commits[sha]["parent"]
        return shas

    def tree(self, files: dict[str, str]) -> str:
        entries = {path: digest("blob", text) for path, text in files.items()}
        self.blobs |= {digest("blob", text): text for text in files.values()}
        sha = digest("tree", json.dumps(entries, sort_keys=True))
        self.trees[sha] = entries
        return sha

    def commit(self, tree: str, parent: str, message: str) -> str:
        sha = digest("commit", f"{tree} {parent} {len(self.commits)}")
        self.commits[sha] = {"tree": tree, "parent": parent, "message": message}
        return sha

    def answer(self, method: str, route: str, body: dict) -> tuple[int, dict | str]:
        last = route.split("?")[0].rsplit("/", 1)[-1]
        if method == "PATCH":
            if self.commits[body["sha"]]["parent"] != self.head:
                return 422, {"message": "Update is not a fast forward"}
            self.head = body["sha"]
            return 200, {}
        if method == "POST" and route == "/git/trees":
            base = {path: self.blobs[sha] for path, sha in self.trees[body["base_tree"]].items()}
            return 201, {"sha": self.tree(base | {item["path"]: item["content"] for item in body["tree"]})}
        if method == "POST":
            return 201, {"sha": self.commit(body["tree"], body["parents"][0], body["message"])}
        if route == "/git/ref/heads/main":
            return 200, {"object": {"sha": self.head}}
        if route.startswith("/git/commits/"):
            return 200, {"tree": {"sha": self.commits[last]["tree"]}}
        if route.startswith("/git/trees/"):
            return 200, {"truncated": False, "tree": [{"path": path, "type": "blob", "sha": sha} for path, sha in self.trees[last].items()]}
        if route.startswith("/git/blobs/"):
            return 200, self.blobs[last]
        compared = re.fullmatch(r"/compare/(\w+)\.\.\.main", route)
        if compared:
            sha = compared.group(1)
            return 200, {"status": "identical" if sha == self.head else "ahead" if sha in self.history() else "diverged"}
        return 404, {}


def serve(fake: FakeGitHub, port: int) -> None:
    class Handler(BaseHTTPRequestHandler):
        def handle_request(self) -> None:
            if not fake.online:
                self.connection.close()
                return
            body = json.loads(self.rfile.read(int(self.headers.get("Content-Length") or 0)) or "{}")
            if self.headers.get("Authorization") != f"Bearer {fake.token}":
                status, content = 401, {"message": "Bad credentials"}
            elif not self.path.startswith(fake.root + "/"):
                status, content = 404, {}
            else:
                status, content = fake.answer(self.command, self.path.removeprefix(fake.root), body)
            data = (content if isinstance(content, str) else json.dumps(content)).encode()
            self.send_response(status)
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        do_GET = do_POST = do_PATCH = handle_request

        def log_message(self, *_: object) -> None:
            pass

    threading.Thread(target=ThreadingHTTPServer(("127.0.0.1", port), Handler).serve_forever, daemon=True).start()
