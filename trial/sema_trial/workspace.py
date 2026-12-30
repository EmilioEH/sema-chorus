"""The files an agent works on. One shared folder, with optional file ownership."""
import difflib
import os
import pathlib
import re
import shutil

BLOCKED = (".git", ".github", "gradlew", "gradle/", "app/build/", "build/", ".gradle/", "local.properties", "app/libs/")
MAX_FILE = 300_000
SKIP_DIRS = {".git", ".gradle", "build", "node_modules", "__pycache__"}
BINARY_EXTS = {
    ".jar", ".aar", ".so", ".png", ".jpg", ".jpeg", ".webp", ".gif", ".ico",
    ".ttf", ".otf", ".zip", ".gz", ".gguf", ".bin", ".class", ".dex", ".keystore", ".jks",
}
_IMPORT_LINE = re.compile(r"^\s*import\s+([^\s;]+(?:\s+as\s+\S+)?)\s*;?\s*$")


def dedupe_imports(path, text):
    """Removes exact duplicate import lines from .kt/.java files, skipping comments and Kotlin raw strings."""
    if not path.lower().endswith((".kt", ".java")):
        return text, 0
    is_kt = path.lower().endswith(".kt")
    ends_nl = text.endswith("\n")
    lines = text.splitlines()
    out = []
    seen = set()
    removed = 0
    in_block = False
    in_raw = False
    for line in lines:
        if not in_block and not in_raw:
            m = _IMPORT_LINE.match(line)
            if m:
                key = re.sub(r"\s+", " ", m.group(1).strip())
                if key in seen:
                    removed += 1
                    continue
                seen.add(key)
                out.append(line)
                continue
        out.append(line)
        i = 0
        n = len(line)
        while i < n:
            if in_block:
                end = line.find("*/", i)
                if end == -1:
                    break
                in_block = False
                i = end + 2
            elif in_raw:
                end = line.find('"""', i)
                if end == -1:
                    break
                in_raw = False
                i = end + 3
            else:
                two = line[i:i + 2]
                if two == "//":
                    break
                if two == "/*":
                    in_block = True
                    i += 2
                elif is_kt and line[i:i + 3] == '"""':
                    in_raw = True
                    i += 3
                elif line[i] in ('"', "'"):
                    q = line[i]
                    i += 1
                    while i < n:
                        if line[i] == "\\":
                            i += 2
                            continue
                        if line[i] == q:
                            i += 1
                            break
                        i += 1
                else:
                    i += 1
    if removed == 0:
        return text, 0
    cleaned = "\n".join(out) + ("\n" if ends_nl else "")
    return cleaned, removed


