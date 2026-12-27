"""Puts the switch into the engine's source, and compares two builds of the library. See repair-engine.sh."""
import subprocess
import sys

SWITCH = "GGML_SEMA_NO_PREFETCH"
START = ("static void ggml_backend_sched_prefetch_inputs(ggml_backend_sched_t sched, int split_id) {\n"
         "    sched->n_prefetched = 0;\n")


def patch(path):
    text = open(path, encoding="utf-8").read()
    if text.count(START) != 1:
        sys.exit("The engine changed here, so the repair needs another look.")
    text = text.replace(START, START + f'    if (getenv("{SWITCH}")) {{\n        return;\n    }}\n')
    open(path, "w", encoding="utf-8").write(text)


def offers(library):
    """The names of the functions and data that a library offers to others."""
    out = subprocess.run(["readelf", "--dyn-syms", "-W", library], capture_output=True, text=True, check=True).stdout
    names = set()
    for line in out.splitlines():
        part = line.split()
        if len(part) >= 8 and part[4] in ("GLOBAL", "WEAK") and part[6] != "UND":
            names.add(part[7].split("@")[0])
    return names


def compare(official, mine):
    # The C++ runtime is built into each library, so only the engine's own names matter.
    want = {n for n in offers(official) if "ggml" in n or "gguf" in n}
    missing = want - offers(mine)
    print(f"The official library offers {len(want)} of the engine's names, and mine lacks {len(missing)} of them.")
    if missing:
        sys.exit("Missing: " + ", ".join(sorted(missing)[:20]))
    if SWITCH.encode() not in open(mine, "rb").read():
        sys.exit("The switch is not in the library.")


if __name__ == "__main__":
    if sys.argv[1] == "--compare":
        compare(sys.argv[2], sys.argv[3])
    else:
        patch(sys.argv[1])
