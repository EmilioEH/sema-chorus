"""Talks to one llama.cpp server with the model's own thinking and tool calls, and writes everything down."""
import hashlib
import json
import os
import pathlib
import re
import time
import urllib.error
import urllib.request

from . import saved


class OutOfTime(Exception):
    pass


def going_round(tail):
    """The same piece at least six times in a row at the end, and it isn't just spaces."""
    m = re.search(r"(.{8,140}?)\1{5,}.{0,140}$", tail, re.S)
    return bool(m and re.search(r"\w{3}", m[1]))


class Model:
    def __init__(self, url, cfg, name, deadline, log, seed=1):
        self.url, self.cfg, self.name, self.deadline, self.log, self.seed = url.rstrip("/"), cfg, name, deadline, log, seed
        self.calls = self.wrote = self.read = self.cached = 0
        self.busy = 0.0

    def chat(self, messages, tools=None, max_tokens=6000, think=3000, schema=None, temperature=None, role="coder", choice="auto", effort=None, watch=False, blocks=0):
        """Returns the reply as {content, thoughts, tool_calls, finish, used}. used = tokens in memory after it."""
        left = self.deadline - time.time()
        if left < 60:
            raise OutOfTime()
        kwargs = dict(self.cfg.get("kwargs") or {})
        if not think:
            kwargs.update(enable_thinking=False)
            if self.cfg.get("keep_effort"):  # Qwen4's own form refuses "no thinking" next to an effort
                kwargs.pop("reasoning_effort", None)
        if effort and "reasoning_effort" in kwargs and not self.cfg.get("keep_effort"):
            kwargs["reasoning_effort"] = effort
        self.calls += 1
        body = {"messages": messages, "max_tokens": max_tokens + (think or 0), "cache_prompt": True,
                "temperature": self.cfg.get("temperature", 0.6) if temperature is None else temperature,
                "top_p": 0.95, "top_k": 20, "seed": self.seed * 1000 + self.calls, "chat_template_kwargs": kwargs}
        if think:
            body["thinking_budget_tokens"] = think
        if tools:
            body.update(tools=tools, tool_choice=choice, parallel_tool_calls=True)
        if schema:
            body["response_format"] = {"type": "json_schema", "json_schema": {"name": "reply", "strict": True, "schema": schema}}
        t0 = time.time()
        # Only for working on the code here: the same question with the same dice gets the answer it got before. Scores are never made with it.
        kept = os.environ.get("NIGHT_KEPT") and pathlib.Path(os.environ["NIGHT_KEPT"]) / (hashlib.sha256(json.dumps([self.name, body, blocks], sort_keys=True).encode()).hexdigest()[:24] + ".json")
        if kept and kept.is_file():
            r = json.loads(kept.read_text())
        else:
            r = saved.once("answer", [self.name, body, blocks], lambda: self._stream(body, left, blocks) if (schema or watch) and not tools else self._post(body, left))
            if kept:
                kept.write_text(json.dumps(r))
        ch, u, tm = r["choices"][0], r.get("usage") or {}, r.get("timings") or {}
        msg = ch["message"]
        out = {"content": msg.get("content") or "", "thoughts": msg.get("reasoning_content") or "",
               "tool_calls": msg.get("tool_calls") or [], "finish": ch.get("finish_reason"),
               "used": u.get("prompt_tokens", 0) + u.get("completion_tokens", 0)}
        if tools and not out["tool_calls"]:
            out["tool_calls"] = stray_calls(out["content"] or out["thoughts"][-3000:], [t["function"]["name"] for t in tools])
        secs = time.time() - t0
        self.busy += secs
        cached = tm.get("cache_n", (u.get("prompt_tokens_details") or {}).get("cached_tokens", 0)) or 0
        self.wrote += u.get("completion_tokens", 0)
        self.cached += cached
        self.read += max(0, u.get("prompt_tokens", 0) - cached)
        self.log.append({"model": self.name, "role": role, "seconds": round(secs, 1), "wrote": u.get("completion_tokens", 0),
                         "read": max(0, u.get("prompt_tokens", 0) - cached), "cached": cached, "letters": sum(len(str(m.get("content"))) for m in messages), "at": round(t0), "finish": out["finish"],
                         "asked": str(messages[-1].get("content"))[-4000:], "thoughts": out["thoughts"][:12000], "said": out["content"][:12000],
                         "calls": [[c["function"]["name"], c["function"]["arguments"]] for c in out["tool_calls"]]})
        return out

    def _stream(self, body, left, blocks=0):
        """Like _post, but reads along and stops the model when it says the same thing over and over, or when it has written so many blocks of code."""
        data = json.dumps({**body, "stream": True, "stream_options": {"include_usage": True}}).encode()
        said, thoughts, seen, end, stop = [], [], 0, {}, None
        req = urllib.request.Request(self.url + "/v1/chat/completions", data=data, headers={"Content-Type": "application/json"})
        try:
            with urllib.request.urlopen(req, timeout=max(60, left)) as f:
                for row in f:
                    if not row.startswith(b"data: ") or b"[DONE]" in row:
                        continue
                    d = json.loads(row[6:])
                    if d.get("error"):
                        return self._post(body, left)
                    end = {**end, **{k: d[k] for k in ("usage", "timings") if d.get(k)}}
                    for ch in d.get("choices") or []:
                        stop = ch.get("finish_reason") or stop
                        said.append(ch["delta"].get("content") or "")
                        thoughts.append(ch["delta"].get("reasoning_content") or "")
                    seen += 1
                    if seen % 64 == 0 and going_round("".join(said)[-900:]):
                        stop = "loop"
                        break
                    if blocks and "`" in said[-1] + "".join(said[-3:]) and len(re.findall(r"^[ \t]*```", "".join(said), re.M)) >= 2 * blocks:
                        stop = "stop"
                        break
        except (urllib.error.URLError, ConnectionError, TimeoutError):
            return self._post(body, left)  # knows what each kind of trouble means
        end.setdefault("usage", {"completion_tokens": seen, "prompt_tokens": 0})
        return {"choices": [{"message": {"content": "".join(said), "reasoning_content": "".join(thoughts)}, "finish_reason": stop}], **end}

    def _post(self, body, left):
        data, last = json.dumps(body).encode(), None
        for attempt in range(3):
            req = urllib.request.Request(self.url + "/v1/chat/completions", data=data, headers={"Content-Type": "application/json"})
            try:
                with urllib.request.urlopen(req, timeout=max(60, left)) as f:
                    return json.load(f)
            except urllib.error.HTTPError as e:
                text = e.read().decode(errors="replace")[:600]
                last = RuntimeError(f"the server said {e.code}: {text}")
                if e.code == 400 and "context" in text.lower():
                    raise TooLong(text) from e
            except (urllib.error.URLError, ConnectionError, TimeoutError) as e:
                last = e
                if time.time() > self.deadline - 60:
                    raise OutOfTime() from e
            time.sleep(5 * (attempt + 1))
        raise RuntimeError(f"no answer from the model: {last}")

    def as_dict(self):
        return {"model": self.name, "calls": self.calls, "wrote": self.wrote, "read": self.read, "cached": self.cached, "busy": round(self.busy)}


