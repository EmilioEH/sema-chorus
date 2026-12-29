"""Fetches Android real-job repos by commit into clean workspaces without .git or newer history."""
import os
import pathlib
import shutil
import subprocess
import tempfile

VOX_LIBS = ("sherpa-onnx.aar", "onnxruntime-java.aar")
FALLBACK_VOX_LIBS = pathlib.Path("/tmp/real-jobs-cache/vox-libs")


def repo_cache_dir(cache_dir=None):
    """Returns the cache directory for bare git clones and cached native Android libraries."""
    if cache_dir:
        return pathlib.Path(cache_dir)
    env_dir = os.environ.get("SEMA_REPO_CACHE")
    if env_dir:
        return pathlib.Path(env_dir)
    return pathlib.Path(tempfile.gettempdir()) / "sema-real-jobs-cache"


def ensure_bare_repo(repo_slug, sha, cache_dir=None, url_override=None):
    """Clones a bare repo if missing and ensures commit `sha` is available locally."""
    cache = repo_cache_dir(cache_dir)
    cache.mkdir(parents=True, exist_ok=True)
    safe_name = repo_slug.replace("/", "__") + ".git"
    bare = cache / safe_name
    if not bare.exists():
        url = str(url_override) if url_override else f"https://github.com/{repo_slug}.git"
        subprocess.run(["git", "clone", "--bare", url, str(bare)], check=True)
    has_commit = subprocess.run(
        ["git", "-C", str(bare), "cat-file", "-e", f"{sha}^{{commit}}"],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )
    if has_commit.returncode != 0:
        subprocess.run(["git", "-C", str(bare), "fetch", "origin", sha], check=True)
    return bare


def ensure_vox_native_libs(work_dir, cache_dir=None):
    """Ensures sherpa-onnx.aar and onnxruntime-java.aar exist in `<work_dir>/app/libs/`."""
    work = pathlib.Path(work_dir)
    cache = repo_cache_dir(cache_dir)
    libs_cache = cache / "vox-libs"
    target_libs = work / "app" / "libs"
    target_libs.mkdir(parents=True, exist_ok=True)

    def _has_all(folder):
        return folder.is_dir() and all((folder / name).is_file() for name in VOX_LIBS)

    src_cache = None
    if _has_all(libs_cache):
        src_cache = libs_cache
    elif _has_all(FALLBACK_VOX_LIBS):
        src_cache = FALLBACK_VOX_LIBS

    if src_cache is None:
        script = work / ".github" / "get-native.sh"
        if not script.is_file():
            raise FileNotFoundError(f"Missing native library fetch script: {script}")
        subprocess.run(["bash", str(script)], cwd=str(work), check=True)
        libs_cache.mkdir(parents=True, exist_ok=True)
        for name in VOX_LIBS:
            shutil.copy2(target_libs / name, libs_cache / name)
    else:
        for name in VOX_LIBS:
            shutil.copy2(src_cache / name, target_libs / name)


def _find_android_sdk():
    for candidate in (os.environ.get("ANDROID_HOME"), os.environ.get("ANDROID_SDK_ROOT"), "/opt/android-sdk"):
        if candidate and pathlib.Path(candidate).is_dir():
            return candidate
    return None


def _apply_start_patches(dest, patches):
    for patch in patches:
        rel = patch["file"]
        fp = dest / rel
        if not fp.is_file():
            raise FileNotFoundError(f"start_patch target not found: {rel}")
        text = fp.read_text(encoding="utf-8")
        find = patch["find"]
        count = text.count(find)
        if count != 1:
            raise ValueError(f"start_patch for {rel} expected 1 match, found {count}")
        fp.write_text(text.replace(find, patch["replace"], 1), encoding="utf-8")


def _extract_commit(bare, sha, dest):
    arch = subprocess.Popen(
        ["git", "-C", str(bare), "archive", "--format=tar", sha],
        stdout=subprocess.PIPE,
    )
    try:
        untar = subprocess.run(["tar", "-x", "-C", str(dest)], stdin=arch.stdout, check=True)
        _ = untar
    finally:
        if arch.stdout is not None:
            arch.stdout.close()
        rc = arch.wait()
        if rc != 0:
            raise RuntimeError(f"git archive failed for {sha} with code {rc}")


def prepare_android_workspace(task, dest, commit_override=None, cache_dir=None, url_override=None, skip_native_libs=False):
    """Prepares a clean Android workspace without .git or history newer than the target commit."""
    dest = pathlib.Path(dest)
    if dest.exists():
        shutil.rmtree(dest)
    dest.mkdir(parents=True, exist_ok=True)

    if task.get("repo") and task.get("start_commit"):
        sha = commit_override or task["start_commit"]
        bare = ensure_bare_repo(task["repo"], sha, cache_dir=cache_dir, url_override=url_override)
        _extract_commit(bare, sha, dest)
        if task.get("native_libs") == "voice-notes" and not skip_native_libs:
            ensure_vox_native_libs(dest, cache_dir=cache_dir)
        gh_dir = dest / ".github"
        if gh_dir.exists():
            shutil.rmtree(gh_dir)
        if (dest / ".git").exists():
            raise RuntimeError(f".git must not exist in extracted workspace {dest}")
        if commit_override is None and task.get("start_patches"):
            _apply_start_patches(dest, task["start_patches"])
    else:
        sub = "solution" if commit_override == "solution" else "start"
        src = pathlib.Path(task["dir"]) / sub
        shutil.copytree(src, dest, dirs_exist_ok=True)

    sdk = _find_android_sdk()
    if sdk:
        (dest / "local.properties").write_text(f"sdk.dir={sdk}\n", encoding="utf-8")
    return dest
