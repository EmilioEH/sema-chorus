"""Proves every Android real job under trial/real_tasks/:
  - start commit passes existing non-screenshot tests and fails hidden checks
  - real change (or reference solution) passes existing tests and passes all hidden checks
  - jobs marked saves_screenshots produce non-empty cover and inner PNGs
"""
import pathlib
import shutil
import subprocess
import sys
import tempfile
import time

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
from sema_trial import android_repo, checks, run  # noqa: E402


def _sync_preserve_gradle(src, dst):
    dst = pathlib.Path(dst)
    dst.mkdir(parents=True, exist_ok=True)
    subprocess.run(
        [
            "rsync", "-a", "--delete",
            "--exclude=build",
            "--exclude=.gradle",
            "--exclude=local.properties",
            "--exclude=app/build",
            "--exclude=app/libs",
            f"{src}/", f"{dst}/",
        ],
        check=True,
    )
    lp = pathlib.Path(src) / "local.properties"
    if lp.is_file():
        shutil.copy2(lp, dst / "local.properties")
    src_libs = pathlib.Path(src) / "app" / "libs"
    if src_libs.is_dir():
        dst_libs = dst / "app" / "libs"
        dst_libs.mkdir(parents=True, exist_ok=True)
        for f in src_libs.glob("*.aar"):
            shutil.copy2(f, dst_libs / f.name)


def prove_one(name, prove_root, shot_root):
    task = run.load_task(name)
    t0 = time.monotonic()
    key = (task.get("repo") or name).replace("/", "__")
    warm_work = prove_root / f"warm-{key}"
    stage = prove_root / f"stage-{name}"
    problems = []

    # 1. Start state
    android_repo.prepare_android_workspace(task, stage)
    _sync_preserve_gradle(stage, warm_work)
    start_vis_ok, start_vis_msg = checks.visible(task, warm_work)
    if not start_vis_ok:
        problems.append(f"start visible FAILED: {start_vis_msg}")
    start_hid = checks.hidden(task, warm_work)
    if start_hid["passed"] >= start_hid["total"]:
        problems.append(f"start hidden unexpectedly passed {start_hid['passed']}/{start_hid['total']}")

    # 2. Real change / reference solution
    commit_override = task.get("real_commit") or "solution"
    android_repo.prepare_android_workspace(task, stage, commit_override=commit_override)
    _sync_preserve_gradle(stage, warm_work)
    real_vis_ok, real_vis_msg = checks.visible(task, warm_work)
    if not real_vis_ok:
        problems.append(f"real visible FAILED: {real_vis_msg}")
    shot_dir = shot_root / name if task.get("saves_screenshots") else None
    if shot_dir and shot_dir.exists():
        shutil.rmtree(shot_dir)
    real_hid = checks.hidden(task, warm_work, screenshot_out=shot_dir)
    if real_hid["passed"] != real_hid["total"] or len(real_hid["results"]) != real_hid["total"]:
        fails = [r for r in real_hid["results"] if not r["ok"]]
        problems.append(f"real hidden {real_hid['passed']}/{real_hid['total']}: {fails}")

    pngs = []
    if task.get("saves_screenshots"):
        pngs = sorted(p.name for p in (shot_dir.glob("*.png") if shot_dir and shot_dir.is_dir() else []) if p.stat().st_size > 0)
        has_cover = any("cover" in n for n in pngs)
        has_inner = any("inner" in n for n in pngs)
        if not (has_cover and has_inner):
            problems.append(f"missing cover/inner screenshots, saw {pngs}")

    shutil.rmtree(stage, ignore_errors=True)
    elapsed = round(time.monotonic() - t0, 1)
    return {
        "name": name,
        "warm_work": warm_work,
        "start_vis": start_vis_ok,
        "start_hid": f"{start_hid['passed']}/{start_hid['total']}",
        "real_vis": real_vis_ok,
        "real_hid": f"{real_hid['passed']}/{real_hid['total']}",
        "pngs": len(pngs),
        "elapsed": elapsed,
        "problems": problems,
    }


