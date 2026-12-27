"""The files an agent works on. One shared folder, with optional file ownership."""
import difflib
import os
import pathlib
import shutil

BLOCKED = (".git", ".github", "gradlew", "gradle/")
MAX_FILE = 60_000


class Workspace:
    def __init__(self, start, work):
        self.start = pathlib.Path(start)
        self.work = pathlib.Path(work)
        if self.work.exists():
            shutil.rmtree(self.work)
        if self.start.exists():
            shutil.copytree(self.start, self.work)
        else:
            self.work.mkdir(parents=True)
        self.original = self.snapshot()

    def files(self):
        out = []
        for p in sorted(self.work.rglob("*")):
            if p.is_file():
                out.append(p.relative_to(self.work).as_posix())
        return out

    def read(self, path):
        return (self.work / path).read_text(encoding="utf-8", errors="replace")

    def snapshot(self):
        return {f: self.read(f) for f in self.files()}

    def restore(self, snap):
        for f in self.files():
            if f not in snap:
                (self.work / f).unlink()
        for f, text in snap.items():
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

    def write(self, path, text):
        if len(text) > MAX_FILE:
            return f"{path}: refused, the file is too long"
        self._put(path, text)
        return f"{path}: saved, {text.count(chr(10)) + 1} lines"

    def edit(self, path, find, replace):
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
        self._put(path, text.replace(find, replace, 1))
        return f"{path}: edited"

    def delete(self, path):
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
