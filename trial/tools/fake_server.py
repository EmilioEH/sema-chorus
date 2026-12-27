"""A stand-in for the llama.cpp server, to test the harness without a model.

It answers like a model of a chosen quality:
  oracle   writes the reference solution
  clumsy   first breaks something, then fixes it when told
  silent   talks but never changes a file
  greedy   the team's builder also grabs files it does not own
"""
import json
import pathlib
import re
import sys
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

TASKS = pathlib.Path(__file__).resolve().parent.parent / "tasks"


def solution_for(text):
    for folder in TASKS.iterdir():
        request = (folder / "request.md").read_text(encoding="utf-8").strip()
        if request[:200] in text:
            return {p.relative_to(folder / "solution").as_posix(): p.read_text(encoding="utf-8")
                    for p in sorted((folder / "solution").rglob("*")) if p.is_file()}
    raise ValueError("no task matches this request")


def tags(files):
    return "\n".join(f'<write path="{n}">\n{t}</write>' for n, t in files.items())


class Brain:
    def __init__(self, mode="oracle", tokens_per_reply=None):
        self.mode, self.tokens = mode, tokens_per_reply
        self.requests = []

    def answer(self, body):
        self.requests.append(body)
        messages = body["messages"]
        text = "\n".join(m["content"] for m in messages)
        last = messages[-1]["content"]
        if body.get("logprobs"):
            # Prefers the option that says GOOD, otherwise the first letter a bit.
            m = re.search(r"^([A-Z])\. .*GOOD", last, re.M)
            best = m.group(1) if m else "A"
            others = [c for c in "ABC" if c != best]
            return best, [(best, -0.2), (others[0], -2.0), (others[1], -3.0)]
        schema = (body.get("response_format") or {}).get("json_schema", {}).get("schema", {})
        if "steps" in schema.get("properties", {}):
            files = list(solution_for(text))
            half = max(1, len(files) // 2)
            steps = [files[:half], files[half:]] if len(files) > 2 else [files]
            return json.dumps({"contracts": "none", "steps": [
                {"title": f"Part {i + 1}", "files": f, "what_to_do": "write it", "done_when": ["it works"]}
                for i, f in enumerate(steps)]}), None
        if "problems" in schema.get("properties", {}):
            return json.dumps({"problems": []}), None
        if self.mode == "silent":
            return "I would start by thinking about the design.", None
        if "You said you are finished" in last:
            return "<done/>", None
        if "Do not write any tags yet" in last:
            return "The script has a typo. I will write it again. GOOD", None
        files = solution_for(text)
        owned = re.search(r"^Files you own: (.*)$", text, re.M)
        mine = {n: t for n, t in files.items() if not owned or n in owned.group(1).split(", ")}
        if self.mode == "greedy" and owned:
            mine = {**mine, ".github/workflows/x.yml": "no", "../../etc/x": "no",
                    **{f"extra{i}.txt": "x\n" for i in range(5)}}
        if self.mode == "clumsy" and not any(m["role"] == "assistant" for m in messages) \
                and "You already started" not in text and "You have already done part" not in text:
            bad = {n: (t + "\nthis is not code (\n" if n.endswith((".js", ".kt")) else
                       t.replace("</body>", "<script>nope(</script></body>")) for n, t in mine.items()}
            return tags(bad) + "\n<done/>", None
        return tags(mine) + "\n<done/>", None


def make_server(brain, port=0):
    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *a):
            pass

        def do_POST(self):
            body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
            text, probs = brain.answer(body)
            prompt = sum(len(m["content"]) for m in body["messages"]) // 4
            wrote = 1 if probs else (brain.tokens or max(1, len(text) // 4))
            finish = "stop"
            if wrote > body["max_tokens"]:
                text, wrote, finish = text[:body["max_tokens"] * 4], body["max_tokens"], "length"
            choice = {"index": 0, "finish_reason": finish, "message": {"role": "assistant", "content": text}}
            if probs:
                choice["logprobs"] = {"content": [{"token": text, "logprob": probs[0][1], "top_logprobs": [
                    {"token": t, "logprob": p} for t, p in probs]}]}
            data = json.dumps({"choices": [choice], "usage": {
                "prompt_tokens": prompt, "completion_tokens": wrote,
                "prompt_tokens_details": {"cached_tokens": prompt // 2}}}).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

    server = ThreadingHTTPServer(("127.0.0.1", port), Handler)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    return server, f"http://127.0.0.1:{server.server_port}"


if __name__ == "__main__":
    s, url = make_server(Brain(sys.argv[1] if len(sys.argv) > 1 else "oracle"), 8080)
    print(url, flush=True)
    threading.Event().wait()