def check_mutations_one(name, prove_root):
    import json
    task = run.load_task(name)
    cases_path = pathlib.Path(task["dir"]) / "checker_cases.json"
    if not cases_path.is_file():
        return name, None, [{"id": name, "ok": False, "error": "missing checker_cases.json"}]
    cases = json.loads(cases_path.read_text(encoding="utf-8"))
    if len(cases) != 2:
        return name, None, [{"id": name, "ok": False, "error": f"expected 2 mutations, got {len(cases)}"}]
    key = (task.get("repo") or name).replace("/", "__")
    warm_work = prove_root / f"warm-{key}"
    stage = prove_root / f"stage-mut-{name}"
    commit_override = task.get("real_commit") or "solution"
    android_repo.prepare_android_workspace(task, stage, commit_override=commit_override)
    _sync_preserve_gradle(stage, warm_work)
    shutil.rmtree(stage, ignore_errors=True)
    results = []
    for m in cases:
        t0 = time.monotonic()
        target = warm_work / m["file"]
        if not target.is_file():
            results.append({"id": m["id"], "ok": False, "error": f"missing file {m['file']}", "elapsed": 0.0})
            continue
        orig = target.read_text(encoding="utf-8")
        cnt = orig.count(m["find"])
        if cnt != 1:
            results.append({"id": m["id"], "ok": False, "error": f"find matched {cnt} times in {m['file']}", "elapsed": 0.0})
            continue
        try:
            target.write_text(orig.replace(m["find"], m["replace"], 1), encoding="utf-8")
            hid = checks.hidden(task, warm_work)
            elapsed = round(time.monotonic() - t0, 1)
            res = hid.get("results") or []
            compile_fail = any(r.get("name") == "compile" and not r.get("ok") for r in res)
            failed_tests = [r["name"].split(".")[-1] for r in res if not r.get("ok")]
            if compile_fail or not res:
                err_msg = res[0].get("error", "no test results") if res else "no test results"
                results.append({"id": m["id"], "ok": False, "hid": f"{hid['passed']}/{hid['total']}", "failed": [], "error": f"compile/run error: {err_msg}", "elapsed": elapsed})
            elif hid["passed"] >= hid["total"] or not failed_tests:
                results.append({"id": m["id"], "ok": False, "hid": f"{hid['passed']}/{hid['total']}", "failed": [], "error": f"mutant unexpectedly passed {hid['passed']}/{hid['total']} hidden checks", "elapsed": elapsed})
            else:
                results.append({"id": m["id"], "ok": True, "hid": f"{hid['passed']}/{hid['total']}", "failed": failed_tests, "error": "", "elapsed": elapsed})
        finally:
            target.write_text(orig, encoding="utf-8")
    return name, warm_work, results


def main():
    args = sys.argv[1:]
    check_muts = False
    if "--check-mutations" in args:
        check_muts = True
        args = [a for a in args if a != "--check-mutations"]
    names = args or run.all_real_tasks()
    prove_root = pathlib.Path(tempfile.gettempdir()) / "sema-real-jobs-prove"
    shot_root = prove_root / "screenshots"
    prove_root.mkdir(parents=True, exist_ok=True)
    warm_dirs = set()
    failed = False
    try:
        if check_muts:
            for name in names:
                _, wd, mut_rows = check_mutations_one(name, prove_root)
                if wd is not None:
                    warm_dirs.add(wd)
                for r in mut_rows:
                    status = "ok  " if r["ok"] else "BAD "
                    hid_s = r.get("hid", "?/?")
                    fail_s = ",".join(r.get("failed") or [])
                    print(f"{status} {r['id']}: hid={hid_s} failed=[{fail_s}] | {r.get('elapsed', 0.0)}s", flush=True)
                    if not r["ok"]:
                        print(f"     {r['error']}", flush=True)
                        failed = True
            return 1 if failed else 0
        for name in names:
            row = prove_one(name, prove_root, shot_root)
            warm_dirs.add(row["warm_work"])
            status = "BAD " if row["problems"] else "ok  "
            print(
                f"{status} {row['name']}: start vis={'OK' if row['start_vis'] else 'FAIL'} hid={row['start_hid']} | "
                f"real vis={'OK' if row['real_vis'] else 'FAIL'} hid={row['real_hid']} | "
                f"shots={row['pngs']} | {row['elapsed']}s",
                flush=True,
            )
            for p in row["problems"]:
                print(f"     {p}", flush=True)
            failed |= bool(row["problems"])
    finally:
        for wd in sorted(warm_dirs):
            checks.stop_gradle_daemon(wd)
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
