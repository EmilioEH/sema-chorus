"""Talks to a llama.cpp server and keeps the budget.

Both arms go through this one class, so they are charged in the same way.
"""
import json
import math
import time
import urllib.error
import urllib.request


class BudgetExhausted(Exception):
    pass


class WallClockExceeded(Exception):
    """The machine was too slow. The run is thrown out, not scored."""


class Budget:
    """Same limits for both arms: tokens written, and tokens read from scratch.

    Tokens that the server already had in memory (cached) cost almost nothing on
    a phone, so they are logged but not charged.
    """

    def __init__(self, max_written, max_read, max_seconds=None):
        self.max_written = max_written
        self.max_read = max_read
        self.max_seconds = max_seconds
        self.started = time.time()
        self.written = 0
        self.read = 0
        self.cached = 0
        self.calls = 0
        self.last_model = None
        self.model_swaps = 0

    def note_model(self, name):
        if not name:
            return
        if self.last_model is not None and name != self.last_model:
            self.model_swaps += 1
        self.last_model = name

    def left(self):
        return max(0, self.max_written - self.written)

    def check(self, need=64):
        if self.max_seconds and time.time() - self.started > self.max_seconds:
            raise WallClockExceeded()
        if self.left() < need or self.read >= self.max_read:
            raise BudgetExhausted()

    def charge(self, written, read, cached):
        self.written += written
        self.read += read
        self.cached += cached
        self.calls += 1

    def as_dict(self):
        return {"written": self.written, "read": self.read, "cached": self.cached,
                "calls": self.calls, "max_written": self.max_written, "max_read": self.max_read,
                "seconds": round(time.time() - self.started, 1), "model_swaps": self.model_swaps}


class LLM:
    def __init__(self, url, budget, seed=0, log=None, temperature=0.6, timeout=3600, can_think=True,
                 server_model=None, model_name=None):
        self.url = url.rstrip("/")
        self.budget = budget
        self.seed = seed
        self.temperature = temperature
        self.timeout = timeout
        self.can_think = can_think
        self.server_model = server_model
        self.model_name = model_name or server_model or ""
        self.log = log if log is not None else []

    def _post(self, body):
        data = json.dumps(body).encode()
        last = None
        for attempt in range(3):
            req = urllib.request.Request(self.url + "/v1/chat/completions", data=data,
                                         headers={"Content-Type": "application/json"})
            try:
                with urllib.request.urlopen(req, timeout=self.timeout) as r:
                    return json.load(r)
            except urllib.error.HTTPError as e:
                text = e.read().decode(errors="replace")[:500]
                if e.code < 500:
                    raise RuntimeError(f"server said {e.code}: {text}") from e
                last = RuntimeError(f"server said {e.code}: {text}")
            except (urllib.error.URLError, ConnectionError, TimeoutError) as e:
                last = e
            time.sleep(3 * (attempt + 1))
        raise RuntimeError(f"server did not answer: {last}")

    def chat(self, role, messages, max_tokens=4096, think=0, temperature=None, schema=None):
        """One reply. `think` is how many thinking tokens are allowed (0 = off)."""
        if not self.can_think:
            think = 0
        self.budget.check()
        self.budget.note_model(self.model_name)
        cap = min(max_tokens + think, self.budget.left())
        body = {
            "messages": messages,
            "max_tokens": cap,
            "temperature": self.temperature if temperature is None else temperature,
            "top_p": 0.95, "top_k": 20,
            "seed": self.seed * 1000 + self.budget.calls,
            "cache_prompt": True,
            "chat_template_kwargs": {"enable_thinking": think > 0},
        }
        if self.server_model:
            body["model"] = self.server_model
        if think:
            body["thinking_budget_tokens"] = min(think, max(0, cap - 256))
        if schema:
            body["response_format"] = {"type": "json_schema",
                                       "json_schema": {"name": "reply", "strict": True, "schema": schema}}
        t0 = time.time()
        r = self._post(body)
        choice = r["choices"][0]
        text = choice["message"].get("content") or ""
        usage = self._charge(r)
        self.log.append({"role": role, "seconds": round(time.time() - t0, 1), **usage,
                         "finish": choice.get("finish_reason"), "think": think,
                         "prompt_tail": messages[-1]["content"][-1500:], "reply": text,
                         "thoughts": (choice["message"].get("reasoning_content") or "")[:4000]})
        return text, choice.get("finish_reason")

    def _charge(self, r):
        usage = r.get("usage") or {}
        timings = r.get("timings") or {}
        prompt = usage.get("prompt_tokens", 0)
        cached = (usage.get("prompt_tokens_details") or {}).get("cached_tokens",
                                                                timings.get("cache_n", 0)) or 0
        written = usage.get("completion_tokens", 0)
        read = max(0, prompt - cached)
        self.budget.charge(written, read, cached)
        return {"written": written, "read": read, "cached": cached}

    def score_options(self, role, question, options):
        """The design's quick judge: one pass, no essay. Reads how likely each letter is.

        With two options it asks twice with the order swapped, which cancels a
        habit of favouring the first or the last answer.
        """
        orders = [list(range(len(options)))]
        if len(options) == 2:
            orders.append([1, 0])
        totals = [0.0] * len(options)
        for order in orders:
            self.budget.check(need=2)
            self.budget.note_model(self.model_name)
            letters = [chr(65 + i) for i in range(len(order))]
            listed = "\n\n".join(f"{letters[i]}. {options[o]}" for i, o in enumerate(order))
            content = f"{question}\n\n{listed}\n\nAnswer with one letter only."
            body = {
                "messages": [{"role": "user", "content": content}],
                "max_tokens": 1, "temperature": 0, "logprobs": True, "top_logprobs": 20,
                "cache_prompt": True, "chat_template_kwargs": {"enable_thinking": False},
            }
            if self.server_model:
                body["model"] = self.server_model
            r = self._post(body)
            usage = self._charge(r)
            probs = letter_probs(r, letters)
            for i, o in enumerate(order):
                totals[o] += probs[i] / len(orders)
            self.log.append({"role": role, **usage, "prompt_tail": content[-1500:],
                             "reply": json.dumps(dict(zip(letters, [round(p, 3) for p in probs]))),
                             "guessed": len(set(probs)) == 1})
        return totals


def letter_probs(reply, letters):
    content = ((reply["choices"][0].get("logprobs") or {}).get("content")) or []
    found = {l: None for l in letters}
    if content:
        for entry in content[0].get("top_logprobs", []):
            key = entry["token"].strip().upper()
            if key in found:
                p = math.exp(entry["logprob"])
                found[key] = (found[key] or 0) + p
    total = sum(v or 0 for v in found.values())
    if total <= 0:
        return [1 / len(letters)] * len(letters)
    return [(found[l] or 0) / total for l in letters]
