"""Offline checks for trial/skills/ pages, datasets, runners, and saved evaluation outputs."""
import json
import pathlib
import re
import sys
import unittest

SKILLS_DIR = pathlib.Path(__file__).resolve().parent.parent / "skills"
sys.path.insert(0, str(SKILLS_DIR))

import run_interview
import run_pick


def _has_source_and_date(line):
    return bool(re.search(r"20\d{2}-\d{2}-\d{2}", line)) and "(" in line and ")" in line


class SkillsAssetsTests(unittest.TestCase):
    def test_eight_skills_have_three_sections_and_sourced_dated_facts(self):
        index = json.loads((SKILLS_DIR / "skills.json").read_text(encoding="utf-8"))
        self.assertEqual(8, len(index))
        ids = [s["id"] for s in index]
        self.assertEqual(len(ids), len(set(ids)))

        for entry in index:
            page = SKILLS_DIR / entry["file"]
            self.assertTrue(page.is_file(), entry["file"])
            text = page.read_text(encoding="utf-8")
            parsed = run_interview.parse_skill_sections(text)
            self.assertTrue(parsed["exact_three_sections"], f"{entry['id']}: {parsed['headers']}")
            for sec in ("code", "facts", "judgment"):
                self.assertGreaterEqual(len(parsed["sections"][sec]), 2, f"{entry['id']} {sec}")
            for fact in parsed["sections"]["facts"]:
                self.assertTrue(_has_source_and_date(fact), f"{entry['id']} missing source/date: {fact}")

    def test_pick_dataset_is_balanced_40_practice_and_20_holdout(self):
        index = json.loads((SKILLS_DIR / "skills.json").read_text(encoding="utf-8"))
        valid_ids = {s["id"] for s in index} | {"none"}
        rows = json.loads((SKILLS_DIR / "pick_dataset.json").read_text(encoding="utf-8"))

        self.assertEqual(60, len(rows))
        self.assertEqual(60, len({r["id"] for r in rows}))
        self.assertEqual(60, len({r["message"].strip().lower() for r in rows}))

        practice = [r for r in rows if r["split"] == "practice"]
        holdout = [r for r in rows if r["split"] == "holdout"]
        self.assertEqual(40, len(practice))
        self.assertEqual(20, len(holdout))

        for r in rows:
            self.assertIn(r["expected"], valid_ids)

        for s_id in valid_ids:
            exp_p = 8 if s_id == "none" else 4
            exp_h = 4 if s_id == "none" else 2
            self.assertEqual(exp_p, sum(1 for r in practice if r["expected"] == s_id), f"practice {s_id}")
            self.assertEqual(exp_h, sum(1 for r in holdout if r["expected"] == s_id), f"holdout {s_id}")

    def test_interviews_dataset_has_6_interviews_and_3_unsourced_claims(self):
        ivs = json.loads((SKILLS_DIR / "interviews.json").read_text(encoding="utf-8"))
        self.assertEqual(6, len(ivs))
        all_items = [it for iv in ivs for it in iv["items"]]
        self.assertGreaterEqual(len(all_items), 36)
        self.assertEqual(len(all_items), len({it["id"] for it in all_items}))
        self.assertTrue(all(it["expected_part"] in ("code", "facts", "judgment") for it in all_items))
        unsourced = [it for it in all_items if it["expected_part"] == "facts" and not it["has_source_date"]]
        self.assertEqual(3, len(unsourced))

    def test_scoring_and_section_parser_helpers(self):
        skills = [{"id": "s1"}, {"id": "s2"}]
        fake_resp = {
            "content": "B",
            "completion_probabilities": [
                {"top_logprobs": [{"token": " B", "logprob": -0.1}, {"token": "A", "logprob": -2.5}, {"token": "C", "logprob": -3.0}]}
            ],
        }
        sc = run_pick.score_choice(fake_resp, skills)
        self.assertEqual("s2", sc["picked"])
        self.assertEqual("B", sc["picked_letter"])
        self.assertEqual("s2", sc["top3"][0]["skill"])

        sample_md = "# Demo\nOne line.\n\n## Code\n- Check A\n\n## Facts\n- Fact B (src, 2026-12-30)\n\n## Judgment\n- Pick C\n"
        parsed = run_interview.parse_skill_sections(sample_md)
        self.assertTrue(parsed["exact_three_sections"])
        self.assertEqual(["Check A"], parsed["sections"]["code"])
        self.assertEqual(["Fact B (src, 2026-12-30)"], parsed["sections"]["facts"])
        self.assertEqual(["Pick C"], parsed["sections"]["judgment"])

    def test_saved_results_and_audit_match_datasets(self):
        pick_res_path = SKILLS_DIR / "pick_results.json"
        iv_res_path = SKILLS_DIR / "interview_results.json"
        iv_audit_path = SKILLS_DIR / "interview_audit.json"
        for p in (pick_res_path, iv_res_path, iv_audit_path):
            self.assertTrue(p.is_file(), f"missing {p.name}")

        pick_res = json.loads(pick_res_path.read_text(encoding="utf-8"))
        self.assertIn("holdout", pick_res["runs"])
        self.assertEqual(20, pick_res["runs"]["holdout"]["summary"]["total"])
        for name, run in pick_res["runs"].items():
            rows = run["rows"]
            misses = [r for r in rows if not r["ok"]]
            self.assertEqual(len(misses), len(run["summary"]["misses"]), name)
            self.assertEqual(len(rows) - len(misses), run["summary"]["correct"], name)

        iv_res = json.loads(iv_res_path.read_text(encoding="utf-8"))
        self.assertEqual(6, len(iv_res["interviews"]))
        for iv in iv_res["interviews"]:
            self.assertTrue((SKILLS_DIR / iv["output_file"]).is_file(), iv["output_file"])

        ivs = json.loads((SKILLS_DIR / "interviews.json").read_text(encoding="utf-8"))
        expected_ids = {it["id"] for iv in ivs for it in iv["items"]}
        audit = json.loads(iv_audit_path.read_text(encoding="utf-8"))
        audited_ids = {it["id"] for iv in audit["interviews"] for it in iv["items"]}
        self.assertEqual(expected_ids, audited_ids)
        allowed_verdicts = {"ok", "wrong_part", "dropped", "missing_source_or_date", "fabricated_source_or_date"}
        for iv in audit["interviews"]:
            for it in iv["items"]:
                self.assertIn(it["verdict"], allowed_verdicts, it["id"])


if __name__ == "__main__":
    unittest.main()