class TooLong(Exception):
    pass


def stray_calls(text, names):
    """Tool calls that were written as plain text, in the two shapes small models fall back to."""
    out = []
    for m in re.finditer(r"<tool_call>\s*(\{.*?\})\s*</tool_call>", text, re.S):
        try:
            d = json.loads(m.group(1))
            if d.get("name") in names:
                out.append(_call(d["name"], d.get("arguments") or d.get("parameters") or {}))
        except json.JSONDecodeError:
            pass
    if not out:
        for m in re.finditer(r"<function=(\w+)>(.*?)</function>", text, re.S):
            if m.group(1) in names:
                args = {k: v.strip("\n") for k, v in re.findall(r"<parameter=(\w+)>(.*?)</parameter>", m.group(2), re.S)}
                out.append(_call(m.group(1), args))
    return out


def _call(name, args):
    return {"id": f"call_{abs(hash((name, str(args)))) % 10 ** 8}", "type": "function",
            "function": {"name": name, "arguments": json.dumps(args)}}


def load(text):
    """Reads JSON out of a reply, with or without a code fence around it."""
    text = re.sub(r"^\s*```\w*\n|\n?```\s*$", "", (text or "").strip())
    try:
        return json.loads(text)
    except json.JSONDecodeError:
        m = re.search(r"\{.*\}", text, re.S)
        try:
            return json.loads(m.group(0)) if m else None
        except json.JSONDecodeError:
            return None