class Workspace:
    def __init__(self, start, work):
        self.start = pathlib.Path(start)
        self.work = pathlib.Path(work)
        same = self.start.exists() and self.work.exists() and self.start.resolve() == self.work.resolve()
        if not same:
            if self.work.exists():
                shutil.rmtree(self.work)
            if self.start.exists():
                shutil.copytree(self.start, self.work)
            else:
                self.work.mkdir(parents=True)
        self.locked = set()  # files an agent may read but never change
        self.original = self.snapshot()

    def files(self):
        out = []
        for dirpath, dirnames, filenames in os.walk(self.work):
            dirnames[:] = [d for d in sorted(dirnames) if d not in SKIP_DIRS]
            base = pathlib.Path(dirpath)
            for fname in sorted(filenames):
                p = base / fname
                if p.suffix.lower() in BINARY_EXTS:
                    continue
                out.append(p.relative_to(self.work).as_posix())
        return sorted(out)

    def read(self, path):
        return (self.work / path).read_text(encoding="utf-8", errors="replace")

    def snapshot(self):
        return {f: self.read(f) for f in self.files()}

    def restore(self, snap):
        # Only touch tracked source files from self.files() so Gradle's build/ cache survives.
        # Skip unchanged files so Gradle keeps incremental build mtimes intact.
        for f in self.files():
            if f not in snap:
                (self.work / f).unlink()
        for f, text in snap.items():
            fp = self.work / f
            if not fp.is_file() or self.read(f) != text:
                self._put(f, text)

    def _put(self, path, text):
        p = self.work / path
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(text, encoding="utf-8")

    @staticmethod
    def clean(path):
        """Returns a safe path inside the folder, or None."""
        path = path.strip().replace("\\", "/")
        while path.startswith("./"):
            path = path[2:]
        norm = os.path.normpath(path).replace("\\", "/")
        if not path or path.startswith("/") or norm.startswith("..") or norm == ".":
            return None
        if any(norm == b or norm.startswith(b.rstrip("/") + "/") for b in BLOCKED):
            return None
        return norm

    def list_files(self, prefix="", limit=200):
        """Lists relative source paths with line and char counts."""
        filt = prefix.strip().replace("\\", "/").lstrip("/")
        while filt.startswith("./"):
            filt = filt[2:]
        all_files = self.files()
        if filt:
            matches = [f for f in all_files if f.startswith(filt) or filt in f]
        else:
            matches = all_files
        if not matches:
            return f"No files matched '{filt}'." if filt else "The project is empty."
        lines = []
        for f in matches[:limit]:
            text = self.read(f)
            lines.append(f"{f} ({text.count(chr(10)) + 1}L)")
        if len(matches) > limit:
            lines.append(f"... ({len(matches) - limit} more files)")
        return f"Files ({len(matches)}):\n" + "\n".join(lines)

    def search_code(self, query, path="", limit=40):
        """Case-insensitive substring search across source files."""
        q = query.strip()
        if not q:
            return "Search query was empty."
        q_low = q.lower()
        filt = path.strip().replace("\\", "/").lstrip("/")
        while filt.startswith("./"):
            filt = filt[2:]
        hits = []
        total = 0
        for f in self.files():
            if filt and not (f.startswith(filt) or filt in f):
                continue
            for idx, line in enumerate(self.read(f).splitlines(), 1):
                if q_low in line.lower():
                    total += 1
                    if len(hits) < limit:
                        hits.append(f"{f}:{idx}: {line[:160]}")
        if not hits:
            scope = f" under '{filt}'" if filt else ""
            return f"No matches for '{q}'{scope}."
        suffix = f"\n... ({total - limit} more matches)" if total > limit else ""
        return f"Matches for '{q}' ({total}):\n" + "\n".join(hits) + suffix

    def read_lines(self, path, start=1, end=120):
        """Reads numbered lines from a source file (clamped to 200 lines and 12,000 chars)."""
        cleaned = self.clean(path)
        if cleaned is None:
            return f"{path}: refused, that place is off limits"
        fp = self.work / cleaned
        if not fp.is_file() or cleaned not in self.files():
            return f"{cleaned}: not found"
        all_lines = self.read(cleaned).splitlines()
        total = len(all_lines)
        s = max(1, int(start or 1))
        e = min(total, max(s, int(end or (s + 119))), s + 199)
        if s > total:
            return f"{cleaned}: has {total} lines (requested start={s})."
        out, used = [], 0
        last = s - 1
        for n in range(s, e + 1):
            row = f"{n:4d}: {all_lines[n - 1]}"
            if used + len(row) + 1 > 12_000 and out:
                break
            out.append(row)
            used += len(row) + 1
            last = n
        more = f"\n... (lines {last + 1}-{total} not shown)" if last < total else ""
        return f"{cleaned} (lines {s}-{last} of {total}):\n" + "\n".join(out) + more

    def write(self, path, text):
        if path in self.locked:
            return f"{path}: refused, these tests can't be changed"
        if len(text) > MAX_FILE:
            return f"{path}: refused, the file is too long"
        text, removed = dedupe_imports(path, text)
        self._put(path, text)
        note = f"removed {removed} duplicate import(s), " if removed else ""
        return f"{path}: {note}saved, {text.count(chr(10)) + 1} lines"

    def edit(self, path, find, replace):
        if path in self.locked:
            return f"{path}: refused, these tests can't be changed"
        if path not in self.files():
            return f"{path}: not changed, there is no such file"
        text = self.read(path)
        n = text.count(find) if find else 0
        if n == 0 and find.strip():
            # Small models often lose the indentation at the ends of a block.
            stripped = find.strip("\n")
            if text.count(stripped) == 1:
                find, replace, n = stripped, replace.strip("\n"), 1
        if n != 1:
            why = "the text to find is not in the file" if n == 0 else f"the text to find appears {n} times"
            return f"{path}: not changed, {why}"
        updated, removed = dedupe_imports(path, text.replace(find, replace, 1))
        self._put(path, updated)
        note = f"removed {removed} duplicate import(s), " if removed else ""
        return f"{path}: {note}edited"

    def delete(self, path):
        if path in self.locked:
            return f"{path}: refused, these tests can't be changed"
        if path not in self.files():
            return f"{path}: not deleted, there is no such file"
        (self.work / path).unlink()
        return f"{path}: deleted"

    def diff(self, against=None):
        old = self.original if against is None else against
        new = self.snapshot()
        out = []
        for f in sorted(set(old) | set(new)):
            if old.get(f) != new.get(f):
                out += difflib.unified_diff((old.get(f) or "").splitlines(), (new.get(f) or "").splitlines(),
                                            f"a/{f}", f"b/{f}", lineterm="")
        return "\n".join(out)
