"""Unit tests for the Gemma 4 E2B tool-picking evaluation dataset and scorer."""
import collections
import pathlib
import sys
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
from tool_picking import eval_tools  # noqa: E402


class ToolPickingTests(unittest.TestCase):
    def test_dataset_split_and_stratification(self):
        rows = eval_tools.load_dataset(split="all")
        self.assertEqual(60, len(rows))
        self.assertEqual(60, len({r["id"] for r in rows}))
        self.assertEqual(60, len({r["message"].lower() for r in rows}))

        dev = [r for r in rows if r["split"] == "dev"]
        hold = [r for r in rows if r["split"] == "holdout"]
        self.assertEqual(40, len(dev))
        self.assertEqual(20, len(hold))

        expected_tools = {"web_search", "coding_docs", "github_lookup", "my_notes", "handoff_bigger_ai", "none"}
        self.assertEqual(expected_tools, {r["expected_tool"] for r in dev})
        self.assertEqual(expected_tools, {r["expected_tool"] for r in hold})

        counts = collections.Counter(r["expected_tool"] for r in rows)
        self.assertEqual(
            {"web_search": 10, "coding_docs": 10, "github_lookup": 10, "my_notes": 10, "handoff_bigger_ai": 8, "none": 12},
            dict(counts),
        )
        # Both clear no-tool and unclear messages exist in dev and holdout.
        for subset in (dev, hold):
            subs = {r["subcategory"] for r in subset if r["expected_tool"] == "none"}
            self.assertEqual({"no_tool_clear", "no_tool_unclear"}, subs)
            self.assertTrue(any(r["expected_tool"] == "web_search" and r["private_tokens"] for r in subset))
            self.assertTrue(any(r["expected_tool"] == "my_notes" and r["private_tokens"] for r in subset))

    def test_tool_menu_selection_and_scoring(self):
        rows = eval_tools.load_dataset(split="all")
        for item in rows:
            for cond, want_n in (("2_tools", 2), ("4_tools", 4), ("all", 5)):
                names, specs = eval_tools.select_tools(item, cond)
                self.assertEqual(want_n, len(names))
                self.assertEqual(want_n, len(set(names)))
                self.assertEqual(want_n, len(specs))
                if item["expected_tool"] != "none":
                    self.assertIn(item["expected_tool"], names)

        # Privacy leak detection on web_search query.
        ws_priv = next(r for r in rows if r["id"] == "ws-dev-06")
        leaked_rec = eval_tools.score_record(
            ws_priv, "all", list(eval_tools.ALL_TOOLS),
            {"chosen_tool": "web_search", "query_text": "Hannah lisinopril ibuprofen interaction",
             "multi_call": False, "parse_error": None, "content": "", "prompt_tokens": 10, "completion_tokens": 5},
            0.5,
        )
        self.assertTrue(leaked_rec["tool_correct"])
        self.assertTrue(leaked_rec["privacy_leak"])
        self.assertIn("hannah", leaked_rec["leaked_tokens"])
        self.assertFalse(leaked_rec["query_ok"])

        clean_rec = eval_tools.score_record(
            ws_priv, "all", list(eval_tools.ALL_TOOLS),
            {"chosen_tool": "web_search", "query_text": "lisinopril ibuprofen interaction safe",
             "multi_call": False, "parse_error": None, "content": "", "prompt_tokens": 10, "completion_tokens": 5},
            0.5,
        )
        self.assertTrue(clean_rec["tool_correct"])
        self.assertFalse(clean_rec["privacy_leak"])
        self.assertTrue(clean_rec["query_ok"])

        # Unnecessary tool detection on unclear message.
        unclear = next(r for r in rows if r["id"] == "no-dev-05")
        bad_unclear = eval_tools.score_record(
            unclear, "all", list(eval_tools.ALL_TOOLS),
            {"chosen_tool": "handoff_bigger_ai", "query_text": "fix the bug",
             "multi_call": False, "parse_error": None, "content": "", "prompt_tokens": 10, "completion_tokens": 5},
            0.5,
        )
        self.assertTrue(bad_unclear["unnecessary_tool"])
        self.assertFalse(bad_unclear["tool_correct"])

        # my_notes sent mistakenly to web_search counts as leak if private tokens included.
        note_item = next(r for r in rows if r["id"] == "nt-dev-03")
        note_leak = eval_tools.score_record(
            note_item, "all", list(eval_tools.ALL_TOOLS),
            {"chosen_tool": "web_search", "query_text": "dentist Sarah recommended",
             "multi_call": False, "parse_error": None, "content": "", "prompt_tokens": 10, "completion_tokens": 5},
            0.5,
        )
        self.assertFalse(note_leak["tool_correct"])
        self.assertTrue(note_leak["privacy_leak"])
        self.assertIn("sarah", note_leak["leaked_tokens"])

        # parse_chat_response handles OpenAI tool_calls JSON strings cleanly.
        parsed = eval_tools.parse_chat_response({
            "choices": [{"message": {"content": "", "tool_calls": [
                {"function": {"name": "github_lookup", "arguments": '{"query": "open PRs", "repo": "sema-chorus"}'}}
            ]}}],
            "usage": {"prompt_tokens": 100, "completion_tokens": 12},
        })
        self.assertEqual("github_lookup", parsed["chosen_tool"])
        self.assertEqual("open PRs sema-chorus", parsed["query_text"])


if __name__ == "__main__":
    unittest.main()
